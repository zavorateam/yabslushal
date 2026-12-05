/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server.jellyfin

import android.content.Context
import kotlinx.coroutines.CancellationException
import org.jellyfin.sdk.api.okhttp.OkHttpFactory
import org.jellyfin.sdk.api.client.exception.ApiClientException
import org.jellyfin.sdk.api.client.exception.InvalidContentException
import org.jellyfin.sdk.api.client.exception.InvalidStatusException
import org.jellyfin.sdk.api.operations.AuthenticationApi
import org.jellyfin.sdk.createJellyfin
import org.jellyfin.sdk.model.ClientInfo
import okhttp3.OkHttpClient
import okhttp3.Request
import zavorateam.yabslushal.BuildConfig
import zavorateam.yabslushal.domain.server.InvalidCredentialsException
import zavorateam.yabslushal.domain.server.MusicServer
import zavorateam.yabslushal.domain.server.MusicServerFactory
import zavorateam.yabslushal.domain.server.ServerCredentials
import zavorateam.yabslushal.domain.server.ServerException
import zavorateam.yabslushal.preferences.PreferenceManager
import zavorateam.yabslushal.util.network.TlsOverrideManager
import zavorateam.yabslushal.util.network.YabslushalDnsResolver
import zavorateam.yabslushal.util.network.createOkHttpClient
import zavorateam.yabslushal.util.network.getProxyUrlOrNull
import java.io.IOException
import java.util.UUID

class JellyfinMusicServerFactory(
	private val context: Context,
	private val preferenceManager: PreferenceManager,
	private val dnsResolver: YabslushalDnsResolver,
	private val tlsOverrideManager: TlsOverrideManager
) : MusicServerFactory {

	private fun createHttpClient(): OkHttpClient = createOkHttpClient(
		proxyUrl = preferenceManager.proxyUrl.getProxyUrlOrNull(),
		tlsOverrideManager = tlsOverrideManager,
		dnsResolver = dnsResolver,
		customHeaders = preferenceManager.customHeadersMap()
	)

	private fun buildJellyfin(client: OkHttpClient) = createJellyfin {
		val httpFactory = OkHttpFactory(client)
		context = this@JellyfinMusicServerFactory.context
		clientInfo = ClientInfo(name = "Navic", version = BuildConfig.VERSION_NAME)
		apiClientFactory = httpFactory
		socketConnectionFactory = httpFactory
	}

	private fun fetchCoverArt(client: OkHttpClient, url: String): ByteArray {
		val request = Request.Builder().url(url).get().build()
		return client.newCall(request).execute().use { response ->
			if (!response.isSuccessful) {
				throw IOException("Jellyfin cover-art request failed with HTTP ${response.code}")
			}
			response.body.bytes()
		}
	}

	override fun create(baseUrl: String, credentials: ServerCredentials): MusicServer {
		val jellyfinCreds = credentials as? ServerCredentials.Jellyfin
		val accessToken = jellyfinCreds?.accessToken
		val userIdString =
			jellyfinCreds?.userId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString()

		val httpClient = createHttpClient()
		val apiClient = buildJellyfin(httpClient).createApi(
			baseUrl = baseUrl,
			accessToken = accessToken
		)

		return JellyfinMusicServer(
			api = apiClient,
			baseUrl = baseUrl,
			userId = UUID.fromString(userIdString),
				accessToken = accessToken ?: "",
				coverArtFetcher = { url -> fetchCoverArt(httpClient, url) }
		)
	}

	suspend fun authenticate(baseUrl: String, username: String, password: String): ServerCredentials.Jellyfin {
		val apiClient = buildJellyfin(createHttpClient()).createApi(baseUrl = baseUrl)
		val authApi = AuthenticationApi(apiClient)

		val authResult = try {
			authApi.authenticateUserByName(
				data = org.jellyfin.sdk.model.api.AuthenticateUserByName(
					username = username,
					pw = password
				)
			).content
		} catch (e: CancellationException) {
			throw e
		} catch (e: InvalidStatusException) {
			if (e.status == 401 || e.status == 400 || e.status == 403) {
				throw InvalidCredentialsException("Invalid Jellyfin username or password", e)
			}
			throw ServerException("Jellyfin server returned HTTP ${e.status}", e)
		} catch (e: InvalidContentException) {
			throw InvalidCredentialsException("Invalid response from server or wrong credentials", e)
		} catch (e: ApiClientException) {
			throw ServerException("Failed to authenticate with Jellyfin server", e)
		} catch (e: Exception) {
			if (e is InvalidCredentialsException || e is ServerException) throw e
			throw ServerException("Failed to authenticate with Jellyfin server", e)
		}

		val token = authResult.accessToken ?: throw InvalidCredentialsException("No access token returned from Jellyfin")
		val userId = authResult.user?.id ?: throw InvalidCredentialsException("No user ID returned from Jellyfin")

		return ServerCredentials.Jellyfin(
			username = username,
			accessToken = token,
			userId = userId.toString()
		)
	}
}
