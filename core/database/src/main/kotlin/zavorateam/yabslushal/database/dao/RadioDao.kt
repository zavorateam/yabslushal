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
import androidx.room3.Transaction
import zavorateam.yabslushal.database.entity.RadioEntity
import zavorateam.yabslushal.util.Logger

@Dao
interface RadioDao {

	@Insert(onConflict = OnConflictStrategy.REPLACE)
	suspend fun insertRadios(radios: List<RadioEntity>)

	@Query("SELECT * FROM RadioEntity ORDER BY name ASC")
	fun getRadios(): PagingSource<Int, RadioEntity>

	@Query("DELETE FROM RadioEntity WHERE radioId = :radioId")
	suspend fun deleteRadio(radioId: String)

	@Query("DELETE FROM RadioEntity")
	suspend fun clearAllRadios()

	@Query("DELETE FROM RadioEntity WHERE radioId IN (:ids)")
	suspend fun deleteRadios(ids: List<String>)

	@Query("SELECT radioId FROM RadioEntity")
	suspend fun getAllRadioIds(): List<String>

	@Transaction
	suspend fun deleteObsoleteRadios(remoteIds: Set<String>) {
		if (!canPruneRemoteSnapshot(remoteIds)) {
			Logger.w("RadioDao", "Ignoring empty remote radio snapshot; preserving local data")
			return
		}

		val obsoleteIds = getAllRadioIds().filterNot(remoteIds::contains)
		if (obsoleteIds.isNotEmpty()) {
			Logger.w("RadioDao", "Removing ${obsoleteIds.size} obsolete radios")
			obsoleteIds.chunked(500).forEach { deleteRadios(it) }
		}
	}
}
