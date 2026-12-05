/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.EventListener
import java.net.IDN
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Locale
import java.util.WeakHashMap

/**
 * Temporary trust-on-first-use exception for exactly one server hostname.
 *
 * The first certificate observed after explicit device authentication is pinned in
 * memory by SHA-256. A changed certificate is rejected even if a public CA trusts it.
 * All state is cleared when the app leaves the foreground, the account logs out,
 * or the server changes.
 */
class TlsOverrideManager {
	enum class CertificateDecision {
		USE_SYSTEM_TRUST,
		ACCEPT_PINNED_CERTIFICATE,
		REJECT_CHANGED_CERTIFICATE
	}

	private val lock = Any()
	internal val connectionPool = ConnectionPool()
	private val dispatchers = WeakHashMap<Dispatcher, Unit>()
	private val admittedCalls = mutableSetOf<Call>()
	private var connectionInvalidationPending = false

	private val _enabledHost = MutableStateFlow<String?>(null)
	val enabledHost: StateFlow<String?> = _enabledHost.asStateFlow()

	private val _certificateFingerprint = MutableStateFlow<String?>(null)
	val certificateFingerprint: StateFlow<String?> = _certificateFingerprint.asStateFlow()

	private val _certificateSubject = MutableStateFlow<String?>(null)
	val certificateSubject: StateFlow<String?> = _certificateSubject.asStateFlow()

	fun enableFor(host: String) {
		val normalizedHost = normalizeHost(host)
			?: throw IllegalArgumentException("A valid server hostname is required")
		synchronized(lock) {
			_certificateFingerprint.value = null
			_certificateSubject.value = null
			_enabledHost.value = normalizedHost
			invalidateConnectionsLocked()
		}
	}

	fun clear() {
		synchronized(lock) {
			_enabledHost.value = null
			_certificateFingerprint.value = null
			_certificateSubject.value = null
			invalidateConnectionsLocked()
		}
	}

	/** Register every OkHttp dispatcher that can use this manager's shared pool. */
	internal fun registerDispatcher(dispatcher: Dispatcher) {
		synchronized(lock) {
			dispatchers[dispatcher] = Unit
		}
	}

	/** Reject requests until every call admitted under the previous TLS state has ended. */
	@Throws(IOException::class)
	internal fun checkConnectionState(call: Call) {
		synchronized(lock) {
			if (connectionInvalidationPending) {
				throw IOException("TLS trust state changed; retry the request")
			}
			if (call.isCanceled()) throw IOException("Call was cancelled")
			admittedCalls += call
		}
	}

	internal fun hasPendingConnectionInvalidation(): Boolean = synchronized(lock) {
		connectionInvalidationPending
	}

	internal fun connectionEventListener(): EventListener = object : EventListener() {
		override fun callEnd(call: Call) = onCallFinished(call)
		override fun callFailed(call: Call, ioe: IOException) = onCallFinished(call)
	}

	private fun onCallFinished(call: Call) {
		synchronized(lock) {
			admittedCalls -= call
			if (connectionInvalidationPending) {
				// An active HTTP/2 connection can survive cancellation of its streams.
				// Evict again after each release so the last stream also closes its socket.
				connectionPool.evictAll()
				if (admittedCalls.isEmpty()) connectionInvalidationPending = false
			}
		}
	}

	private fun invalidateConnectionsLocked() {
		connectionInvalidationPending = admittedCalls.isNotEmpty()
		dispatchers.keys.toList().forEach(Dispatcher::cancelAll)
		connectionPool.evictAll()
	}

	fun isEnabledFor(host: String?): Boolean {
		val normalizedHost = host?.let(::normalizeHost) ?: return false
		return _enabledHost.value == normalizedHost
	}

	/**
	 * Pins the first certificate seen for the authorized host, then accepts only
	 * that exact SHA-256 fingerprint for the rest of the foreground session.
	 */
	fun evaluateCertificate(host: String?, certificate: X509Certificate): CertificateDecision {
		val normalizedHost = host?.let(::normalizeHost)
			?: return CertificateDecision.USE_SYSTEM_TRUST
		val fingerprint = runCatching {
			MessageDigest.getInstance("SHA-256")
				.digest(certificate.encoded)
				.joinToString(":") { byte -> "%02X".format(Locale.ROOT, byte.toInt() and 0xFF) }
		}.getOrNull() ?: return CertificateDecision.USE_SYSTEM_TRUST
		val subject = runCatching { certificate.subjectX500Principal.name }.getOrDefault("Unknown")

		return evaluateFingerprint(normalizedHost, fingerprint, subject)
	}

	internal fun evaluateFingerprint(
		host: String,
		fingerprint: String,
		subject: String
	): CertificateDecision {
		val normalizedHost = normalizeHost(host)
			?: return CertificateDecision.USE_SYSTEM_TRUST
		synchronized(lock) {
			if (_enabledHost.value != normalizedHost) {
				return CertificateDecision.USE_SYSTEM_TRUST
			}

			val pinnedFingerprint = _certificateFingerprint.value
			if (pinnedFingerprint == null) {
				_certificateSubject.value = subject
				_certificateFingerprint.value = fingerprint
				return CertificateDecision.ACCEPT_PINNED_CERTIFICATE
			}

			return if (MessageDigest.isEqual(
					pinnedFingerprint.toByteArray(Charsets.UTF_8),
					fingerprint.toByteArray(Charsets.UTF_8)
				)
			) {
				CertificateDecision.ACCEPT_PINNED_CERTIFICATE
			} else {
				CertificateDecision.REJECT_CHANGED_CERTIFICATE
			}
		}
	}

	companion object {
		internal fun normalizeHost(host: String): String? {
			val value = host.trim()
				.removePrefix("[")
				.removeSuffix("]")
				.trimEnd('.')
			if (value.isBlank()) return null

			return runCatching {
				val normalized = if (value.contains(':')) {
					value.lowercase(Locale.ROOT)
				} else {
					IDN.toASCII(value).lowercase(Locale.ROOT)
				}
				normalized.takeIf { it.isNotBlank() }
			}.getOrNull()
		}
	}
}
