/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server.subsonic

import dev.zt64.subsonic.client.SubsonicAuth
import dev.zt64.subsonic.client.SubsonicClient
import io.ktor.client.plugins.UserAgent
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import zavorateam.yabslushal.preferences.PreferenceManager
import zavorateam.yabslushal.domain.server.MusicServer
import zavorateam.yabslushal.domain.server.MusicServerFactory
import zavorateam.yabslushal.domain.server.ServerCredentials
import zavorateam.yabslushal.util.network.YabslushalDnsResolver
import zavorateam.yabslushal.util.network.TlsOverrideManager
import zavorateam.yabslushal.util.network.buildKtorEngine
import zavorateam.yabslushal.util.network.createOkHttpClient
import zavorateam.yabslushal.util.network.getProxyUrlOrNull

open class SubsonicMusicServerFactory(
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: YabslushalDnsResolver,
	private val tlsOverrideManager: TlsOverrideManager
) : MusicServerFactory {
	override fun create(baseUrl: String, credentials: ServerCredentials): MusicServer {
		val auth = when (credentials) {
			is ServerCredentials.Token -> SubsonicAuth.Token(
				username = credentials.username,
				password = credentials.password
			)

			is ServerCredentials.ApiKey -> SubsonicAuth.Key(apiKey = credentials.apiKey)
			else -> SubsonicAuth.None
		}

		return SubsonicMusicServer(
			client = createClient(baseUrl, auth),
			username = (credentials as? ServerCredentials.Token)?.username
		)
	}

	override suspend fun supportsApiKeyAuthentication(baseUrl: String): Boolean {
		val client = createClient(baseUrl, SubsonicAuth.None)
		return client.use { client ->
			client.getOpenSubsonicExtensions().any { extension ->
				extension.name == "apiKeyAuthentication" && extension.versions.contains(1)
			}
		}
	}

	private fun createClient(baseUrl: String, auth: SubsonicAuth) = SubsonicClient.Companion(
		baseUrl = baseUrl,
		auth = auth,
		client = USER_AGENT,
		clientConfig = {
			install(UserAgent) {
				agent = USER_AGENT
			}

			val customHeaders = preferenceManager.customHeadersMap()
			if (customHeaders.isNotEmpty()) {
				defaultRequest {
					customHeaders.forEach { (key, value) -> header(key, value) }
				}
			}
		},
		engine = buildKtorEngine(
			createOkHttpClient(
				proxyUrl = preferenceManager.proxyUrl.getProxyUrlOrNull(),
					tlsOverrideManager = tlsOverrideManager,
					dnsResolver = dnsResolver
			)
		)
	)

	private companion object {
		const val USER_AGENT = "Navic"
	}
}
