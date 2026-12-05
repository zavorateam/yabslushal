/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util.network

import io.ktor.client.HttpClient
import io.ktor.client.HttpClientConfig
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.ProxyBuilder
import io.ktor.client.engine.ProxyConfig
import io.ktor.client.engine.http
import io.ktor.client.engine.okhttp.OkHttp
import io.ktor.client.plugins.defaultRequest
import io.ktor.client.request.header
import okhttp3.Dns
import okhttp3.OkHttpClient
import zavorateam.yabslushal.preferences.PreferenceManager
import java.net.Socket
import java.security.KeyStore
import java.security.SecureRandom
import java.security.cert.X509Certificate
import java.security.cert.CertificateException
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509ExtendedTrustManager
import javax.net.ssl.X509TrustManager

val PROXY_URL_REGEX = Regex("(socks[4-5]?|https?)?://(.+):?(\\d+)")

fun String.getProxyUrlOrNull(): String? {
	return this.trim().takeIf { PROXY_URL_REGEX.matches(it) }
}

fun buildKtorEngine(
	okHttpClient: OkHttpClient
): HttpClientEngine {
	return OkHttp.create {
		preconfigured = okHttpClient
	}
}

/**
 * Normal platform TLS checks stay enabled by default.
 *
 * The temporary exception skips certificate-chain validation only for the exact
 * authorized server hostname. OkHttp's default hostname verifier is not replaced.
 */
fun buildOkHttpConfig(
	proxyUrl: String? = null,
	tlsOverrideManager: TlsOverrideManager? = null,
	dnsResolver: Dns? = null,
	customHeaders: Map<String, String>? = null
): OkHttpClient.Builder {
	return OkHttpClient.Builder().apply {
		tlsOverrideManager?.let { connectionPool(it.connectionPool) }

		proxyUrl?.let {
			proxy(extractProxyConfigFromUrl(it))
		}

		connectTimeout(3, TimeUnit.SECONDS)

		tlsOverrideManager?.let { manager ->
			val trustManager = HostScopedTrustManager(systemDefaultTrustManager(), manager)
			val sslContext = SSLContext.getInstance("TLS").apply {
				init(null, arrayOf(trustManager), SecureRandom())
			}
			sslSocketFactory(sslContext.socketFactory, trustManager)
			// Do not set hostnameVerifier: hostname validation remains enabled.
			eventListenerFactory { manager.connectionEventListener() }
			addInterceptor { chain ->
				manager.checkConnectionState(chain.call())
				chain.proceed(chain.request())
			}
		}

		dnsResolver?.let {
			dns(it)
			if (it is YabslushalDnsResolver) {
				this.addInterceptor(it.requestInterceptor)
			}
		}

		if (!customHeaders.isNullOrEmpty()) {
			addInterceptor {
				val request = it.request()
					.newBuilder()
					.apply {
						customHeaders.forEach(::header)
					}.build()

				it.proceed(request)
			}
		}
	}
}

private fun systemDefaultTrustManager(): X509TrustManager {
	val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
	factory.init(null as KeyStore?)
	return factory.trustManagers
		.filterIsInstance<X509TrustManager>()
		.singleOrNull()
		?: error("The platform did not expose a single default X509TrustManager")
}

/**
 * Certificate-chain validation is skipped only when the TLS handshake reports the
 * hostname explicitly authorized by the user. Other hosts use the system trust store.
 */
private class HostScopedTrustManager(
	private val delegate: X509TrustManager,
	private val overrideManager: TlsOverrideManager
) : X509ExtendedTrustManager() {
	override fun getAcceptedIssuers(): Array<X509Certificate> = delegate.acceptedIssuers

	override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String) {
		delegate.checkClientTrusted(chain, authType)
	}

	override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String) {
		delegate.checkServerTrusted(chain, authType)
	}

	override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket) {
		if (delegate is X509ExtendedTrustManager) {
			delegate.checkClientTrusted(chain, authType, socket)
		} else {
			delegate.checkClientTrusted(chain, authType)
		}
	}

	override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, socket: Socket) {
		val peerHost = (socket as? SSLSocket)?.handshakeSession?.peerHost
		val leafCertificate = chain.firstOrNull()
		if (leafCertificate != null) {
			when (overrideManager.evaluateCertificate(peerHost, leafCertificate)) {
				TlsOverrideManager.CertificateDecision.ACCEPT_PINNED_CERTIFICATE -> return
				TlsOverrideManager.CertificateDecision.REJECT_CHANGED_CERTIFICATE ->
					throw CertificateException("The pinned server certificate has changed")
				TlsOverrideManager.CertificateDecision.USE_SYSTEM_TRUST -> Unit
			}
		}

		if (delegate is X509ExtendedTrustManager) {
			delegate.checkServerTrusted(chain, authType, socket)
		} else {
			delegate.checkServerTrusted(chain, authType)
		}
	}

	override fun checkClientTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine) {
		if (delegate is X509ExtendedTrustManager) {
			delegate.checkClientTrusted(chain, authType, engine)
		} else {
			delegate.checkClientTrusted(chain, authType)
		}
	}

	override fun checkServerTrusted(chain: Array<out X509Certificate>, authType: String, engine: SSLEngine) {
		val leafCertificate = chain.firstOrNull()
		if (leafCertificate != null) {
			when (overrideManager.evaluateCertificate(engine.peerHost, leafCertificate)) {
				TlsOverrideManager.CertificateDecision.ACCEPT_PINNED_CERTIFICATE -> return
				TlsOverrideManager.CertificateDecision.REJECT_CHANGED_CERTIFICATE ->
					throw CertificateException("The pinned server certificate has changed")
				TlsOverrideManager.CertificateDecision.USE_SYSTEM_TRUST -> Unit
			}
		}

		if (delegate is X509ExtendedTrustManager) {
			delegate.checkServerTrusted(chain, authType, engine)
		} else {
			delegate.checkServerTrusted(chain, authType)
		}
	}
}

fun createOkHttpClient(
	proxyUrl: String?,
	tlsOverrideManager: TlsOverrideManager? = null,
	dnsResolver: Dns? = null,
	customHeaders: Map<String, String>? = null
): OkHttpClient {
	val client = buildOkHttpConfig(
		proxyUrl = proxyUrl,
		tlsOverrideManager = tlsOverrideManager,
		dnsResolver = dnsResolver,
		customHeaders = customHeaders
	).build()
	tlsOverrideManager?.registerDispatcher(client.dispatcher)
	return client
}

fun createHttpClient(
	customHeaders: Map<String, String>? = null,
	proxyUrl: String? = null,
	dnsResolver: Dns? = null,
	tlsOverrideManager: TlsOverrideManager? = null,
	configure: HttpClientConfig<*>.() -> Unit = {}
): HttpClient {
	val engine = buildKtorEngine(
		createOkHttpClient(
			proxyUrl = proxyUrl,
			tlsOverrideManager = tlsOverrideManager,
			dnsResolver = dnsResolver
		)
	)
	val block: HttpClientConfig<*>.() -> Unit = {
		if (customHeaders?.isNotEmpty() == true) {
			defaultRequest {
				customHeaders.forEach { (key, value) -> header(key, value) }
			}
		}
			configure()
	}

	return HttpClient(engine, block)
}

fun extractProxyConfigFromUrl(url: String): ProxyConfig? {
	if (url.startsWith("http")) {
		return ProxyBuilder.http(url)
	} else if (url.startsWith("socks")) {
		val match = PROXY_URL_REGEX.matchEntire(url)

		if (match?.groupValues?.isNotEmpty() == true) {
			val port = match.groupValues.getOrNull(1)?.toIntOrNull()

			return ProxyBuilder.socks(
				match.groupValues[0],
				port ?: 1080
			)
		}
	}
	return null
}

fun createHttpClientWithPreferences(
	preferenceManager: PreferenceManager,
	dnsResolver: YabslushalDnsResolver,
	tlsOverrideManager: TlsOverrideManager,
	configure: HttpClientConfig<*>.() -> Unit = {}
): HttpClient {
	return createHttpClient(
		customHeaders = preferenceManager.customHeadersMap(),
		proxyUrl = preferenceManager.proxyUrl,
		dnsResolver = dnsResolver,
		tlsOverrideManager = tlsOverrideManager,
		configure = configure
	)
}
