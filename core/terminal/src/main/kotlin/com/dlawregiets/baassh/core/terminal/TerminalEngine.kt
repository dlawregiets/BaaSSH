package com.dlawregiets.baassh.core.terminal

import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.StandardCharsets

class TerminalEngine(
    initialCols: Int = 80,
    initialRows: Int = 24,
    cellWidth: Int = 8,
    cellHeight: Int = 16,
) : AutoCloseable {

    private var handle: Long = NativeTerminal.create(
        initialCols.coerceAtLeast(1),
        initialRows.coerceAtLeast(1),
        cellWidth.coerceAtLeast(1),
        cellHeight.coerceAtLeast(1),
    )

    private val frameBuffer = ByteBuffer.allocateDirect(FRAME_BUFFER_BYTES)
        .order(ByteOrder.LITTLE_ENDIAN)

    val isValid: Boolean get() = handle != 0L

    fun feed(bytes: ByteArray): Boolean {
        if (handle == 0L || bytes.isEmpty()) return false
        return NativeTerminal.feed(handle, bytes) >= 0
    }

    fun feed(text: String): Boolean = feed(text.toByteArray(StandardCharsets.UTF_8))

    fun resize(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.resize(
            handle,
            cols.coerceAtLeast(1),
            rows.coerceAtLeast(1),
            cellWidth.coerceAtLeast(1),
            cellHeight.coerceAtLeast(1),
        ) >= 0
    }

    fun renderFrame(): TerminalFrame? {
        if (handle == 0L) return null
        val size = NativeTerminal.render(handle, frameBuffer)
        if (size <= 0) return null
        return parseFrame(frameBuffer, size)
    }

    enum class PasteResult { PASTED, EMPTY, REJECTED, FAILED }

    fun paste(text: String, allowUnsafe: Boolean = false): PasteResult {
        if (handle == 0L) return PasteResult.FAILED
        return when (NativeTerminal.paste(handle, text, allowUnsafe)) {
            0 -> PasteResult.PASTED
            1 -> PasteResult.EMPTY
            3 -> PasteResult.REJECTED
            else -> PasteResult.FAILED
        }
    }

    fun modeEnabled(mode: Int, ansi: Boolean = false): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.modeEnabled(handle, mode, ansi)
    }

    fun selectWord(row: Int, col: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.selectWord(handle, row, col)
    }

    fun extendSelection(row: Int, col: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.extendSelection(handle, row, col)
    }

    fun clearSelection() {
        if (handle != 0L) NativeTerminal.clearSelection(handle)
    }

    fun animationTick(nowMs: Long): Long? {
        if (handle == 0L) return null
        val next = NativeTerminal.animationTick(handle, nowMs)
        return if (next >= 0) next else null
    }

    fun selectionText(): String? {
        if (handle == 0L) return null
        return NativeTerminal.selectionText(handle)
    }

    fun scrollViewport(delta: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.scrollViewport(handle, delta) == 0
    }

    fun scrollbarOffset(): Long {
        if (handle == 0L) return 0
        return NativeTerminal.scrollbar(handle)?.getOrNull(1) ?: 0
    }

    fun scrollToBottom(): Boolean {
        if (handle == 0L) return false
        val bar = NativeTerminal.scrollbar(handle) ?: return false
        val total = bar.getOrElse(0) { 0L }
        val offset = bar.getOrElse(1) { 0L }
        val len = bar.getOrElse(2) { 0L }
        val delta = (total - len - offset).coerceAtMost(Int.MAX_VALUE.toLong())
        if (delta <= 0L) return false
        return NativeTerminal.scrollViewport(handle, delta.toInt()) == 0
    }

    fun hyperlinkAt(row: Int, col: Int): String? {
        if (handle == 0L) return null
        return NativeTerminal.hyperlinkAt(handle, row, col)
    }

    fun rowWrapped(row: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.rowFlags(handle, row) and 1 != 0
    }

    fun rowIsContinuation(row: Int): Boolean {
        if (handle == 0L) return false
        return NativeTerminal.rowFlags(handle, row) and 2 != 0
    }

    fun encodeFocus(focused: Boolean): ByteArray? {
        if (handle == 0L) return null
        return NativeTerminal.encodeFocus(handle, focused)
    }

    fun encodeMouse(
        action: Int,
        button: Int,
        mods: Int,
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        cellWidth: Int,
        cellHeight: Int,
    ): ByteArray? {
        if (handle == 0L) return null
        return NativeTerminal.encodeMouse(
            handle, action, button, mods, x, y, screenWidth, screenHeight, cellWidth, cellHeight,
        )
    }

    fun drainWrites(): ByteArray? {
        if (handle == 0L) return null
        return NativeTerminal.drainWrites(handle)
    }

    fun encodeKey(keyCode: Int, mods: Int, action: Int, text: String?): ByteArray? {
        if (handle == 0L) return null
        return NativeTerminal.encodeKey(handle, keyCode, mods, action, text)
    }

    fun imageInfo(imageId: Int): Pair<Int, Int>? {
        if (handle == 0L) return null
        val info = IntArray(2)
        if (NativeTerminal.imageInfo(handle, imageId, info) < 0) return null
        if (info[0] <= 0 || info[1] <= 0) return null
        return info[0] to info[1]
    }

    fun imagePixels(imageId: Int): ByteArray? {
        if (handle == 0L) return null
        val info = imageInfo(imageId) ?: return null
        val expected = info.first * info.second * 4
        val buffer = ByteBuffer.allocateDirect(expected).order(ByteOrder.LITTLE_ENDIAN)
        val written = NativeTerminal.imagePixels(handle, imageId, buffer)
        if (written != expected) return null
        val out = ByteArray(written)
        buffer.position(0)
        buffer.get(out)
        return out
    }

    override fun close() {
        if (handle != 0L) {
            NativeTerminal.destroy(handle)
            handle = 0L
        }
    }

    private fun parseFrame(buffer: ByteBuffer, size: Int): TerminalFrame? {
        if (size < HEADER_INTS * 4) return null
        buffer.position(0)
        buffer.limit(size)
        if (buffer.int != MAGIC) return null
        if (buffer.int != VERSION) return null

        val cols = buffer.int
        val rows = buffer.int
        val cursorRow = buffer.int
        val cursorCol = buffer.int
        val flags = buffer.int
        val cursorShape = buffer.int
        val imageCount = buffer.int
        val cellCount = buffer.int
        val textLen = buffer.int
        buffer.int // reserved

        val cellInts = cellCount * CELL_INTS
        val imageInts = imageCount * IMAGE_INTS
        val textOffset = (HEADER_INTS + cellInts + imageInts) * 4
        if (textOffset + textLen > size) return null
        if (cellCount != cols * rows) return null

        val cellMeta = ArrayList<IntArray>(cellCount)
        repeat(cellCount) {
            val textOff = buffer.int
            val textSize = buffer.int
            val fg = buffer.int
            val bg = buffer.int
            val style = buffer.int
            val width = buffer.int
            if (textOff < 0 || textSize < 0 || textOff + textSize > textLen) {
                return null
            }
            cellMeta += intArrayOf(textOff, textSize, fg, bg, style, width)
        }

        val images = ArrayList<TerminalImagePlacement>(imageCount)
        repeat(imageCount) {
            val imageId = buffer.int
            val generationLo = buffer.int.toLong() and 0xffffffffL
            val generationHi = buffer.int.toLong() and 0xffffffffL
            val generation = generationLo or (generationHi shl 32)
            val layer = buffer.int
            val z = buffer.int
            val col = buffer.int
            val row = buffer.int
            val offsetX = buffer.int
            val offsetY = buffer.int
            val width = buffer.int
            val height = buffer.int
            val sourceX = buffer.int
            val sourceY = buffer.int
            val sourceWidth = buffer.int
            val sourceHeight = buffer.int
            images += TerminalImagePlacement(
                imageId, generation, layer, z, col, row, offsetX, offsetY,
                width, height, sourceX, sourceY, sourceWidth, sourceHeight,
            )
        }

        val textBytes = ByteArray(textLen)
        buffer.position(textOffset)
        buffer.get(textBytes)

        val cells = ArrayList<TerminalCell>(cellCount)
        for (meta in cellMeta) {
            val textOff = meta[0]
            val textSize = meta[1]
            val text = if (textSize == 0) {
                ""
            } else {
                String(textBytes, textOff, textSize, StandardCharsets.UTF_8)
            }
            cells += TerminalCell(
                text = text,
                width = meta[5],
                foreground = meta[2],
                background = meta[3],
                style = meta[4],
            )
        }

        return TerminalFrame(
            cols = cols,
            rows = rows,
            cursorRow = cursorRow,
            cursorCol = cursorCol,
            cursorVisible = flags and 1 != 0,
            cursorBlinking = flags and 2 != 0,
            cursorShape = cursorShape,
            cells = cells,
            images = images,
        )
    }

    private companion object {
        const val MAGIC = 0x53485554 // "SHUT"
        const val VERSION = 1
        const val HEADER_INTS = 12
        const val CELL_INTS = 6
        const val IMAGE_INTS = 15
        const val FRAME_BUFFER_BYTES = 4 * 1024 * 1024
    }
}
