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
import java.util.Locale

/**
 * Temporary certificate-chain exception for exactly one server hostname.
 * The exception is memory-only and must be cleared on background/logout/server change.
 */
class TlsOverrideManager {
	private val _enabledHost = MutableStateFlow<String?>(null)
	val enabledHost: StateFlow<String?> = _enabledHost.asStateFlow()

	fun enableFor(host: String) {
		_enabledHost.value = normalizeHost(host)
			?: throw IllegalArgumentException("A valid server hostname is required")
	}

	fun clear() {
		_enabledHost.value = null
	}

	fun isEnabledFor(host: String?): Boolean {
		val normalizedHost = host?.let(::normalizeHost) ?: return false
		return _enabledHost.value == normalizedHost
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
