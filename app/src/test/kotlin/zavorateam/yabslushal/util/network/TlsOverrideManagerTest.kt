/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util.network

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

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
	fun clearingOverrideDisablesIt() {
		manager.enableFor("music.example.com")
		manager.clear()

		assertFalse(manager.isEnabledFor("music.example.com"))
	}

	@Test(expected = IllegalArgumentException::class)
	fun blankHostnameCannotBeEnabled() {
		manager.enableFor("   ")
	}
}
