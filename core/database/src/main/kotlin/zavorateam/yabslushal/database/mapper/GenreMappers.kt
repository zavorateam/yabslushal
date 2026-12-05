/*
 * Navic, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.database.mapper

import zavorateam.yabslushal.database.entity.GenreEntity
import zavorateam.yabslushal.database.relation.GenreWithCovers
import zavorateam.yabslushal.domain.model.DomainGenre

fun GenreEntity.toDomainModel(coverArtIds: List<String> = emptyList()) = DomainGenre(
	name = genreName,
	albumCount = albumCount,
	songCount = songCount,
	coverArtIds = coverArtIds
)

fun GenreWithCovers.toDomainModel() = genre.toDomainModel(
	coverArtIds = listOfNotNull(firstCoverArtId, secondCoverArtId)
)

fun DomainGenre.toEntity() = GenreEntity(
    genreName = name,
    albumCount = albumCount,
    songCount = songCount
)
