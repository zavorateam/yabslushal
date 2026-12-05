/*
 * Yabslushal, a Subsonic music streaming app for Android
 * Copyright (c) 2026 paige
 * SPDX-License-Identifier: GPL-3.0-only
 */

package zavorateam.yabslushal.domain.repository

import androidx.room3.concurrent.AtomicInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import zavorateam.yabslushal.R
import zavorateam.yabslushal.database.dao.AlbumDao
import zavorateam.yabslushal.database.dao.ArtistDao
import zavorateam.yabslushal.database.dao.GenreDao
import zavorateam.yabslushal.database.dao.LyricDao
import zavorateam.yabslushal.database.dao.PlaylistDao
import zavorateam.yabslushal.database.dao.RadioDao
import zavorateam.yabslushal.database.dao.SongDao
import zavorateam.yabslushal.database.dao.SyncActionDao
import zavorateam.yabslushal.database.dao.canPruneRemoteSnapshot
import zavorateam.yabslushal.database.dao.hasCompleteItemCountSnapshot
import zavorateam.yabslushal.database.dao.isNonOverlappingSnapshotPage
import zavorateam.yabslushal.database.entity.AlbumEntity
import zavorateam.yabslushal.database.entity.ArtistEntity
import zavorateam.yabslushal.database.entity.PlaylistEntity
import zavorateam.yabslushal.database.entity.PlaylistSongCrossRef
import zavorateam.yabslushal.database.entity.SongEntity
import zavorateam.yabslushal.database.mapper.toDomainModel
import zavorateam.yabslushal.database.mapper.toEntity
import zavorateam.yabslushal.domain.manager.session.SessionManager
import zavorateam.yabslushal.domain.model.DomainAlbum
import zavorateam.yabslushal.domain.model.DomainAlbumListType
import zavorateam.yabslushal.domain.model.DomainArtist
import zavorateam.yabslushal.domain.server.ServerException
import zavorateam.yabslushal.util.Logger
import kotlin.coroutines.cancellation.CancellationException

class DbRepository(
	private val albumDao: AlbumDao,
	private val playlistDao: PlaylistDao,
	private val songDao: SongDao,
	private val genreDao: GenreDao,
	private val artistDao: ArtistDao,
	private val radioDao: RadioDao,
	private val lyricDao: LyricDao,
	private val syncDao: SyncActionDao,
	private val sessionManager: SessionManager
) {
	private val concurrentRequestLimit = Semaphore(4)
	private val albumFetchBatchSize = 4

	private val dbChunkSize = 500 // should be enough

	private suspend fun isJellyfinServer(): Boolean =
		sessionManager.api.serverInfo().type.equals("jellyfin", ignoreCase = true)

	private suspend fun <T> runDbOp(block: suspend () -> T): Result<T> =
		withContext(Dispatchers.IO) {
			try {
				Result.success(block())
			} catch (e: Exception) {
				if (e is CancellationException) throw e
				Result.failure(e)
			}
		}

	suspend fun removeEverything(): Result<Unit> = runDbOp {
		albumDao.clearAllAlbums()
		playlistDao.clearAllPlaylists()
		songDao.clearAllSongs()
		genreDao.clearAllGenres()
		artistDao.clearAllArtists()
		radioDao.clearAllRadios()
		lyricDao.clearAllLyrics()
		syncDao.clearAllActions()
		Logger.i("DbRepository", "Database wiped completely.")
	}

	suspend fun syncEverything(
		onProgress: suspend (Float, Int) -> Unit = { _, _ -> }
	): Result<Unit> = runDbOp {
		coroutineScope {
			val progressCallback: suspend (Float, Int) -> Unit = { progress: Float, message: Int ->
				Logger.i("DbRepository", "$progress message=$message")
				onProgress(progress, message)
			}

			progressCallback(0.0f, R.string.info_syncing)

			progressCallback(0.01f, R.string.info_syncing_genres)
			syncGenres().getOrThrow()

			progressCallback(0.02f, R.string.info_syncing_radios)
			try {
				syncRadios().getOrThrow()
			} catch (ex: ServerException) {
				Logger.e(
					tag = "DbRepository",
					msg = "could not sync radio stations, maybe this server doesn't support it",
					tr = ex
				)
			}

			progressCallback(0.04f, R.string.info_syncing_artists)
			syncArtists().getOrThrow()

			progressCallback(0.07f, R.string.info_syncing_playlists)
			val playlists = syncPlaylists().getOrThrow()
			val canPrunePlaylistSnapshot = !isJellyfinServer()
			val hasUnrefreshedCachedPlaylists =
				playlists.isEmpty() && playlistDao.getAllPlaylistIds().isNotEmpty()
			val playlistSnapshotComplete =
				canPrunePlaylistSnapshot &&
				!hasUnrefreshedCachedPlaylists &&
				canPruneRemoteSnapshot(playlists.map { it.playlistId })

			val validAlbumIds = mutableSetOf<String>()
			val validSongIds = mutableSetOf<String>()

			val libraryResult = syncLibrarySongs { localProgress, message ->
				val globalProgress = 0.10f + (localProgress * 0.65f)
				progressCallback(globalProgress, message)
			}.getOrThrow()

			validAlbumIds.addAll(libraryResult.first)
			validSongIds.addAll(libraryResult.second)
			val hasUnrefreshedCachedAlbums =
				libraryResult.first.isEmpty() && albumDao.getAlbumCount() > 0

			val totalPlaylists = playlists.size
			if (totalPlaylists > 0) {
				val completedPlaylists = AtomicInt(0)

				val playlistSongIds = playlists.map { playlist ->
					async {
						concurrentRequestLimit.withPermit {
							val ids = syncPlaylistSongs(playlist.playlistId).getOrThrow()
							val done = completedPlaylists.incrementAndGet()
							val globalProgress = 0.75f + (0.25f * (done.toFloat() / totalPlaylists))
							progressCallback(globalProgress, R.string.info_syncing_playlists)
							ids
						}
					}
				}.awaitAll()
				playlistSongIds.forEach { validSongIds.addAll(it) }
			}

			if (canPruneRemoteSnapshot(
				playlists.map { it.playlistId },
				isComplete = playlistSnapshotComplete
			)) {
				playlistDao.deleteObsoletePlaylists(playlists.map { it.playlistId }.toSet())
			} else {
				Logger.w("DbRepository", "Playlist snapshot was empty or incomplete; preserving cached playlists")
			}

			if (canPruneRemoteSnapshot(
				validAlbumIds,
				isComplete = !hasUnrefreshedCachedAlbums
			)) {
				albumDao.deleteObsoleteAlbums(validAlbumIds)
				if (playlistSnapshotComplete && !hasUnrefreshedCachedAlbums) {
					songDao.deleteObsoleteSongs(validSongIds)
				} else {
					Logger.w(
						"DbRepository",
						"Playlist snapshot was incomplete; preserving cached songs that may belong to unlisted playlists"
					)
				}
			} else {
				Logger.w(
					"DbRepository",
					"Library snapshot was empty or incomplete; preserving cached albums and songs instead of pruning"
				)
			}

			if (hasUnrefreshedCachedPlaylists || hasUnrefreshedCachedAlbums) {
				throw IllegalStateException("Remote library snapshot was empty or incomplete; retrying sync")
			}

			progressCallback(1.0f, R.string.info_syncing_finished)
		}
	}

	suspend fun syncLibrarySongs(
		onProgress: suspend (Float, Int) -> Unit = { _, _ -> }
	): Result<Pair<Set<String>, Set<String>>> = runDbOp {
		val pageSize = 500
		var offset = 0
		val allAlbumSummaries = mutableListOf<DomainAlbum>()
		val seenAlbumIds = mutableSetOf<String>()

		onProgress(0.0f, R.string.info_syncing_albums)
		while (true) {
			val batch =
				sessionManager.api.getAlbums(
					DomainAlbumListType.AlphabeticalByName,
					pageSize,
					offset
				)
			if (batch.isEmpty()) break

			val batchIds = batch.map { it.id }
			if (!isNonOverlappingSnapshotPage(seenAlbumIds, batchIds)) {
				throw IllegalStateException(
					"Album list pagination repeated IDs at offset $offset; refusing to use an incomplete snapshot"
				)
			}
			seenAlbumIds.addAll(batchIds)
			allAlbumSummaries.addAll(batch)
			offset += batch.size
		}

		if (allAlbumSummaries.isEmpty()) {
			Logger.w(
				"DbRepository",
				"Album list endpoint returned an empty snapshot; local data will be preserved"
			)
			return@runDbOp emptySet<String>() to emptySet()
		}

		val totalAlbums = allAlbumSummaries.size
		val completedAlbums = AtomicInt(0)
		var finalSongsSynced = 0

		val allValidAlbumIds = mutableSetOf<String>()
		val allValidSongIds = mutableSetOf<String>()

		onProgress(0.1f, R.string.info_syncing_albums)

		val summariesMap = allAlbumSummaries.associateBy { it.id }
		val albumBatch = mutableListOf<AlbumEntity>()
		val songBatch = mutableListOf<SongEntity>()

		for (summaryBatch in allAlbumSummaries.chunked(albumFetchBatchSize)) {
			val albums = coroutineScope {
				summaryBatch.map { summary ->
					async {
						concurrentRequestLimit.withPermit {
							sessionManager.api.getAlbum(summary.id)
						}
					}
				}.awaitAll()
			}

			for (album in albums) {
				check(hasCompleteItemCountSnapshot(album.songCount, album.songs.size)) {
					"Album ${album.id} returned ${album.songs.size} songs but advertises ${album.songCount}; refusing to prune an incomplete library snapshot"
				}
				val summary = summariesMap[album.id]
				val albumEntity = album.toEntity(
					artistIdOverride = summary?.artistId,
					artistNameOverride = summary?.artistName
				)
				albumBatch.add(albumEntity)
				allValidAlbumIds.add(albumEntity.albumId)

				album.songs.forEach { song ->
					val songEntity = song.toEntity(
						artistIdOverride = albumEntity.artistId.takeIf { song.artistId.isBlank() },
						artistNameOverride = albumEntity.artistName.takeIf { song.artistName.isNullOrBlank() }
					)
					songBatch.add(songEntity)
					allValidSongIds.add(songEntity.songId)
				}

				if (albumBatch.size >= dbChunkSize || songBatch.size >= 1500) {
					albumDao.insertAlbums(albumBatch)
					songDao.insertSongs(songBatch)
					finalSongsSynced += songBatch.size
					albumBatch.clear()
					songBatch.clear()
				}

				val done = completedAlbums.incrementAndGet()
				val fetchProgress = 0.1f + (0.8f * (done.toFloat() / totalAlbums))
				onProgress(fetchProgress, R.string.info_syncing_albums)
			}
		}

		if (albumBatch.isNotEmpty() || songBatch.isNotEmpty()) {
			if (albumBatch.isNotEmpty()) albumDao.insertAlbums(albumBatch)
			if (songBatch.isNotEmpty()) songDao.insertSongs(songBatch)
			finalSongsSynced += songBatch.size
		}

		Logger.i(
			"DbRepository",
			"- Sync result: $totalAlbums albums, $finalSongsSynced songs"
		)

		onProgress(1.0f, R.string.info_syncing_saved)
		allValidAlbumIds to allValidSongIds
	}

	suspend fun syncPlaylists(): Result<List<PlaylistEntity>> = runDbOp {
		val remotePlaylists = sessionManager.api.getPlaylists()
		val playlistEntities = remotePlaylists.map { it.toEntity() }
		playlistEntities.chunked(dbChunkSize).forEach { chunk ->
			playlistDao.insertPlaylists(chunk)
		}

		Logger.i("DbRepository", "- Playlist sync result: ${playlistEntities.size} playlists found")

		playlistEntities
	}

	suspend fun syncPlaylistSongs(playlistId: String): Result<Set<String>> = runDbOp {
		val playlist = sessionManager.api.getPlaylist(playlistId)
		check(playlist.id == playlistId) {
			"Playlist detail response ID ${playlist.id} did not match requested ID $playlistId"
		}
		val songEntities = playlist.songs.map { it.toEntity() }
		check(hasCompleteItemCountSnapshot(playlist.songCount, songEntities.size)) {
			"Playlist $playlistId returned ${songEntities.size} songs but advertises ${playlist.songCount}; preserving cached playlist songs"
		}
		val songIds = songEntities.map { it.songId }.toSet()

		songEntities.chunked(dbChunkSize).forEach { chunk ->
			songDao.insertSongs(chunk)
		}

		val crossRefs = songEntities.mapIndexed { index, it ->
			PlaylistSongCrossRef(playlistId = playlistId, songId = it.songId, position = index)
		}

		playlistDao.replacePlaylistSongs(playlistId, crossRefs)

		Logger.i("DbRepository", "- Playlist [$playlistId] synced: ${songEntities.size} songs")
		songIds
	}

	suspend fun syncGenres(): Result<Unit> = runDbOp {
		val remoteGenres = sessionManager.api.getGenres()
		val entities = remoteGenres.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			genreDao.insertGenres(chunk)
		}
		if (isJellyfinServer()) {
			Logger.w("DbRepository", "Skipping genre pruning because Jellyfin collection pagination metadata is unavailable")
		} else if (canPruneRemoteSnapshot(entities)) {
			genreDao.deleteObsoleteGenres(entities.map { it.genreName }.toSet())
		} else {
			Logger.w("DbRepository", "Genre snapshot was empty or incomplete; preserving cached genres")
		}

		Logger.i("DbRepository", "- Genres Synced: ${entities.size} genres found")
	}

	suspend fun syncArtists(): Result<Unit> = runDbOp {
		//val pageSize = 500
		//var offset = 0
		val artists = mutableListOf<ArtistEntity>()

		// reverting this for now
		// see https://github.com/ssalggnikool/Navic/issues/521

		//try {
		//	while (true) {
		//		val batch = sessionManager.api.searchID3(
		//			query = "", artistCount = pageSize, artistOffset = offset
		//		).artists.map { it.toEntity() }
		//		if (batch.isEmpty()) break
		//		artists.addAll(batch)
		//		if (batch.size < pageSize) break
		//		offset += pageSize
		//	}
		//	// because some servers like to not give an error...?
		//	require(artists.isNotEmpty())
		//} catch (ex: Exception) {
		//	Logger.w(
		//		"DbRepository",
		//		"could not sync artists from search3 endpoint, trying getArtists",
		//		ex
		//	)
		//	artists.clear()

		val batch = sessionManager.api.getArtists()
			.map { it.toEntity() }
		artists.addAll(batch)
		//}

		artists.chunked(dbChunkSize).forEach { chunk ->
			artistDao.insertArtists(chunk)
		}
		if (isJellyfinServer()) {
			Logger.w("DbRepository", "Skipping artist pruning because Jellyfin collection pagination metadata is unavailable")
		} else if (canPruneRemoteSnapshot(artists)) {
			artistDao.deleteObsoleteArtists(artists.map { it.artistId }.toSet())
		} else {
			Logger.w("DbRepository", "Artist snapshot was empty or incomplete; preserving cached artists")
		}

		Logger.i("DbRepository", "- Artists Synced: ${artists.size} artists found")
	}

	suspend fun syncRadios(): Result<Unit> = runDbOp {
		val remoteRadios = sessionManager.radio?.getRadioStations().orEmpty()
		val entities = remoteRadios.map { it.toEntity() }

		entities.chunked(dbChunkSize).forEach { chunk ->
			radioDao.insertRadios(chunk)
		}
		if (canPruneRemoteSnapshot(entities)) {
			radioDao.deleteObsoleteRadios(entities.map { it.radioId }.toSet())
		} else {
			Logger.w("DbRepository", "Radio snapshot was empty or unavailable; preserving cached radio stations")
		}

		Logger.i("DbRepository", "- Radios Synced: ${entities.size} stations found")
	}

	suspend fun fetchArtistMetadata(artistId: String): Result<DomainArtist> = runDbOp {
		val artistInfo = sessionManager.api.getArtistInfo(artistId)
		val simIds = artistInfo.similarArtists.map { it.id }

		val currentEntity = artistDao.getArtistById(artistId)
			?: throw Exception("Artist not found in local DB")

		val updatedEntity = currentEntity.copy(
			biography = artistInfo.biography,
			similarArtistIds = simIds,
			lastFmUrl = artistInfo.lastFmUrl
		)

		artistDao.insertArtist(updatedEntity)

		updatedEntity.toDomainModel()
	}
}
