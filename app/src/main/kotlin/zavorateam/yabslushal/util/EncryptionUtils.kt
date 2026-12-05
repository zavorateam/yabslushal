/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.util

import com.russhwolf.settings.Settings
import zavorateam.yabslushal.preferences.crypto.getEncryptedPreference
import zavorateam.yabslushal.preferences.crypto.insertEncryptedPreference

fun Settings.getEncryptedString(key: String, defaultValue: String = ""): String =
	getEncryptedPreference(key, defaultValue)

fun Settings.insertEncryptedString(key: String, value: String?) = insertEncryptedPreference(key, value)
