package com.dlawregiets.baassh.core.terminal

data class TerminalCell(
    val text: String,
    val width: Int,
    val foreground: Int,
    val background: Int,
    val style: Int,
) {
    val bold: Boolean get() = style and STYLE_BOLD != 0
    val italic: Boolean get() = style and STYLE_ITALIC != 0
    val dim: Boolean get() = style and STYLE_DIM != 0
    val underline: Boolean get() = style and STYLE_UNDERLINE != 0
    val strikethrough: Boolean get() = style and STYLE_STRIKE != 0
    val inverse: Boolean get() = style and STYLE_INVERSE != 0
    val invisible: Boolean get() = style and STYLE_INVISIBLE != 0
    val overline: Boolean get() = style and STYLE_OVERLINE != 0
    val selected: Boolean get() = style and STYLE_SELECTED != 0
    val isKittyPlaceholder: Boolean get() = text.startsWith(KITTY_PLACEHOLDER)

    companion object {
        const val KITTY_PLACEHOLDER = "\uDBFB\uDEEE"
        const val STYLE_BOLD = 1
        const val STYLE_ITALIC = 2
        const val STYLE_DIM = 4
        const val STYLE_UNDERLINE = 8
        const val STYLE_STRIKE = 16
        const val STYLE_INVERSE = 32
        const val STYLE_INVISIBLE = 64
        const val STYLE_OVERLINE = 128
        const val STYLE_SELECTED = 256
    }
}

data class TerminalImagePlacement(
    val imageId: Int,
    val generation: Long,
    val layer: Int,
    val z: Int,
    val col: Int,
    val row: Int,
    val offsetX: Int,
    val offsetY: Int,
    val width: Int,
    val height: Int,
    val sourceX: Int,
    val sourceY: Int,
    val sourceWidth: Int,
    val sourceHeight: Int,
)

data class TerminalFrame(
    val cols: Int,
    val rows: Int,
    val cursorRow: Int,
    val cursorCol: Int,
    val cursorVisible: Boolean,
    val cursorBlinking: Boolean,
    val cursorShape: Int,
    val cells: List<TerminalCell>,
    val images: List<TerminalImagePlacement>,
) {
    fun cell(row: Int, col: Int): TerminalCell? =
        cells.getOrNull(row * cols + col)

    /**
     * Returns the HTTPS/HTTP URL under the given cell, if any. The URL is
     * reconstructed from the visible rows so plain-text links work without
     * OSC 8 hyperlink metadata. Soft-wrapped rows are joined using the
     * wrap flags supplied by the terminal.
     */
    fun linkAt(
        row: Int,
        col: Int,
        isContinuation: (Int) -> Boolean = { false },
        isWrapped: (Int) -> Boolean = { false },
    ): String? {
        if (row !in 0 until rows || col !in 0 until cols) return null
        var firstRow = row
        while (firstRow > 0 && isContinuation(firstRow)) firstRow--
        var lastRow = row
        while (lastRow < rows - 1 && isWrapped(lastRow)) lastRow++

        val text = StringBuilder()
        var tapIndex = -1
        for (r in firstRow..lastRow) {
            for (c in 0 until cols) {
                if (r == row && c == col) tapIndex = text.length
                text.append(cell(r, c)?.text.orEmpty())
            }
        }
        if (tapIndex < 0) return null
        val lineText = text.toString()
        for (match in LINK_REGEX.findAll(lineText)) {
            var end = match.range.last
            while (end > match.range.first && lineText[end] in TRAILING_PUNCTUATION) end--
            if (end <= match.range.first) continue
            if (tapIndex in match.range.first..end) {
                return lineText.substring(match.range.first, end + 1)
            }
        }
        return null
    }

    private companion object {
        val LINK_REGEX = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE)
        const val TRAILING_PUNCTUATION = ".,;:!?\"')]}"
    }
}
