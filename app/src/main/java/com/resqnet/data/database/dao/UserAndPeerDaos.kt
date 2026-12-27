package com.resqnet.data.database.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Upsert
import com.resqnet.data.database.entity.DeviceEntity
import com.resqnet.data.database.entity.KnownPeerEntity
import com.resqnet.data.database.entity.UserEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface UserDao {
    @Upsert
    suspend fun upsert(user: UserEntity)

    @Query("SELECT * FROM users LIMIT 1")
    suspend fun getActive(): UserEntity?

    @Query("SELECT * FROM users LIMIT 1")
    fun observeActive(): Flow<UserEntity?>

    @Query("SELECT * FROM users")
    fun observeAll(): Flow<List<UserEntity>>

    @Query("SELECT * FROM users WHERE userId = :userId")
    suspend fun getById(userId: String): UserEntity?

    @Query("DELETE FROM users")
    suspend fun clear()
}

@Dao
interface DeviceDao {
    @Upsert
    suspend fun upsert(device: DeviceEntity)

    @Query("SELECT * FROM devices ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<DeviceEntity>>

    @Query("SELECT * FROM devices ORDER BY lastSeenAt DESC")
    suspend fun getAll(): List<DeviceEntity>

    @Query("SELECT * FROM devices WHERE deviceId = :deviceId")
    suspend fun getById(deviceId: String): DeviceEntity?

    @Query("SELECT COUNT(*) FROM devices")
    suspend fun count(): Int

    @Query("DELETE FROM devices WHERE deviceId != :keepId AND lastSeenAt < :before")
    suspend fun deleteStale(before: Long, keepId: String)
}

@Dao
interface KnownPeerDao {
    @Upsert
    suspend fun upsert(peer: KnownPeerEntity)

    @Query("SELECT * FROM known_peers WHERE deviceId = :deviceId")
    suspend fun getById(deviceId: String): KnownPeerEntity?

    @Query("SELECT * FROM known_peers")
    suspend fun getAll(): List<KnownPeerEntity>

    @Query("SELECT * FROM known_peers ORDER BY lastSeenAt DESC")
    fun observeAll(): Flow<List<KnownPeerEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(peers: List<KnownPeerEntity>)

    @Query("DELETE FROM known_peers")
    suspend fun clear()
}
