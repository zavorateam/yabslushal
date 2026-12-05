/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.server.subsonic.mapper

import dev.zt64.subsonic.api.model.StructuredLyrics as ApiStructuredLyrics
import zavorateam.yabslushal.domain.model.ServerLyricLine
import zavorateam.yabslushal.domain.model.ServerLyrics

fun ApiStructuredLyrics.toDomainModel() = ServerLyrics(
	lang = lang,
	synced = synced,
	offsetMillis = offset,
	lines = lines.map { ServerLyricLine(startMillis = it.start?.toLong(), text = it.value) }
)
