/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.repository

import androidx.paging.PagingData
import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.map
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.random.Random
import kotlin.time.Clock
import zavorateam.yabslushal.database.dao.AlbumDao
import zavorateam.yabslushal.database.dao.LetterCount
import zavorateam.yabslushal.database.entity.SyncActionType
import zavorateam.yabslushal.database.mapper.toDomainModel
import zavorateam.yabslushal.database.query.getAlbumLetterCountsQuery
import zavorateam.yabslushal.database.query.toSqlQuery
import zavorateam.yabslushal.domain.manager.session.SyncManager
import zavorateam.yabslushal.domain.model.DomainAlbum
import zavorateam.yabslushal.domain.model.DomainAlbumListType
import zavorateam.yabslushal.domain.model.DomainFilter

class AlbumRepository(
	private val albumDao: AlbumDao,
	private val syncManager: SyncManager,
	private val dbRepository: DbRepository
) {
	suspend fun getAlbumById(id: String) = albumDao.getAlbumById(id)?.toDomainModel()

	private fun getLocalData(
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> {
		val randomSeed = if (listType == DomainAlbumListType.Random) {
			Random.nextInt(1, Int.MAX_VALUE)
		} else {
			1
		}
		return Pager(
			config = PagingConfig(pageSize = 20, maxSize = 100),
			pagingSourceFactory = {
				albumDao.getAlbumsByQuery(
					listType.toSqlQuery(reversed, filters, randomSeed)
				)
			}
		).flow.map { pagingData -> pagingData.map { it.toDomainModel() } }
	}

	private suspend fun refreshLocalData(
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> {
		dbRepository.syncLibrarySongs().getOrThrow()
		return getLocalData(listType, reversed, filters)
	}

	suspend fun getAlbums(
		fullRefresh: Boolean,
		listType: DomainAlbumListType,
		reversed: Boolean,
		filters: Set<DomainFilter> = emptySet()
	): Flow<PagingData<DomainAlbum>> {
		val localData = getLocalData(listType, reversed, filters)
		return if (fullRefresh) {
			refreshLocalData(listType, reversed, filters)
		} else {
			localData
		}
	}

	suspend fun isAlbumStarred(albumId: String) = albumDao.isAlbumStarred(albumId)
	suspend fun getAlbumRating(albumId: String) = albumDao.getAlbumRating(albumId) ?: 0

	suspend fun starAlbum(albumId: String) {
		albumDao.updateAlbumStarredAt(albumId, Clock.System.now())
		syncManager.enqueueAction(SyncActionType.STAR, albumId)
	}

	suspend fun unstarAlbum(albumId: String) {
		albumDao.updateAlbumStarredAt(albumId, null)
		syncManager.enqueueAction(SyncActionType.UNSTAR, albumId)
	}

	suspend fun rateAlbum(albumId: String, rating: Int) {
		albumDao.updateAlbumRating(albumId, rating.takeIf { it > 0 })
		when (rating) {
			0 -> syncManager.enqueueAction(SyncActionType.STAR_0, albumId)
			1 -> syncManager.enqueueAction(SyncActionType.STAR_1, albumId)
			2 -> syncManager.enqueueAction(SyncActionType.STAR_2, albumId)
			3 -> syncManager.enqueueAction(SyncActionType.STAR_3, albumId)
			4 -> syncManager.enqueueAction(SyncActionType.STAR_4, albumId)
			5 -> syncManager.enqueueAction(SyncActionType.STAR_5, albumId)
		}
	}

	fun getAlbumLetterCounts(
		reversed: Boolean = false,
		filters: Set<DomainFilter> = emptySet()
	): Flow<List<LetterCount>> {
		return albumDao.getAlbumLetterCounts(getAlbumLetterCountsQuery(reversed, filters))
	}
}
