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
internal fun <T> canPruneRemoteSnapshot(remoteSnapshot: Collection<T>): Boolean =
	remoteSnapshot.isNotEmpty()
