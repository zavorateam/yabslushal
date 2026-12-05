/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.model.lyrics

import kotlinx.serialization.Serializable

@Serializable
data class LyricsProvider(
	val id: Id,
	val enabled: Boolean
) {
	@Serializable
	enum class Id {
		SERVER_PROVIDED,
		LYRICS_PLUS,
		LRCLIB,
		YANDEX
	}
}
