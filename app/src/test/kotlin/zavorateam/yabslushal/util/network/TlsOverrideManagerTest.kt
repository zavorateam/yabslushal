/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util.network

import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dispatcher
import okhttp3.Request
import okhttp3.Response
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class TlsOverrideManagerTest {
	private val manager = TlsOverrideManager()

	@Test
	fun overrideIsLimitedToTheExactHostname() {
		manager.enableFor("Music.Example.com.")

		assertTrue(manager.isEnabledFor("music.example.com"))
		assertFalse(manager.isEnabledFor("other.example.com"))
		assertFalse(manager.isEnabledFor("sub.music.example.com"))
	}

	@Test
	fun ipv6HostIsNormalizedWithoutIdnConversion() {
		manager.enableFor("[2001:DB8::1]")

		assertTrue(manager.isEnabledFor("2001:db8::1"))
		assertFalse(manager.isEnabledFor("2001:db8::2"))
	}

	@Test
	fun firstCertificateIsPinnedAndChangedCertificateIsRejected() {
		manager.enableFor("music.example.com")

		assertEquals(
			TlsOverrideManager.CertificateDecision.ACCEPT_PINNED_CERTIFICATE,
			manager.evaluateFingerprint("music.example.com", "AA:BB", "CN=Music")
		)
		assertEquals(
			TlsOverrideManager.CertificateDecision.ACCEPT_PINNED_CERTIFICATE,
			manager.evaluateFingerprint("music.example.com", "AA:BB", "CN=Music")
		)
		assertEquals(
			TlsOverrideManager.CertificateDecision.REJECT_CHANGED_CERTIFICATE,
			manager.evaluateFingerprint("music.example.com", "CC:DD", "CN=Attacker")
		)
		assertEquals("AA:BB", manager.certificateFingerprint.value)
		assertEquals("CN=Music", manager.certificateSubject.value)
	}

	@Test
	fun certificateCannotBePinnedForAnotherHostname() {
		manager.enableFor("music.example.com")

		assertEquals(
			TlsOverrideManager.CertificateDecision.USE_SYSTEM_TRUST,
			manager.evaluateFingerprint("other.example.com", "AA:BB", "CN=Music")
		)
		assertEquals(null, manager.certificateFingerprint.value)
	}

	@Test
	fun clearingOverrideDisablesItAndForgetsPinnedCertificate() {
		manager.enableFor("music.example.com")
		manager.evaluateFingerprint("music.example.com", "AA:BB", "CN=Music")
		manager.clear()

		assertFalse(manager.isEnabledFor("music.example.com"))
		assertEquals(null, manager.certificateFingerprint.value)
		assertEquals(null, manager.certificateSubject.value)
	}

	@Test
	fun scopedOkHttpClientsUseTheManagersSharedConnectionPool() {
		val client = createOkHttpClient(proxyUrl = null, tlsOverrideManager = manager)

		assertSame(manager.connectionPool, client.connectionPool)
	}

	@Test
	fun clearingOverrideCancelsInFlightCallsBeforeEvictingConnections() {
		assertInvalidationCancelsInFlightCall { manager.clear() }
	}

	@Test
	fun enablingOverrideCancelsInFlightCallsBeforePinningNewHost() {
		assertInvalidationCancelsInFlightCall { manager.enableFor("music.example.com") }
	}

	@Test(expected = IllegalArgumentException::class)
	fun blankHostnameCannotBeEnabled() {
		manager.enableFor("   ")
	}

	private fun assertInvalidationCancelsInFlightCall(invalidate: () -> Unit) {
		val dispatcher = Dispatcher()
		val interceptorEntered = CountDownLatch(1)
		val releaseInterceptor = CountDownLatch(1)
		val callFinished = CountDownLatch(1)
		val client = buildOkHttpConfig(tlsOverrideManager = manager)
			.dispatcher(dispatcher)
			.addInterceptor { chain ->
				interceptorEntered.countDown()
				if (!releaseInterceptor.await(5, TimeUnit.SECONDS)) {
					throw IOException("Test interceptor timed out")
				}
				chain.proceed(chain.request())
			}
			.build()
		manager.registerDispatcher(dispatcher)

		val call = client.newCall(
			Request.Builder().url("https://example.com/").build()
		)
		try {
			call.enqueue(object : Callback {
				override fun onFailure(call: Call, e: IOException) {
					callFinished.countDown()
				}
				override fun onResponse(call: Call, response: Response) {
					response.close()
					callFinished.countDown()
				}
			})
			assertTrue(interceptorEntered.await(5, TimeUnit.SECONDS))

			invalidate()

			assertTrue("in-flight call must be cancelled", call.isCanceled())
			assertTrue(manager.hasPendingConnectionInvalidation())
			val rejectedCall = client.newCall(
				Request.Builder().url("https://example.com/").build()
			)
			val rejection = try {
				rejectedCall.execute()
				null
			} catch (e: IOException) {
				e
			}
			assertEquals("TLS trust state changed; retry the request", rejection?.message)

			releaseInterceptor.countDown()
			assertTrue(callFinished.await(5, TimeUnit.SECONDS))
			assertFalse(manager.hasPendingConnectionInvalidation())
		} finally {
			releaseInterceptor.countDown()
			dispatcher.cancelAll()
			dispatcher.executorService.shutdownNow()
		}
	}
}
