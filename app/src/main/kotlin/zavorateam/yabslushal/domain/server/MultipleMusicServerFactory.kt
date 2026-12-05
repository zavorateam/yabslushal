/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server

import zavorateam.yabslushal.domain.server.jellyfin.JellyfinMusicServerFactory
import zavorateam.yabslushal.domain.server.navidrome.NavidromeMusicServerFactory
import zavorateam.yabslushal.domain.server.subsonic.SubsonicMusicServerFactory

class MultipleMusicServerFactory(
	private val navidromeFactory: NavidromeMusicServerFactory,
	private val subsonicFactory: SubsonicMusicServerFactory,
	val jellyfinFactory: JellyfinMusicServerFactory
) : MusicServerFactory {

	override fun create(baseUrl: String, credentials: ServerCredentials): MusicServer {
		return when (credentials) {
			is ServerCredentials.Jellyfin -> jellyfinFactory.create(baseUrl, credentials)
			else -> navidromeFactory.create(baseUrl, credentials)
		}
	}

	override suspend fun supportsApiKeyAuthentication(baseUrl: String): Boolean {
		return subsonicFactory.supportsApiKeyAuthentication(baseUrl)
	}
}
