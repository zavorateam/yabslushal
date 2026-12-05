/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.widgets.turntable

import zavorateam.yabslushal.widgets.nowplaying.NowPlayingReceiver

class TurnTableReceiver : NowPlayingReceiver() {
	override val widgetClass = TurnTableWidget::class.java
}
