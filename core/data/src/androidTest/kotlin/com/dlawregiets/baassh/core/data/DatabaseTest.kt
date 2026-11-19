package com.dlawregiets.baassh.core.data

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseTest {
    @Test
    fun hostsPersistAndDatabaseIsEncrypted() = runBlocking {
        System.loadLibrary("sqlcipher")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "baassh-test-${System.nanoTime()}.db"
        context.deleteDatabase(name)
        val passphrase = "test-passphrase-32-bytes-long!!".toByteArray()
        val db = Room.databaseBuilder(context, AppDatabase::class.java, name)
            .openHelperFactory(SupportOpenHelperFactory(passphrase))
            .build()
        val host = HostEntity(
            id = "h1",
            name = "secret-host",
            host = "10.0.0.1",
            port = 22,
            username = "alice",
            authMode = "KEY",
            keyId = null,
            passwordSecretId = null,
            startupCommand = null,
            keepAliveSeconds = 30,
            colorTag = null,
            sortOrder = 0,
            createdAt = 1L,
            updatedAt = 1L,
            lastConnectedAt = null,
        )
        db.hostDao().upsert(host)
        assertEquals("secret-host", db.hostDao().get("h1")?.name)
        val known = RoomKnownHostRepository(db.knownHostDao())
        known.trust("example.test", 22, "ssh-ed25519", "SHA256:abc")
        assertEquals("SHA256:abc", known.find("example.test", 22, "ssh-ed25519")?.fingerprintSha256)
        val shortcuts = RoomShortcutRepository(db.shortcutDao())
        shortcuts.ensureDefaults()
        assertEquals(13, db.shortcutDao().getAll().size)
        val allShortcuts = db.shortcutDao().getAll().sortedBy { it.order }
        assertEquals(
            listOf("ctrl", "tab", "pgup", "up", "down", "left", "right", "default-break", "esc", "paste", "pgdn", "home", "end"),
            allShortcuts.map { it.id },
        )
        assertTrue(allShortcuts.first { it.id == "default-break" }.lineBreak)
        assertEquals("\u001b[H", allShortcuts.first { it.id == "home" }.payload)
        assertEquals("\u001b[F", allShortcuts.first { it.id == "end" }.payload)
        val first = db.shortcutDao().getAll().first()
        shortcuts.move(first.id, 1)
        assertEquals(first.id, db.shortcutDao().getAll()[1].id)
        db.shortcutDao().upsert(
            ShortcutEntity(
                id = "break",
                label = "Line break",
                payload = "",
                order = 99,
                enabled = true,
                lineBreak = true,
            ),
        )
        assertTrue(db.shortcutDao().getAll().first { it.id == "break" }.lineBreak)
        db.close()

        val file = context.getDatabasePath(name)
        assertTrue(file.exists())
        val bytes = file.readBytes()
        val text = String(bytes, Charsets.ISO_8859_1)
        assertFalse("plaintext host leaked", text.contains("secret-host"))
        assertFalse("plaintext user leaked", text.contains("alice"))
        context.deleteDatabase(name)
        Unit
    }
}
