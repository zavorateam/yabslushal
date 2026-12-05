/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.database.dao

/**
 * An empty remote response is ambiguous: it may be a valid empty collection or a
 * server/protocol failure. Prefer preserving the local cache over destructive pruning.
 */
fun <T> canPruneRemoteSnapshot(
	remoteSnapshot: Collection<T>,
	isComplete: Boolean = true
): Boolean = isComplete && remoteSnapshot.isNotEmpty()

/** Rejects pages that repeat IDs from the current page or an earlier page. */
fun <T> isNonOverlappingSnapshotPage(existingIds: Set<T>, pageIds: List<T>): Boolean =
	pageIds.size == pageIds.toSet().size && pageIds.none(existingIds::contains)

/** A collection detail response is safe to replace only when its advertised count matches. */
fun hasCompleteItemCountSnapshot(expectedCount: Int, actualCount: Int): Boolean =
	expectedCount >= 0 && expectedCount == actualCount
