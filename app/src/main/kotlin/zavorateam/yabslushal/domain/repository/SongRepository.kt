/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.repository

import androidx.paging.PagingData
import kotlinx.coroutines.flow.Flow
import zavorateam.yabslushal.database.dao.SongDao
import zavorateam.yabslushal.database.entity.SyncActionType
import zavorateam.yabslushal.database.mapper.toDomainModel
import zavorateam.yabslushal.database.paging.createPagedFlow
import zavorateam.yabslushal.database.query.toSqlQuery
import zavorateam.yabslushal.domain.manager.session.SessionManager
import zavorateam.yabslushal.domain.manager.session.SyncManager
import zavorateam.yabslushal.domain.mix.MixItUpEngine
import zavorateam.yabslushal.domain.mix.MixTempo
import zavorateam.yabslushal.domain.model.DomainFilter
import zavorateam.yabslushal.domain.model.DomainSong
import zavorateam.yabslushal.domain.model.DomainSongListType
import kotlin.time.Clock

class SongRepository(
	private val songDao: SongDao,
	private val dbRepository: DbRepository,
	private val syncManager: SyncManager,
	private val sessionManager: SessionManager
) {
	suspend fun getSongById(id: String) = songDao.getSongById(id)?.toDomainModel()

	suspend fun getAppearsOnSongsForArtist(
		artistId: String,
		artistName: String,
		excludedAlbumIds: List<String>
	): List<DomainSong> {
		return songDao.getAppearsOnSongsForArtist(artistId, artistName, excludedAlbumIds)
			.map { it.toDomainModel() }
	}

	suspend fun getSimilarSongs(songId: String, count: Int = 50): Result<List<DomainSong>> =
		runCatching {
			sessionManager.api.getSimilarSongs(songId, count)
		}

	suspend fun getSongsByIds(ids: List<String>) = ids.chunked(500)
		.flatMap { songDao.getSongsByIds(it) }
		.map { it.toDomainModel() }

	suspend fun getRandomSongsList(count: Int): List<DomainSong> {
		return songDao.getRandomSongsList(count).map { it.toDomainModel() }
	}

	/** Genres present in the local library, for the Mix It Up filter dialog. */
	suspend fun getGenres(): List<String> = songDao.getDistinctGenres()
		.filter(::isReadable)
		.distinct()
		.sorted()

	/** Moods present in the local library, for the Mix It Up filter dialog. */
	suspend fun getMoods(): List<String> = songDao.getPackedMoods()
		?.split("||")
		.orEmpty()
		.filter(::isReadable)
		.distinct()
		.sorted()

	/** Reject empty, control-character and visibly mangled tag values in picker options. */
	private fun isReadable(value: String): Boolean {
		if (value.isBlank()) return false
		return value.none { char ->
			char.isISOControl() || char in '\uE000'..'\uF8FF' || char in '\u3400'..'\u9FFF'
		}
	}

	/** True when at least one local song has a usable positive BPM value. */
	suspend fun hasTempoTags(): Boolean = MixTempo.hasData(songDao.getBpmValues())

	/**
	 * Returns a bounded random pool for Mix It Up. When [downloadedIds] is supplied, only songs
	 * stored on the device are eligible; an empty set must not broaden back to the full library.
	 */
	suspend fun getMixCandidatePool(
		count: Int,
		downloadedIds: List<String>? = null
	): List<DomainSong> {
		if (count <= 0) return emptyList()
		val entities = if (downloadedIds == null) {
			songDao.getMixCandidatePool(count.coerceAtMost(MixItUpEngine.poolSize))
		} else {
			if (downloadedIds.isEmpty()) return emptyList()
			songDao.getMixCandidatePoolDownloaded(
				count.coerceAtMost(MixItUpEngine.poolSize),
				downloadedIds.distinct()
			)
		}
		return entities.map { it.toDomainModel() }
	}

	private fun getLocalData(
		listType: DomainSongListType,
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainSong>> = createPagedFlow(
		isRandom = (listType == DomainSongListType.Random),
		getRandomIds = {
			songDao.getSongIdsByQuery(
				listType.toSqlQuery(
					filters = filters,
					idsOnly = true
				)
			)
		},
		getEntityId = { it.songId },
		fetchByIds = songDao::getSongsByIds,
		getStandardQuery = { songDao.getPagedSongsByQuery(listType.toSqlQuery(reversed, filters)) },
		toDomain = { it.toDomainModel() }
	)

	private suspend fun refreshLocalData(
		listType: DomainSongListType,
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainSong>> {
		dbRepository.syncLibrarySongs().getOrThrow()
		return getLocalData(listType, reversed, filters)
	}

	suspend fun getSongs(
		fullRefresh: Boolean,
		listType: DomainSongListType,
		reversed: Boolean,
		filters: Set<DomainFilter>
	): Flow<PagingData<DomainSong>> {
		val localData = getLocalData(listType, reversed, filters)
		return if (fullRefresh) {
			refreshLocalData(listType, reversed, filters)
		} else {
			localData
		}
	}

	suspend fun isSongStarred(songId: String) = songDao.isSongStarred(songId)
	suspend fun getSongRating(songId: String) = songDao.getSongRating(songId) ?: 0
	suspend fun starSong(songId: String) {
		songDao.updateSongStarredAt(songId, Clock.System.now())
		syncManager.enqueueAction(SyncActionType.STAR, songId)
	}

	suspend fun unstarSong(songId: String) {
		songDao.updateSongStarredAt(songId, null)
		syncManager.enqueueAction(SyncActionType.UNSTAR, songId)
	}

	suspend fun rateSong(songId: String, rating: Int) {
		songDao.updateSongRating(songId, rating.takeIf { it > 0 })
		when (rating) {
			0 -> syncManager.enqueueAction(SyncActionType.STAR_0, songId)
			1 -> syncManager.enqueueAction(SyncActionType.STAR_1, songId)
			2 -> syncManager.enqueueAction(SyncActionType.STAR_2, songId)
			3 -> syncManager.enqueueAction(SyncActionType.STAR_3, songId)
			4 -> syncManager.enqueueAction(SyncActionType.STAR_4, songId)
			5 -> syncManager.enqueueAction(SyncActionType.STAR_5, songId)
		}
	}
}
