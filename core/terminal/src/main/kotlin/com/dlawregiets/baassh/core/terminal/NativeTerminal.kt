package com.dlawregiets.baassh.core.terminal

/** JNI bridge. Keep method names in sync with native/src/terminal_jni.c. */
internal object NativeTerminal {
    init {
        System.loadLibrary("baassh-core")
    }

    external fun create(cols: Int, rows: Int, cellWidth: Int, cellHeight: Int): Long
    external fun destroy(handle: Long)
    external fun feed(handle: Long, bytes: ByteArray): Int
    external fun resize(handle: Long, cols: Int, rows: Int, cellWidth: Int, cellHeight: Int): Int
    external fun encodeKey(handle: Long, keyCode: Int, mods: Int, action: Int, text: String?): ByteArray?
    external fun drainWrites(handle: Long): ByteArray?
    external fun paste(handle: Long, text: String, allowUnsafe: Boolean): Int
    external fun modeEnabled(handle: Long, mode: Int, ansi: Boolean): Boolean
    external fun encodeFocus(handle: Long, focused: Boolean): ByteArray?
    external fun scrollViewport(handle: Long, delta: Int): Int
    external fun hyperlinkAt(handle: Long, row: Int, col: Int): String?
    external fun rowFlags(handle: Long, row: Int): Int
    external fun selectWord(handle: Long, row: Int, col: Int): Boolean
    external fun extendSelection(handle: Long, row: Int, col: Int): Boolean
    external fun clearSelection(handle: Long)
    external fun selectionText(handle: Long): String?
    external fun animationTick(handle: Long, nowMs: Long): Long
    external fun scrollbar(handle: Long): LongArray?
    external fun encodeMouse(
        handle: Long,
        action: Int,
        button: Int,
        mods: Int,
        x: Float,
        y: Float,
        screenWidth: Int,
        screenHeight: Int,
        cellWidth: Int,
        cellHeight: Int,
    ): ByteArray?
    external fun render(handle: Long, out: java.nio.ByteBuffer): Int
    external fun imageInfo(handle: Long, imageId: Int, out: IntArray): Int
    external fun imagePixels(handle: Long, imageId: Int, out: java.nio.ByteBuffer): Int
}
