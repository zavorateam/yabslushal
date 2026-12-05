/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.ui.core

sealed class SyncUiState {
	object Idle : SyncUiState()
	data class Syncing(val progress: Float, val message: Int) : SyncUiState()
	data class Error(val error: Exception) : SyncUiState()
}

