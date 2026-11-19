package com.dlawregiets.baassh.core.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface HostDao {
    @Query("SELECT * FROM hosts ORDER BY sortOrder ASC, name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<HostEntity>>

    @Query("SELECT * FROM hosts WHERE id = :id")
    fun observe(id: String): Flow<HostEntity?>

    @Query("SELECT * FROM hosts WHERE id = :id")
    suspend fun get(id: String): HostEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(host: HostEntity)

    @Query("DELETE FROM hosts WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM hosts WHERE keyId = :keyId")
    suspend fun countForKey(keyId: String): Int
}

@Dao
interface KeyDao {
    @Query("SELECT * FROM ssh_keys ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<KeyEntity>>

    @Query("SELECT * FROM ssh_keys WHERE id = :id")
    fun observe(id: String): Flow<KeyEntity?>

    @Query("SELECT * FROM ssh_keys WHERE id = :id")
    suspend fun get(id: String): KeyEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(key: KeyEntity)

    @Query("DELETE FROM ssh_keys WHERE id = :id")
    suspend fun delete(id: String)

    @Query("SELECT COUNT(*) FROM hosts WHERE keyId = :keyId")
    suspend fun countHostsUsing(keyId: String): Int
}

@Dao
interface KnownHostDao {
    @Query("SELECT * FROM known_hosts WHERE host = :host AND port = :port AND keyType = :keyType LIMIT 1")
    suspend fun find(host: String, port: Int, keyType: String): KnownHostEntity?

    @Query("SELECT * FROM known_hosts WHERE host = :host AND port = :port")
    suspend fun findAll(host: String, port: Int): List<KnownHostEntity>

    @Query("SELECT * FROM known_hosts ORDER BY host")
    fun observeAll(): Flow<List<KnownHostEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(knownHost: KnownHostEntity)

    @Query("DELETE FROM known_hosts WHERE id = :id")
    suspend fun delete(id: String)
}

@Dao
interface ShortcutDao {
    @Query("SELECT * FROM shortcuts ORDER BY `order` ASC, label ASC")
    fun observeAll(): Flow<List<ShortcutEntity>>

    @Query("SELECT * FROM shortcuts ORDER BY `order` ASC, label ASC")
    suspend fun getAll(): List<ShortcutEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(shortcut: ShortcutEntity)

    @Query("DELETE FROM shortcuts WHERE id = :id")
    suspend fun delete(id: String)
}
