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
}
