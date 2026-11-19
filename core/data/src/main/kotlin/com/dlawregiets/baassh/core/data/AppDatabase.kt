package com.dlawregiets.baassh.core.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(
    entities = [HostEntity::class, KeyEntity::class, KnownHostEntity::class, ShortcutEntity::class],
    version = 10,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun hostDao(): HostDao
    abstract fun keyDao(): KeyDao
    abstract fun knownHostDao(): KnownHostDao
    abstract fun shortcutDao(): ShortcutDao
}
