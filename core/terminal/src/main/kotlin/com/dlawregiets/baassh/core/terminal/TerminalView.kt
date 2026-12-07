package com.dlawregiets.baassh.core.terminal

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.InputType
import android.text.Selection
import android.util.AttributeSet
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import kotlin.math.abs
import kotlin.math.max

/**
 * Minimal P1 terminal surface. Draws the native libghostty-vt render state with
 * Android Canvas and caches Kitty image bitmaps by image ID + generation.
 */
class TerminalView
    @JvmOverloads
    constructor(
        context: Context,
        attrs: AttributeSet? = null,
    ) : View(context, attrs) {
        private val density = resources.displayMetrics.scaledDensity
        private val terminalPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                typeface = Typeface.MONOSPACE
                textSize = 13f * density
                color = Color.rgb(0xD9, 0xE5, 0xF5)
            }
        private var baseTypeface = Typeface.MONOSPACE
        private var boldTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        private var italicTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)
        private var boldItalicTypeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD_ITALIC)
        private var appearance = TerminalAppearance()
        private val colorMap = HashMap<Int, Int>()

        private var cellWidth = 0f
        private var cellHeight = 0f
        private var baselineOffset = 0f
        private var engine: TerminalEngine? = null
        private var frame: TerminalFrame? = null
        private val imageCache = LinkedHashMap<Long, Bitmap>(8, 0.75f, true)
        private var demoFed = false
        private var mouseDown = false
        private var scrollAccum = 0f
        private var lastTouchY = 0f
        private var downX = 0f
        private var downY = 0f
        private var mouseCapturedAtDown = false
        private var selectionMode = false
        private var tapCandidate = false

        // True from the moment a selection is started until it is cleared. While it is
        // live the engine resize is deferred so an IME/layout change cannot reflow the
        // grid out from under the selection anchor mid-gesture.
        private var hasSelection = false
        private var pendingCols = 0
        private var pendingRows = 0
        private val longPressRunnable =
            Runnable {
                // Even when the remote app owns the mouse, long-press must reach text
                // selection; release the synthetic press first so it is not left stuck.
                if (mouseCapturedAtDown) {
                    sendMouseAt(MOUSE_RELEASE, MOUSE_LEFT, downX, downY, 0)
                    mouseDown = false
                }
                mouseCapturedAtDown = false
                tapCandidate = false
                startSelection()
            }
        private val animationRunnable =
            Runnable {
                postInvalidateOnAnimation()
            }
        private val pendingInput = ByteArrayOutputStream()
        private var restoreImeOnAttach = false
        private var imeDismissed = false

        init {
            setBackgroundColor(BG)
            isFocusable = true
            isFocusableInTouchMode = true
            setLayerType(LAYER_TYPE_HARDWARE, null)
        }

        var inputSink: ((ByteArray) -> Unit)? = null
        var resizeSink: ((Int, Int, Int, Int) -> Unit)? = null
        var showDemoOnAttach: Boolean = true
        var ctrlLatched: Boolean = false
        var altLatched: Boolean = false
        var onSelectionChanged: ((String?) -> Unit)? = null

        /** Called when the user sends key or IME text input to the terminal. */
        var onUserInput: (() -> Unit)? = null
        var onModifierConsumed: (() -> Unit)? = null

        val hasNativeEngine: Boolean get() = engine?.isValid == true

        override fun onSizeChanged(
            w: Int,
            h: Int,
            oldw: Int,
            oldh: Int,
        ) {
            super.onSizeChanged(w, h, oldw, oldh)
            if (w <= 0 || h <= 0) return
            measureCells()
            val cols = max(1, (w / cellWidth).toInt())
            val rows = max(1, (h / cellHeight).toInt())
            val current = engine
            if (current == null) {
                engine =
                    TerminalEngine(
                        initialCols = cols,
                        initialRows = rows,
                        cellWidth = cellWidth.toInt().coerceAtLeast(1),
                        cellHeight = cellHeight.toInt().coerceAtLeast(1),
                    )
            } else if (hasSelection) {
                // Keep the grid frozen while a selection is live; a resize here would
                // reflow rows and move the selection under the finger. Re-apply after
                // clearSelection().
                pendingCols = cols
                pendingRows = rows
            } else {
                current.resize(cols, rows, cellWidth.toInt(), cellHeight.toInt())
            }
            if (!demoFed && showDemoOnAttach) {
                demoFed = true
                feed(TerminalDemo.text)
                engine?.feed(TerminalDemo.imageSequence().toByteArray(StandardCharsets.UTF_8))
                postInvalidateOnAnimation()
            }
            if (pendingInput.size() > 0) {
                val buffered = pendingInput.toByteArray()
                pendingInput.reset()
                feed(buffered)
            }
            if (current == null || !hasSelection) {
                resizeSink?.invoke(cols, rows, w, h)
            }
            invalidate()
        }

        private fun measureCells() {
            val metrics = terminalPaint.fontMetrics
            cellHeight = (metrics.descent - metrics.ascent + metrics.leading).coerceAtLeast(1f)
            baselineOffset = -metrics.ascent
            cellWidth = terminalPaint.measureText("M").coerceAtLeast(1f)
        }

        fun feed(bytes: ByteArray) {
            val current = engine
            if (current == null) {
                if (pendingInput.size() + bytes.size < 512 * 1024) pendingInput.write(bytes)
                return
            }
            current.feed(bytes)
            scheduleAnimation(current)
            val responses = current.drainWrites()
            if (responses != null && responses.isNotEmpty()) {
                inputSink?.invoke(responses)
            }
            postInvalidateOnAnimation()
        }

        fun feed(text: String) {
            feed(text.toByteArray(StandardCharsets.UTF_8))
        }

        private fun emitInput(bytes: ByteArray) {
            val sink = inputSink
            if (sink != null) sink(bytes) else feed(bytes)
        }

        private fun emitInput(text: String) = emitInput(text.toByteArray(StandardCharsets.UTF_8))

        /**
         * Sends one shortcut-bar keystroke. Like any keystroke it consumes a latched
         * CTRL/ALT, so the modifier cannot leak into the next typed character.
         */
        fun sendShortcut(bytes: ByteArray) {
            scrollToBottom()
            if (inputSink == null) {
                feed(bytes)
                return
            }
            emitInput(bytes)
            if (ctrlLatched || altLatched) {
                ctrlLatched = false
                altLatched = false
                onModifierConsumed?.invoke()
            }
        }

        private fun emitText(text: String) {
            if (text.isEmpty()) return
            var prefix = ByteArray(0)
            var payload = text
            if (ctrlLatched || altLatched) {
                val ctrl = if (ctrlLatched) controlByteFor(payload.first()) else null
                if (ctrl != null) {
                    prefix = byteArrayOf(ctrl)
                    payload = payload.drop(1)
                }
                if (altLatched) prefix = byteArrayOf(0x1b) + prefix
                ctrlLatched = false
                altLatched = false
                onModifierConsumed?.invoke()
            }
            val normalized = normalizeCommittedText(payload)
            scrollToBottom()
            onUserInput?.invoke()
            emitInput(prefix + normalized.toByteArray(StandardCharsets.UTF_8))
        }

        fun scrollToBottom() {
            if (engine?.scrollToBottom() == true) postInvalidateOnAnimation()
        }

        fun clear() {
            feed("\u001b[2J\u001b[H")
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawColor(mapColor(BG))
            val currentEngine = engine ?: return
            val currentFrame = currentEngine.renderFrame() ?: return
            frame = currentFrame

            val cols = currentFrame.cols
            val rows = currentFrame.rows
            val expectedCols = max(1, (width / cellWidth).toInt())
            val expectedRows = max(1, (height / cellHeight).toInt())
            if (cols != expectedCols || rows != expectedRows) {
                currentEngine.resize(
                    expectedCols,
                    expectedRows,
                    cellWidth.toInt().coerceAtLeast(1),
                    cellHeight.toInt().coerceAtLeast(1),
                )
            }

            for (row in 0 until currentFrame.rows) {
                val y = row * cellHeight
                for (col in 0 until currentFrame.cols) {
                    val cell = currentFrame.cell(row, col) ?: continue
                    if (cell.background == DEFAULT_BG) continue
                    val x = col * cellWidth
                    terminalPaint.color = mapColor(cell.background)
                    terminalPaint.style = Paint.Style.FILL
                    canvas.drawRect(x, y, x + cellWidth * max(1, cell.width), y + cellHeight, terminalPaint)
                }
            }

            drawImages(canvas, currentFrame, behindText = true)
            for (row in 0 until currentFrame.rows) {
                val y = row * cellHeight
                for (col in 0 until currentFrame.cols) {
                    val cell = currentFrame.cell(row, col) ?: continue
                    if (cell.text.isEmpty() || cell.width == 0 || cell.invisible || cell.isKittyPlaceholder) continue
                    val x = col * cellWidth
                    terminalPaint.style = Paint.Style.FILL
                    terminalPaint.color = mapColor(cell.foreground)
                    terminalPaint.typeface =
                        when {
                            cell.bold && cell.italic -> boldItalicTypeface
                            cell.bold -> boldTypeface
                            cell.italic -> italicTypeface
                            else -> baseTypeface
                        }
                    terminalPaint.isUnderlineText = cell.underline
                    terminalPaint.isStrikeThruText = cell.strikethrough
                    canvas.drawText(cell.text, x, y + baselineOffset, terminalPaint)
                    if (cell.selected) {
                        terminalPaint.style = Paint.Style.FILL
                        terminalPaint.color = 0x5525E6FF
                        canvas.drawRect(x, y, x + cellWidth * max(1, cell.width), y + cellHeight, terminalPaint)
                    }
                }
            }

            drawImages(canvas, currentFrame, behindText = false)
            if (currentFrame.cursorVisible) {
                drawCursor(canvas, currentFrame)
            }
            terminalPaint.isUnderlineText = false
            terminalPaint.isStrikeThruText = false
            terminalPaint.typeface = baseTypeface
        }

        private fun drawCursor(
            canvas: Canvas,
            frame: TerminalFrame,
        ) {
            val x = frame.cursorCol * cellWidth
            val y = frame.cursorRow * cellHeight
            terminalPaint.color = mapColor(CURSOR)
            terminalPaint.style = Paint.Style.FILL
            when (frame.cursorShape) {
                1 -> canvas.drawRect(x, y, x + 2f * density, y + cellHeight, terminalPaint)
                2 -> canvas.drawRect(x, y + cellHeight - 2f * density, x + cellWidth, y + cellHeight, terminalPaint)
                else -> canvas.drawRect(x, y, x + cellWidth, y + cellHeight, terminalPaint)
            }
            val cursorCell = frame.cell(frame.cursorRow, frame.cursorCol)
            if (cursorCell != null && cursorCell.text.isNotEmpty() && !cursorCell.isKittyPlaceholder) {
                terminalPaint.color = mapColor(BG)
                canvas.drawText(cursorCell.text, x, y + baselineOffset, terminalPaint)
            }
        }

        private fun drawImages(
            canvas: Canvas,
            frame: TerminalFrame,
            behindText: Boolean,
        ) {
            if (frame.images.isEmpty()) return
            val sorted =
                frame.images
                    .filter { if (behindText) it.z < 0 else it.z >= 0 }
                    .sortedWith(compareBy<TerminalImagePlacement> { it.layer }.thenBy { it.z })
            // The engine lays images out with integer cell sizes while the view uses the exact
            // fractional font metrics. Scale pixel extents into view space so per-row placements
            // (Unicode placeholders, as forced by tmux) tile without gaps.
            val scaleX = cellWidth / cellWidth.toInt().coerceAtLeast(1)
            val scaleY = cellHeight / cellHeight.toInt().coerceAtLeast(1)
            for (image in sorted) {
                val bitmap = imageBitmap(image) ?: continue
                val left = image.col * cellWidth + image.offsetX * scaleX
                val top = image.row * cellHeight + image.offsetY * scaleY
                // Round each edge so neighbouring strips share an exact pixel boundary instead of
                // both anti-aliasing a fractional one into a faint line.
                val dst =
                    RectF(
                        kotlin.math.round(left),
                        kotlin.math.round(top),
                        kotlin.math.round(left + image.width * scaleX),
                        kotlin.math.round(top + image.height * scaleY),
                    )
                val src =
                    android.graphics.Rect(
                        image.sourceX,
                        image.sourceY,
                        image.sourceX + image.sourceWidth.coerceAtLeast(1),
                        image.sourceY + image.sourceHeight.coerceAtLeast(1),
                    )
                canvas.drawBitmap(bitmap, src, dst, terminalPaint)
            }
        }

        private fun imageBitmap(image: TerminalImagePlacement): Bitmap? {
            val key = (image.imageId.toLong() shl 32) xor (image.generation and 0xffffffffL)
            imageCache[key]?.let { return it }
            val engine = engine ?: return null
            val info = engine.imageInfo(image.imageId) ?: return null
            val rgba = engine.imagePixels(image.imageId) ?: return null
            if (rgba.size < info.first * info.second * 4) return null
            val pixels = IntArray(info.first * info.second)
            var i = 0
            var p = 0
            while (i < pixels.size) {
                val r = rgba[p].toInt() and 0xff
                val g = rgba[p + 1].toInt() and 0xff
                val b = rgba[p + 2].toInt() and 0xff
                val a = rgba[p + 3].toInt() and 0xff
                pixels[i] = (a shl 24) or (r shl 16) or (g shl 8) or b
                i++
                p += 4
            }
            val bitmap = Bitmap.createBitmap(info.first, info.second, Bitmap.Config.ARGB_8888)
            bitmap.setPixels(pixels, 0, info.first, 0, 0, info.first, info.second)
            if (imageCache.size >= IMAGE_CACHE_MAX) {
                val eldest = imageCache.entries.iterator()
                if (eldest.hasNext()) {
                    eldest.next().value.recycle()
                    eldest.remove()
                }
            }
            imageCache[key] = bitmap
            return bitmap
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    requestFocus()
                    tapCandidate = true
                    lastTouchY = event.y
                    downX = event.x
                    downY = event.y
                    scrollAccum = 0f
                    mouseDown = true
                    val captured = sendMouse(MOUSE_PRESS, MOUSE_LEFT, event)
                    mouseCapturedAtDown = captured
                    // Always allow long-press selection, even when the remote app
                    // requested mouse reporting (tmux, vim, less).
                    postDelayed(longPressRunnable, 500)
                }

                MotionEvent.ACTION_MOVE -> {
                    if (selectionMode) {
                        extendSelection(event)
                        return true
                    }
                    if (abs(event.x - downX) > 12f || abs(event.y - downY) > 12f) {
                        removeCallbacks(longPressRunnable)
                        tapCandidate = false
                    }
                    val sent = mouseDown && sendMouse(MOUSE_MOTION, MOUSE_LEFT, event)
                    if (!sent) scrollFromDrag(event)
                }

                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    removeCallbacks(longPressRunnable)
                    if (selectionMode) {
                        selectionMode = false
                        mouseDown = false
                        onSelectionChanged?.invoke(engine?.selectionText())
                        return true
                    }
                    if (mouseDown) sendMouse(MOUSE_RELEASE, MOUSE_LEFT, event)
                    mouseDown = false
                    if (event.actionMasked == MotionEvent.ACTION_UP && tapCandidate) {
                        val link = linkAt(event.x, event.y)
                        if (link != null) openLink(link) else showSoftInput()
                    }
                    tapCandidate = false
                }
            }
            return true
        }

        override fun onGenericMotionEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_SCROLL) {
                val vertical = event.getAxisValue(MotionEvent.AXIS_VSCROLL)
                if (vertical != 0f) {
                    val button = if (vertical > 0) MOUSE_WHEEL_UP else MOUSE_WHEEL_DOWN
                    if (sendMouse(MOUSE_PRESS, button, event)) {
                        sendMouse(MOUSE_RELEASE, button, event)
                        return true
                    }
                    engine?.scrollViewport(if (vertical > 0) -3 else 3)
                    return true
                }
            }
            return super.onGenericMotionEvent(event)
        }

        override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
            super.onWindowFocusChanged(hasWindowFocus)
            val current = engine ?: return
            if (!current.modeEnabled(MODE_FOCUS_EVENTS)) return
            val bytes = current.encodeFocus(hasWindowFocus) ?: return
            emitInput(bytes)
        }

        private fun scheduleAnimation(current: TerminalEngine) {
            val now = android.os.SystemClock.uptimeMillis()
            val next = current.animationTick(now) ?: return
            removeCallbacks(animationRunnable)
            val delayMs = (next - now).coerceAtLeast(0L)
            postDelayed(animationRunnable, delayMs)
        }

        private fun startSelection() {
            val current = engine ?: return
            val row = (downY / cellHeight.coerceAtLeast(1f)).toInt().coerceAtLeast(0)
            val col = (downX / cellWidth.coerceAtLeast(1f)).toInt().coerceAtLeast(0)
            if (current.selectWord(row, col)) {
                // Leave the IME state untouched: if the keyboard was open it stays open,
                // if closed it stays closed. Toggling it here would resize the terminal
                // and reflow the grid out from under the selection anchor.
                hasSelection = true
                selectionMode = true
                postInvalidateOnAnimation()
                onSelectionChanged?.invoke(current.selectionText())
            }
        }

        private fun extendSelection(event: MotionEvent) {
            val current = engine ?: return
            val row = (event.y / cellHeight.coerceAtLeast(1f)).toInt().coerceAtLeast(0)
            val col = (event.x / cellWidth.coerceAtLeast(1f)).toInt().coerceAtLeast(0)
            if (current.extendSelection(row, col)) postInvalidateOnAnimation()
        }

        fun clearSelection() {
            engine?.clearSelection()
            hasSelection = false
            selectionMode = false
            applyPendingResize()
            postInvalidateOnAnimation()
            onSelectionChanged?.invoke(null)
        }

        private fun applyPendingResize() {
            val current = engine ?: return
            if (pendingCols > 0 && pendingRows > 0) {
                val cols = pendingCols
                val rows = pendingRows
                pendingCols = 0
                pendingRows = 0
                if (current.resize(cols, rows, cellWidth.toInt().coerceAtLeast(1), cellHeight.toInt().coerceAtLeast(1))) {
                    resizeSink?.invoke(cols, rows, width, height)
                }
            }
        }

        private fun scrollFromDrag(event: MotionEvent) {
            val current = engine ?: return
            val dy = event.y - lastTouchY
            lastTouchY = event.y
            scrollAccum += dy
            val threshold = cellHeight.coerceAtLeast(1f)
            while (scrollAccum >= threshold) {
                current.scrollViewport(-1)
                scrollAccum -= threshold
            }
            while (scrollAccum <= -threshold) {
                current.scrollViewport(1)
                scrollAccum += threshold
            }
            postInvalidateOnAnimation()
        }

        private fun sendMouse(
            action: Int,
            button: Int,
            event: MotionEvent,
        ): Boolean = sendMouseAt(action, button, event.x, event.y, event.metaState)

        private fun sendMouseAt(
            action: Int,
            button: Int,
            x: Float,
            y: Float,
            metaState: Int,
        ): Boolean {
            val current = engine ?: return false
            val bytes =
                current.encodeMouse(
                    action = action,
                    button = button,
                    mods = ghosttyMods(metaState),
                    x = x,
                    y = y,
                    screenWidth = width,
                    screenHeight = height,
                    cellWidth = cellWidth.toInt().coerceAtLeast(1),
                    cellHeight = cellHeight.toInt().coerceAtLeast(1),
                ) ?: return false
            emitInput(bytes)
            return true
        }

        override fun onKeyDown(
            keyCode: Int,
            event: KeyEvent,
        ): Boolean {
            val latched = ctrlLatched || altLatched
            val bytes = encodeKey(event, ACTION_PRESS)
            if (bytes != null) {
                scrollToBottom()
                onUserInput?.invoke()
                emitInput(bytes)
                if (latched) {
                    ctrlLatched = false
                    altLatched = false
                    onModifierConsumed?.invoke()
                }
                return true
            }
            return super.onKeyDown(keyCode, event)
        }

        override fun onKeyUp(
            keyCode: Int,
            event: KeyEvent,
        ): Boolean {
            val bytes = encodeKey(event, ACTION_RELEASE)
            if (bytes != null) {
                emitInput(bytes)
                return true
            }
            return super.onKeyUp(keyCode, event)
        }

        private fun encodeKey(
            event: KeyEvent,
            action: Int,
        ): ByteArray? {
            val terminal = engine ?: return null
            val unicode = event.unicodeChar
            val text = if (unicode >= 32) String(Character.toChars(unicode)) else null
            var mods = ghosttyMods(event.metaState)
            if (ctrlLatched) mods = mods or 2
            if (altLatched) mods = mods or 4
            val bytes = terminal.encodeKey(event.keyCode, mods, action, text)
            return if (bytes == null || bytes.isEmpty()) null else bytes
        }

        private fun ghosttyMods(metaState: Int): Int {
            var mods = 0
            if (metaState and KeyEvent.META_SHIFT_ON != 0) mods = mods or 1
            if (metaState and KeyEvent.META_CTRL_ON != 0) mods = mods or 2
            if (metaState and KeyEvent.META_ALT_ON != 0) mods = mods or 4
            if (metaState and KeyEvent.META_META_ON != 0) mods = mods or 8
            if (metaState and KeyEvent.META_CAPS_LOCK_ON != 0) mods = mods or 16
            if (metaState and KeyEvent.META_NUM_LOCK_ON != 0) mods = mods or 32
            if (metaState and KeyEvent.META_SHIFT_LEFT_ON != 0) mods = mods or 64
            if (metaState and KeyEvent.META_CTRL_LEFT_ON != 0) mods = mods or 128
            if (metaState and KeyEvent.META_ALT_LEFT_ON != 0) mods = mods or 256
            if (metaState and KeyEvent.META_META_LEFT_ON != 0) mods = mods or 512
            return mods
        }

        private fun showSoftInput() {
            imeDismissed = false
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.showSoftInput(this, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
        }

        /** Hides the IME and prevents it from being restored when this view reattaches. */
        fun dismissKeyboard() {
            imeDismissed = true
            restoreImeOnAttach = false
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            imm?.hideSoftInputFromWindow(windowToken, 0)
        }

        /** Returns the HTTP(S) URL under a touch point in the current viewport. */
        internal fun linkAt(
            x: Float,
            y: Float,
        ): String? {
            val currentEngine = engine ?: return null
            val currentFrame = frame ?: return null
            val row = (y / cellHeight.coerceAtLeast(1f)).toInt()
            val col = (x / cellWidth.coerceAtLeast(1f)).toInt()
            val hyperlink = currentEngine.hyperlinkAt(row, col)
            if (hyperlink != null && isHttpUrl(hyperlink)) return hyperlink
            return currentFrame.linkAt(row, col, currentEngine::rowIsContinuation, currentEngine::rowWrapped)
        }

        private fun isHttpUrl(url: String): Boolean {
            val scheme =
                runCatching {
                    android.net.Uri
                        .parse(url)
                        .scheme
                        ?.lowercase()
                }.getOrNull()
            return scheme == "http" || scheme == "https"
        }

        private fun openLink(url: String) {
            val uri = runCatching { android.net.Uri.parse(url) }.getOrNull() ?: return
            if (!isHttpUrl(url)) return
            val intent =
                android.content
                    .Intent(android.content.Intent.ACTION_VIEW, uri)
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }

        override fun onCheckIsTextEditor(): Boolean = true

        /**
         * Opt in to a plain text field so the IME offers glide typing. Off keeps the
         * password variation, which IMEs refuse to swipe in or learn from.
         */
        var glideTyping: Boolean = false
            set(value) {
                if (field == value) return
                field = value
                if (isAttachedToWindow) {
                    val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
                    imm?.restartInput(this)
                }
            }

        override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection {
            // The password variation keeps IMEs from swiping, suggesting or learning.
            val variation = if (glideTyping) 0 else InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            outAttrs.inputType = InputType.TYPE_CLASS_TEXT or
                InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                variation
            outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_FULLSCREEN or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            return object : BaseInputConnection(this, true) {
                // The inherited editable holds the composing text and its cursor. The IME
                // can end a gesture with finishComposingText and no commitText, so that
                // text is sent from here instead of being lost.
                override fun finishComposingText(): Boolean {
                    val editable = getEditable()
                    val pending = editable?.toString().orEmpty()
                    editable?.clear()
                    if (pending.isNotEmpty()) emitText(pending)
                    return true
                }

                override fun commitText(
                    text: CharSequence?,
                    newCursorPosition: Int,
                ): Boolean {
                    // The commit replaces the composition: drop it first so the same
                    // word is not sent again by a later finishComposingText.
                    getEditable()?.clear()
                    if (text != null) emitText(text.toString())
                    return true
                }

                override fun deleteSurroundingText(
                    beforeLength: Int,
                    afterLength: Int,
                ): Boolean {
                    // A backspace that only shortens the composition deletes text the
                    // shell never saw, so it must not become a DEL. Which characters
                    // are composing is decided by the cursor, not by the buffer end.
                    val editable = getEditable()
                    val cursor = editable?.let { Selection.getSelectionStart(it) } ?: -1
                    val composedDelete = beforeLength.coerceAtMost(cursor.coerceAtLeast(0))
                    if (composedDelete > 0) editable?.delete(cursor - composedDelete, cursor)
                    val shellDelete = beforeLength - composedDelete
                    if (shellDelete > 0) {
                        scrollToBottom()
                        onUserInput?.invoke()
                        repeat(shellDelete) { emitInput("\u007f") }
                    }
                    return true
                }

                override fun sendKeyEvent(event: KeyEvent): Boolean {
                    val action =
                        when (event.action) {
                            KeyEvent.ACTION_DOWN -> ACTION_PRESS
                            KeyEvent.ACTION_UP -> ACTION_RELEASE
                            else -> ACTION_REPEAT
                        }
                    val bytes = encodeKey(event, action)
                    if (bytes != null) {
                        scrollToBottom()
                        onUserInput?.invoke()
                        emitInput(bytes)
                        return true
                    }
                    return super.sendKeyEvent(event)
                }
            }
        }

        fun paste(
            text: String,
            allowUnsafe: Boolean = false,
        ): TerminalEngine.PasteResult {
            val current = engine ?: return TerminalEngine.PasteResult.FAILED
            scrollToBottom()
            val result = current.paste(text, allowUnsafe)
            val responses = current.drainWrites()
            if (responses != null && responses.isNotEmpty()) {
                inputSink?.invoke(responses)
            }
            return result
        }

        fun applyAppearance(value: TerminalAppearance) {
            appearance = value
            terminalPaint.textSize = value.fontSizeSp * density
            rebuildTypefaces(value.font)
            colorMap.clear()
            DefaultTerminalTheme.palette.forEachIndexed { index, color ->
                colorMap[color] = value.theme.palette[index]
            }
            colorMap[BG] = value.theme.background
            colorMap[CURSOR] = value.theme.cursor
            colorMap[DefaultTerminalTheme.foreground] = value.theme.foreground
            if (width > 0 && height > 0) {
                measureCells()
                val cols = max(1, (width / cellWidth).toInt())
                val rows = max(1, (height / cellHeight).toInt())
                engine?.resize(cols, rows, cellWidth.toInt().coerceAtLeast(1), cellHeight.toInt().coerceAtLeast(1))
                resizeSink?.invoke(cols, rows, width, height)
            }
            invalidate()
        }

        private fun rebuildTypefaces(font: TerminalFont) {
            val asset = font.assetName
            val base =
                if (asset == null) {
                    when (font) {
                        TerminalFont.SANS_SERIF -> Typeface.SANS_SERIF
                        TerminalFont.SERIF -> Typeface.SERIF
                        else -> Typeface.MONOSPACE
                    }
                } else {
                    runCatching { Typeface.createFromAsset(context.assets, "fonts/$asset-Regular.ttf") }
                        .getOrDefault(Typeface.MONOSPACE)
                }
            val bold =
                if (asset == null) {
                    Typeface.create(base, Typeface.BOLD)
                } else {
                    runCatching { Typeface.createFromAsset(context.assets, "fonts/$asset-Bold.ttf") }
                        .getOrDefault(Typeface.create(base, Typeface.BOLD))
                }
            val italic =
                if (asset == null) {
                    Typeface.create(base, Typeface.ITALIC)
                } else {
                    runCatching { Typeface.createFromAsset(context.assets, "fonts/$asset-Italic.ttf") }
                        .getOrDefault(Typeface.create(base, Typeface.ITALIC))
                }
            val boldItalic =
                if (asset == null) {
                    Typeface.create(base, Typeface.BOLD_ITALIC)
                } else {
                    runCatching { Typeface.createFromAsset(context.assets, "fonts/$asset-BoldItalic.ttf") }
                        .getOrDefault(Typeface.create(base, Typeface.BOLD_ITALIC))
                }
            baseTypeface = base
            terminalPaint.typeface = base
            boldTypeface = bold
            italicTypeface = italic
            boldItalicTypeface = boldItalic
        }

        private fun mapColor(color: Int): Int = colorMap[color] ?: color

        fun ptySize(): IntArray {
            val w = width
            val h = height
            if (w <= 0 || h <= 0 || cellWidth <= 0f || cellHeight <= 0f) {
                return intArrayOf(120, 34, 0, 0)
            }
            return intArrayOf(
                max(1, (w / cellWidth).toInt()),
                max(1, (h / cellHeight).toInt()),
                w,
                h,
            )
        }

        fun dispose() {
            removeCallbacks(longPressRunnable)
            removeCallbacks(animationRunnable)
            engine?.close()
            engine = null
            imageCache.values.forEach { it.recycle() }
            imageCache.clear()
        }

        override fun onAttachedToWindow() {
            super.onAttachedToWindow()
            // Compose disposes the AndroidView when the user leaves the terminal tab,
            // so the view comes back unfocused and the IME has no editor target.
            // Reclaim focus once the view is attached to make typing work again.
            post {
                if (!isAttachedToWindow || !isShown) return@post
                if (!hasFocus()) requestFocus()
                if (restoreImeOnAttach) {
                    restoreImeOnAttach = false
                    showSoftInput()
                }
            }
        }

        override fun onDetachedFromWindow() {
            // Keep the terminal engine alive while the tab is in the background.
            // Remember whether the keyboard was open so returning to the tab restores it.
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager
            restoreImeOnAttach = !imeDismissed && imm?.isActive(this) == true
            imeDismissed = false
            super.onDetachedFromWindow()
        }

        companion object {
            private const val ACTION_RELEASE = 0
            private const val ACTION_PRESS = 1
            private const val ACTION_REPEAT = 2
            private const val MODE_FOCUS_EVENTS = 1004
            private const val MOUSE_PRESS = 0
            private const val MOUSE_RELEASE = 1
            private const val MOUSE_MOTION = 2
            private const val MOUSE_LEFT = 1
            private const val MOUSE_WHEEL_UP = 4
            private const val MOUSE_WHEEL_DOWN = 5
            private val BG = Color.rgb(0x04, 0x06, 0x0A)
            private val DEFAULT_BG = 0
            private val CURSOR = Color.rgb(0x25, 0xE6, 0xFF)
            private const val IMAGE_CACHE_MAX = 8
        }
    }
