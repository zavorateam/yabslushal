/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server.navidrome

import zavorateam.yabslushal.preferences.PreferenceManager
import zavorateam.yabslushal.domain.server.MusicServer
import zavorateam.yabslushal.domain.server.ServerCredentials
import zavorateam.yabslushal.domain.server.ShareServer
import zavorateam.yabslushal.domain.server.navidrome.api.NavidromeClient
import zavorateam.yabslushal.domain.server.subsonic.SubsonicMusicServerFactory
import zavorateam.yabslushal.util.network.YabslushalDnsResolver
import zavorateam.yabslushal.util.network.TlsOverrideManager
import zavorateam.yabslushal.util.network.buildKtorEngine
import zavorateam.yabslushal.util.network.createOkHttpClient
import zavorateam.yabslushal.util.network.getProxyUrlOrNull

class NavidromeMusicServerFactory(
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: YabslushalDnsResolver,
	private val tlsOverrideManager: TlsOverrideManager
) : SubsonicMusicServerFactory(
	preferenceManager, dnsResolver, tlsOverrideManager
) {
	override fun create(baseUrl: String, credentials: ServerCredentials): MusicServer {
		val server = super.create(baseUrl, credentials)
		val token = credentials as? ServerCredentials.Token ?: return server
		val shares = server as? ShareServer ?: return server

		val engine = buildKtorEngine(
			createOkHttpClient(
				proxyUrl = preferenceManager.proxyUrl.getProxyUrlOrNull(),
				tlsOverrideManager = tlsOverrideManager,
				dnsResolver = dnsResolver
			)
		)

		return NavidromeMusicServer(
			delegate = server,
			subsonicShares = shares,
			navidrome = NavidromeClient(
				baseUrl = baseUrl,
				username = token.username,
				password = token.password,
				engine = engine
			),
			baseUrl = baseUrl,
			username = token.username
		)
	}
}
