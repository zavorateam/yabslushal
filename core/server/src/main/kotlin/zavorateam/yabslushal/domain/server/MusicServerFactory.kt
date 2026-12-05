/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server

fun interface MusicServerFactory {
	fun create(baseUrl: String, credentials: ServerCredentials): MusicServer

	suspend fun supportsApiKeyAuthentication(baseUrl: String): Boolean = false
}
