/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.database.dao

import androidx.paging.PagingSource
import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import androidx.room3.RawQuery
import androidx.room3.RoomRawQuery
import androidx.room3.Transaction
import zavorateam.yabslushal.database.entity.GenreEntity
import zavorateam.yabslushal.database.relation.GenreWithAlbums
import zavorateam.yabslushal.util.Logger

@Dao
interface GenreDao {
	@Transaction
	@RawQuery
	fun getGenresByQuery(query: RoomRawQuery): PagingSource<Int, GenreWithAlbums>

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertGenres(genres: List<GenreEntity>)

	@Query("DELETE FROM GenreEntity WHERE genreName = :genreName")
	suspend fun deleteGenre(genreName: String)

	@Query("DELETE FROM GenreEntity")
	suspend fun clearAllGenres()

	@Query("DELETE FROM GenreEntity WHERE genreName IN (:names)")
	suspend fun deleteGenres(names: List<String>)

	@Query("SELECT genreName FROM GenreEntity")
	suspend fun getAllGenreNames(): List<String>

	@Transaction
	suspend fun deleteObsoleteGenres(remoteNames: Set<String>) {
		if (!canPruneRemoteSnapshot(remoteNames)) {
			Logger.w("GenreDao", "Ignoring empty remote genre snapshot; preserving local data")
			return
		}

		val obsoleteNames = getAllGenreNames().filterNot(remoteNames::contains)
		if (obsoleteNames.isNotEmpty()) {
			Logger.w("GenreDao", "Removing ${obsoleteNames.size} obsolete genres")
			obsoleteNames.chunked(500).forEach { deleteGenres(it) }
		}
	}
}
