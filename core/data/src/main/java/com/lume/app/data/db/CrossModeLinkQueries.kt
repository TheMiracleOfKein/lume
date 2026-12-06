package com.lume.app.data.db

import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

interface CrossModeLinkQueries {
    @Query("SELECT * FROM cross_mode_links WHERE mangaSourceId = :sourceId AND mangaTitleId = :titleId ORDER BY updatedAt DESC, createdAt DESC")
    fun observeCrossModeLinksForManga(sourceId: String, titleId: String): Flow<List<CrossModeLinkEntity>>

    @Query("SELECT * FROM cross_mode_links WHERE novelSourceId = :sourceId AND novelTitleId = :titleId ORDER BY updatedAt DESC, createdAt DESC")
    fun observeCrossModeLinksForNovel(sourceId: String, titleId: String): Flow<List<CrossModeLinkEntity>>

    @Query("SELECT * FROM cross_mode_links WHERE mangaSourceId = :sourceId AND mangaTitleId = :titleId")
    suspend fun crossModeLinksForManga(sourceId: String, titleId: String): List<CrossModeLinkEntity>

    @Query("SELECT * FROM cross_mode_links WHERE novelSourceId = :sourceId AND novelTitleId = :titleId")
    suspend fun crossModeLinksForNovel(sourceId: String, titleId: String): List<CrossModeLinkEntity>

    @Query("SELECT * FROM cross_mode_links ORDER BY createdAt ASC")
    suspend fun allCrossModeLinks(): List<CrossModeLinkEntity>

    @Query(
        "SELECT * FROM cross_mode_links WHERE mangaSourceId = :mangaSourceId AND mangaTitleId = :mangaTitleId " +
            "AND novelSourceId = :novelSourceId AND novelTitleId = :novelTitleId LIMIT 1",
    )
    suspend fun getCrossModeLink(
        mangaSourceId: String,
        mangaTitleId: String,
        novelSourceId: String,
        novelTitleId: String,
    ): CrossModeLinkEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertCrossModeLink(item: CrossModeLinkEntity)

    @Query(
        "DELETE FROM cross_mode_links WHERE mangaSourceId = :mangaSourceId AND mangaTitleId = :mangaTitleId " +
            "AND novelSourceId = :novelSourceId AND novelTitleId = :novelTitleId",
    )
    suspend fun deleteCrossModeLink(
        mangaSourceId: String,
        mangaTitleId: String,
        novelSourceId: String,
        novelTitleId: String,
    )
}
