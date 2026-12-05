/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.sync

import kotlinx.coroutines.CancellationException
import kotlinx.serialization.json.Json
import zavorateam.yabslushal.database.dao.PlaylistDao
import zavorateam.yabslushal.database.dao.SyncActionDao
import zavorateam.yabslushal.database.entity.CreatePlaylistContent
import zavorateam.yabslushal.database.entity.PlaylistSongCrossRef
import zavorateam.yabslushal.database.entity.SyncActionType
import zavorateam.yabslushal.database.mapper.toEntity
import zavorateam.yabslushal.domain.manager.session.SessionManager
import zavorateam.yabslushal.util.Logger

class SyncActionProcessor(
	private val syncDao: SyncActionDao,
	private val playlistDao: PlaylistDao,
	private val sessionManager: SessionManager
) {
	suspend fun processPending(): Result<Unit> {
		try {
			while (true) {
				val actions = syncDao.getPendingActions()
				if (actions.isEmpty()) return Result.success(Unit)

				for ((id, actionType, itemId, content, time) in actions) {
					when (actionType) {
						SyncActionType.STAR -> sessionManager.api.star(itemId)
						SyncActionType.UNSTAR -> sessionManager.api.unstar(itemId)
						SyncActionType.DELETE_PLAYLIST ->
							sessionManager.api.deletePlaylist(itemId)

						SyncActionType.SCROBBLE -> sessionManager.api.scrobble(
							itemId,
							submission = true,
							time = time
						)

						SyncActionType.STAR_0 -> sessionManager.api.setRating(itemId, 0)
						SyncActionType.STAR_1 -> sessionManager.api.setRating(itemId, 1)
						SyncActionType.STAR_2 -> sessionManager.api.setRating(itemId, 2)
						SyncActionType.STAR_3 -> sessionManager.api.setRating(itemId, 3)
						SyncActionType.STAR_4 -> sessionManager.api.setRating(itemId, 4)
						SyncActionType.STAR_5 -> sessionManager.api.setRating(itemId, 5)

						SyncActionType.CREATE_PLAYLIST -> {
							val contentObj = content?.let {
								Json.decodeFromString<CreatePlaylistContent>(it)
							} ?: throw IllegalStateException("CREATE_PLAYLIST action $id has no content")
							require(contentObj.name.isNotBlank()) {
								"CREATE_PLAYLIST action $id has a blank playlist name"
							}
							val remotePlaylist = sessionManager.api.createPlaylist(contentObj.name, contentObj.songIds)
							val remoteEntity = remotePlaylist.toEntity()

							val remoteCrossRefs = if (remotePlaylist.songs.isNotEmpty()) {
								remotePlaylist.songs.mapIndexed { index, song ->
									PlaylistSongCrossRef(playlistId = remotePlaylist.id, songId = song.id, position = index)
								}
							} else {
								contentObj.songIds.mapIndexed { index, songId ->
									PlaylistSongCrossRef(playlistId = remotePlaylist.id, songId = songId, position = index)
								}
							}
							playlistDao.replacePlaylist(itemId, remoteEntity, remoteCrossRefs)

							syncDao.updateItemId(oldItemId = itemId, newItemId = remotePlaylist.id)
						}
					}

					syncDao.removeAction(id)
					Logger.i(
						"SyncActionProcessor",
						"Successfully synced $actionType for $itemId"
					)
				}
			}
		} catch (e: CancellationException) {
			throw e
		} catch (e: Exception) {
			Logger.e("SyncActionProcessor", "Network failed. Action left in queue.", e)
			return Result.failure(e)
		}
	}
}
