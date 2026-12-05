/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.model.lyrics

import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder

@Serializable
data class LyricsProvider(
	val id: Id,
	val enabled: Boolean
) {
	@Serializable(with = LyricsProviderIdSerializer::class)
	enum class Id {
		SERVER_PROVIDED,
		LYRICS_PLUS,
		LRCLIB,
		YANDEX
	}
}

/**
 * Reads the previous persisted provider name while always writing the current
 * canonical enum name. This keeps existing settings usable after the rename.
 */
object LyricsProviderIdSerializer : KSerializer<LyricsProvider.Id> {
	override val descriptor: SerialDescriptor =
		PrimitiveSerialDescriptor("LyricsProvider.Id", PrimitiveKind.STRING)

	override fun serialize(encoder: Encoder, value: LyricsProvider.Id) {
		encoder.encodeString(value.name)
	}

	override fun deserialize(decoder: Decoder): LyricsProvider.Id {
		val value = decoder.decodeString()
		return when (value) {
			"SUBSONIC" -> LyricsProvider.Id.SERVER_PROVIDED
			else -> LyricsProvider.Id.entries.firstOrNull { it.name == value }
				?: throw SerializationException("Unknown lyrics provider ID: $value")
		}
	}
}
