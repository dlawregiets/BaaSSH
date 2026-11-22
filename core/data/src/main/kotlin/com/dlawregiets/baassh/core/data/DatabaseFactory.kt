package com.dlawregiets.baassh.core.data

import android.content.Context
import androidx.room.Room
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.dlawregiets.baassh.core.security.SecretStore
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

object DatabaseFactory {
    fun create(context: Context, secretStore: SecretStore): AppDatabase {
        System.loadLibrary("sqlcipher")
        val passphrase = secretStore.databasePassphrase()
        return Room.databaseBuilder(context, AppDatabase::class.java, "baassh.db")
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6, MIGRATION_6_7, MIGRATION_7_8, MIGRATION_8_9, MIGRATION_9_10, MIGRATION_10_11)
            .build()
    }
}

private val MIGRATION_1_2 = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS known_hosts (" +
                "id TEXT NOT NULL PRIMARY KEY, " +
                "host TEXT NOT NULL, port INTEGER NOT NULL, keyType TEXT NOT NULL, " +
                "fingerprintSha256 TEXT NOT NULL, firstSeenAt INTEGER NOT NULL, lastSeenAt INTEGER NOT NULL)",
        )
    }
}

private val MIGRATION_2_3 = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS shortcuts (" +
                "id TEXT NOT NULL PRIMARY KEY, label TEXT NOT NULL, payload TEXT NOT NULL, " +
                "`order` INTEGER NOT NULL, enabled INTEGER NOT NULL)",
        )
    }
}

private val MIGRATION_3_4 = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        if (!db.hasTable("ssh_keys")) {
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS ssh_keys (" +
                    "id TEXT NOT NULL PRIMARY KEY, name TEXT NOT NULL, algorithm TEXT NOT NULL, " +
                    "publicKeyOpenSsh TEXT NOT NULL, fingerprintSha256 TEXT NOT NULL, " +
                    "privateKeySecretId TEXT NOT NULL, requiresBiometric INTEGER NOT NULL, " +
                    "createdAt INTEGER NOT NULL)",
            )
        }
        if (!db.hasColumn("ssh_keys", "passphraseSecretId")) {
            db.execSQL("ALTER TABLE ssh_keys ADD COLUMN passphraseSecretId TEXT")
        }
    }
}

private fun SupportSQLiteDatabase.hasTable(name: String): Boolean =
    query("SELECT name FROM sqlite_master WHERE type='table' AND name=?", arrayOf(name)).use { it.moveToFirst() }

private fun SupportSQLiteDatabase.hasColumn(table: String, column: String): Boolean =
    query("PRAGMA table_info($table)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            if (cursor.getString(nameIndex) == column) return true
        }
        false
    }

private val MIGRATION_4_5 = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "INSERT OR IGNORE INTO shortcuts (id, label, payload, `order`, enabled) " +
                "VALUES ('home', 'HOME', char(27)||'[H', (SELECT COALESCE(MAX(`order`) + 1, 0) FROM shortcuts), 1)",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO shortcuts (id, label, payload, `order`, enabled) " +
                "VALUES ('end', 'END', char(27)||'[F', (SELECT COALESCE(MAX(`order`) + 1, 0) FROM shortcuts), 1)",
        )
    }
}

private val MIGRATION_5_6 = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shortcuts ADD COLUMN lineBreak INTEGER NOT NULL DEFAULT 0")
    }
}

private val MIGRATION_6_7 = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shortcuts ADD COLUMN action TEXT NOT NULL DEFAULT 'TEXT'")
        db.execSQL("UPDATE shortcuts SET `order` = `order` + 3")
        db.execSQL(
            "INSERT OR IGNORE INTO shortcuts (id, label, payload, `order`, enabled, lineBreak, action) " +
                "VALUES ('paste', 'PASTE', '', 0, 1, 0, 'PASTE')",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO shortcuts (id, label, payload, `order`, enabled, lineBreak, action) " +
                "VALUES ('ctrl', 'CTRL', '', 1, 1, 0, 'CTRL')",
        )
        db.execSQL(
            "INSERT OR IGNORE INTO shortcuts (id, label, payload, `order`, enabled, lineBreak, action) " +
                "VALUES ('alt', 'ALT', '', 2, 1, 0, 'ALT')",
        )
    }
}

private val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE shortcuts SET payload = char(1) WHERE id = 'home'")
        db.execSQL("UPDATE shortcuts SET payload = char(5) WHERE id = 'end'")
    }
}

private val MIGRATION_8_9 = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("UPDATE shortcuts SET payload = char(27)||'[H' WHERE id = 'home' AND payload = char(1)")
        db.execSQL("UPDATE shortcuts SET payload = char(27)||'[F' WHERE id = 'end' AND payload = char(5)")
    }
}

/**
 * Reorders the untouched factory shortcut list. A list that the user changed in
 * any way (extra, removed, renamed, reordered keys) is left alone.
 */
private val MIGRATION_9_10 = object : Migration(9, 10) {    override fun migrate(db: SupportSQLiteDatabase) {
        val previousDefaults = mapOf(
            "paste" to 0, "ctrl" to 1, "alt" to 2, "esc" to 3, "tab" to 4,
            "up" to 5, "down" to 6, "right" to 7, "left" to 8, "pgup" to 9,
            "pgdn" to 10, "home" to 11, "end" to 12, "tilde" to 13, "pipe" to 14,
        )
        val actual = mutableMapOf<String, Int>()
        db.query("SELECT id, `order` FROM shortcuts").use { cursor ->
            while (cursor.moveToNext()) actual[cursor.getString(0)] = cursor.getInt(1)
        }
        if (actual != previousDefaults) return
        db.execSQL("DELETE FROM shortcuts")
        insertDefault(db, "ctrl", "CTRL", "", 0, action = "CTRL")
        insertDefault(db, "tab", "TAB", "\t", 1)
        insertDefault(db, "pgup", "PGUP", "\u001b[5~", 2)
        insertDefault(db, "up", "↑", "\u001b[A", 3)
        insertDefault(db, "down", "↓", "\u001b[B", 4)
        insertDefault(db, "left", "←", "\u001b[D", 5)
        insertDefault(db, "right", "→", "\u001b[C", 6)
        insertDefault(db, "default-break", "Line break", "", 7, lineBreak = 1)
        insertDefault(db, "esc", "ESC", "\u001b", 8)
        insertDefault(db, "paste", "PASTE", "", 9, action = "PASTE")
        insertDefault(db, "pgdn", "PGDN", "\u001b[6~", 10)
        insertDefault(db, "home", "HOME", "\u001b[H", 11)
        insertDefault(db, "end", "END", "\u001b[F", 12)
    }
}

private val MIGRATION_10_11 = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE shortcuts ADD COLUMN repeatable INTEGER NOT NULL DEFAULT 0")
    }
}

private fun insertDefault(
    db: SupportSQLiteDatabase,
    id: String,
    label: String,
    payload: String,
    order: Int,
    lineBreak: Int = 0,
    action: String = "TEXT",
) {
    db.execSQL(
        "INSERT INTO shortcuts (id, label, payload, `order`, enabled, lineBreak, action) " +
            "VALUES (?, ?, ?, ?, 1, ?, ?)",
        arrayOf(id, label, payload, order, lineBreak, action),
    )
}
