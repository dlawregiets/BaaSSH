package com.dlawregiets.baassh.core.terminal

/** Maps a printable character to its legacy Ctrl chord byte. */
internal fun controlByteFor(ch: Char): Byte? = when (ch) {
    in 'a'..'z' -> (ch.code - 'a'.code + 1).toByte()
    in 'A'..'Z' -> (ch.code - 'A'.code + 1).toByte()
    ' ' -> 0
    '[' -> 27
    '\\' -> 28
    ']' -> 29
    '^' -> 30
    '_' -> 31
    '?' -> 127
    else -> null
}

/** IME commits newlines for Enter; terminals and TUIs expect a carriage return. */
internal fun normalizeCommittedText(text: String): String =
    text.replace("\r\n", "\r").replace('\n', '\r')
