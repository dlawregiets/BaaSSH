package com.dlawregiets.baassh.feature.terminal

/**
 * Parses keystroke specs such as "ctrl-a", "ctrl-a d", "alt-x", or "esc"
 * into the exact bytes a shortcut key sends.
 *
 * Tokens are separated by whitespace. Each token is one of:
 * - `ctrl-<key>` (also `c-<key>` or `ctrl+<key>`): a-z plus space and
 *   `[\]^_?`, sent as the corresponding control byte.
 * - `alt-<key>` (also `m-<key>`): ESC followed by the key.
 * - a named key: esc, tab, enter, space, backspace, up, down, left, right,
 *   home, end, pgup, pgdn.
 * - a single character, sent as-is.
 *
 * Returns null when the spec is blank or any token is unknown.
 */
internal object ShortcutKeys {
    fun parse(spec: String): ByteArray? {
        val tokens = spec.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (tokens.isEmpty()) return null
        val out = mutableListOf<Byte>()
        for (token in tokens) {
            out.addAll(parseToken(token)?.toList() ?: return null)
        }
        return out.toByteArray()
    }

    fun toPayload(bytes: ByteArray): String = String(bytes, Charsets.ISO_8859_1)

    /** Human-readable form of a stored payload, e.g. control bytes as Ctrl-A. */
    fun describePayload(payload: String): String {
        val described = StringBuilder()
        for (char in payload) {
            when {
                char.code in 1..26 -> described.append("Ctrl-").append('A' + (char.code - 1)).append(' ')
                char == '\u001b' -> described.append("ESC ")
                char == '\n' -> described.append('\u23ce')
                else -> described.append(char)
            }
        }
        return described.toString().take(32)
    }

    private fun parseToken(token: String): ByteArray? {
        val lower = token.lowercase()
        for (prefix in listOf("ctrl-", "ctrl+", "c-", "c+")) {
            if (lower.startsWith(prefix)) {
                return byteArrayOf(controlByte(token.substring(prefix.length)) ?: return null)
            }
        }
        for (prefix in listOf("alt-", "alt+", "m-", "m+")) {
            if (lower.startsWith(prefix)) {
                val key = token.substring(prefix.length)
                if (key.length != 1) return null
                return byteArrayOf(0x1b, key[0].code.toByte())
            }
        }
        named(lower)?.let { return it }
        if (token.length == 1) return token.toByteArray(Charsets.UTF_8)
        return null
    }

    private fun controlByte(key: String): Byte? {
        if (key.equals("space", ignoreCase = true)) return 0
        if (key.length != 1) return null
        return when (val char = key[0].lowercaseChar()) {
            in 'a'..'z' -> (char - 'a' + 1).toByte()
            '[' -> 0x1b
            '\\' -> 0x1c
            ']' -> 0x1d
            '^' -> 0x1e
            '_' -> 0x1f
            '?' -> 0x7f
            else -> null
        }
    }

    private fun named(token: String): ByteArray? {
        val sequence = when (token) {
            "esc", "escape" -> return byteArrayOf(0x1b)
            "tab" -> return byteArrayOf(0x09)
            "enter", "return" -> return byteArrayOf(0x0d)
            "space" -> return byteArrayOf(0x20)
            "backspace" -> return byteArrayOf(0x7f)
            "up" -> "[A"
            "down" -> "[B"
            "left" -> "[D"
            "right" -> "[C"
            "home" -> "[H"
            "end" -> "[F"
            "pgup", "pageup" -> "[5~"
            "pgdn", "pagedown" -> "[6~"
            else -> return null
        }
        return byteArrayOf(0x1b) + sequence.toByteArray(Charsets.UTF_8)
    }
}
