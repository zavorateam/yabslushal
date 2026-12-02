/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util.network

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.IDN
import java.security.MessageDigest
import java.security.cert.X509Certificate
import java.util.Locale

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
		}
	}

	fun clear() {
		synchronized(lock) {
			_enabledHost.value = null
			_certificateFingerprint.value = null
			_certificateSubject.value = null
		}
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
