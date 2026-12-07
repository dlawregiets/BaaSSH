package com.dlawregiets.baassh.core.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ShortcutAction { TEXT, CTRL, ALT, PASTE, GLIDE }

data class Shortcut(
    val id: String,
    val label: String,
    val payload: String,
    val order: Int,
    val enabled: Boolean,
    val lineBreak: Boolean = false,
    val action: ShortcutAction = ShortcutAction.TEXT,
    val repeatable: Boolean = false,
)

interface ShortcutRepository {
    fun observeAll(): Flow<List<Shortcut>>

    suspend fun ensureDefaults()

    suspend fun upsert(shortcut: Shortcut)

    suspend fun delete(id: String)

    suspend fun move(
        id: String,
        delta: Int,
    )
}

class RoomShortcutRepository(
    private val dao: ShortcutDao,
) : ShortcutRepository {
    private val moveLock = Mutex()

    override fun observeAll(): Flow<List<Shortcut>> = dao.observeAll().map { list -> list.map { it.toModel() } }

    override suspend fun ensureDefaults() {
        if (dao.getAll().isNotEmpty()) return
        DEFAULTS.forEachIndexed { index, shortcut ->
            dao.upsert(shortcut.copy(order = index).toEntity())
        }
    }

    override suspend fun upsert(shortcut: Shortcut) {
        val existing = dao.getAll().firstOrNull { it.id == shortcut.id }
        val order = existing?.order ?: (dao.getAll().maxOfOrNull { it.order } ?: -1) + 1
        dao.upsert(shortcut.copy(order = order).toEntity())
    }

    override suspend fun delete(id: String) = dao.delete(id)

    override suspend fun move(
        id: String,
        delta: Int,
    ) = moveLock.withLock {
        val all = dao.getAll()
        val index = all.indexOfFirst { it.id == id }
        if (index < 0) return
        val target = (index + delta).coerceIn(0, all.lastIndex)
        if (target == index) return
        val reordered = all.toMutableList()
        val item = reordered.removeAt(index)
        reordered.add(target, item)
        reordered.forEachIndexed { i, shortcut ->
            if (shortcut.order != i) dao.upsert(shortcut.copy(order = i))
        }
    }

    private companion object {
        const val DEFAULT_BREAK_ID = "default-break"

        val DEFAULTS =
            listOf(
                Shortcut("ctrl", "CTRL", "", 0, true, action = ShortcutAction.CTRL),
                Shortcut("tab", "TAB", "\t", 1, true),
                Shortcut("pgup", "PGUP", "\u001b[5~", 2, true),
                Shortcut("up", "↑", "\u001b[A", 3, true),
                Shortcut("down", "↓", "\u001b[B", 4, true),
                Shortcut("left", "←", "\u001b[D", 5, true),
                Shortcut("right", "→", "\u001b[C", 6, true),
                Shortcut(DEFAULT_BREAK_ID, "Line break", "", 7, true, lineBreak = true),
                Shortcut("esc", "ESC", "\u001b", 8, true),
                Shortcut("paste", "PASTE", "", 9, true, action = ShortcutAction.PASTE),
                Shortcut("pgdn", "PGDN", "\u001b[6~", 10, true),
                Shortcut("home", "HOME", "\u001b[H", 11, true),
                Shortcut("end", "END", "\u001b[F", 12, true),
            )
    }
}

private fun ShortcutEntity.toModel() =
    Shortcut(
        id = id,
        label = label,
        payload = payload,
        order = order,
        enabled = enabled,
        lineBreak = lineBreak,
        action = runCatching { ShortcutAction.valueOf(action) }.getOrDefault(ShortcutAction.TEXT),
        repeatable = repeatable,
    )

private fun Shortcut.toEntity() =
    ShortcutEntity(
        id = id,
        label = label,
        payload = payload,
        order = order,
        enabled = enabled,
        lineBreak = lineBreak,
        action = action.name,
        repeatable = repeatable,
    )
