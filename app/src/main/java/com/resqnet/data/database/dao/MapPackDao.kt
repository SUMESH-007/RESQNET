package com.resqnet.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.resqnet.data.database.entity.MapPackEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MapPackDao {

    @Query("SELECT * FROM map_packs ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MapPackEntity>>

    @Query("SELECT * FROM map_packs ORDER BY createdAt DESC")
    suspend fun all(): List<MapPackEntity>

    @Query("SELECT * FROM map_packs WHERE id = :id")
    suspend fun getById(id: String): MapPackEntity?

    @Query("SELECT COUNT(*) FROM map_packs WHERE fileName = :fileName")
    suspend fun countByFileName(fileName: String): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(pack: MapPackEntity)

    @Query("UPDATE map_packs SET downloadedTiles = :downloaded, sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateProgress(id: String, downloaded: Int, sizeBytes: Long)

    @Query("UPDATE map_packs SET status = :status, downloadedTiles = :downloaded, sizeBytes = :sizeBytes WHERE id = :id")
    suspend fun updateProgressAndStatus(id: String, status: String, downloaded: Int, sizeBytes: Long)

    @Query("UPDATE map_packs SET status = :status, error = :error WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, error: String? = null)

    @Query(
        "UPDATE map_packs SET status = :status, verified = :verified, completedAt = :completedAt, " +
            "downloadedTiles = :downloaded, sizeBytes = :sizeBytes, error = NULL WHERE id = :id"
    )
    suspend fun markFinished(
        id: String,
        status: String,
        verified: Boolean,
        completedAt: Long?,
        downloaded: Int,
        sizeBytes: Long
    )

    @Query("DELETE FROM map_packs WHERE id = :id")
    suspend fun delete(id: String)
}
