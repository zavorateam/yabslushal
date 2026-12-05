/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.model

import androidx.compose.runtime.Immutable

@Immutable
enum class DomainPlaylistListType {
	Name,
	DateAdded,
	Duration,
	Random
}
