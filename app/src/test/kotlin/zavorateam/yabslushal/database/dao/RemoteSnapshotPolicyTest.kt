/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.database.dao

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RemoteSnapshotPolicyTest {
	@Test
	fun emptyRemoteSnapshotMustNotPruneLocalCache() {
		assertFalse(canPruneRemoteSnapshot(emptyList<String>()))
	}

	@Test
	fun nonEmptyRemoteSnapshotCanBeUsedForPruning() {
		assertTrue(canPruneRemoteSnapshot(listOf("remote-id")))
	}

	@Test
	fun incompleteRemoteSnapshotMustNotPruneLocalCache() {
		assertFalse(canPruneRemoteSnapshot(listOf("remote-id"), isComplete = false))
	}

	@Test
	fun collectionSnapshotMustMatchAdvertisedItemCount() {
		assertTrue(hasCompleteItemCountSnapshot(expectedCount = 3, actualCount = 3))
		assertTrue(hasCompleteItemCountSnapshot(expectedCount = 0, actualCount = 0))
		assertFalse(hasCompleteItemCountSnapshot(expectedCount = 3, actualCount = 2))
		assertFalse(hasCompleteItemCountSnapshot(expectedCount = 3, actualCount = 4))
		assertFalse(hasCompleteItemCountSnapshot(expectedCount = -1, actualCount = 0))
	}

	@Test
	fun albumPagesMustNotRepeatIds() {
		assertTrue(isNonOverlappingSnapshotPage(existingIds = setOf("a"), pageIds = listOf("b", "c")))
		assertFalse(isNonOverlappingSnapshotPage(existingIds = setOf("a"), pageIds = listOf("a", "b")))
		assertFalse(isNonOverlappingSnapshotPage(existingIds = emptySet(), pageIds = listOf("b", "b")))
	}
}
