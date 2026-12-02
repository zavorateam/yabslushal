/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.database.dao

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class RemoteSnapshotPolicyTest {
	@Test
	fun emptyRemoteSnapshotMustNotPruneLocalCache() {
		assertFalse(canPruneRemoteSnapshot(emptyList<String>()))
	}

	@Test
	fun nonEmptyRemoteSnapshotCanBeUsedForPruning() {
		assertTrue(canPruneRemoteSnapshot(listOf("remote-id")))
	}
}
