package com.dlawregiets.baassh.feature.terminal

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutAction
import com.dlawregiets.baassh.core.designsystem.BaasshKeycap
import kotlinx.coroutines.delay

@Composable
internal fun ShortcutKey(
    shortcut: Shortcut,
    ctrl: Boolean,
    alt: Boolean,
    glide: Boolean,
    keyHeight: Dp = 30.dp,
    fontSize: TextUnit = 11.sp,
    onCtrl: () -> Unit,
    onAlt: () -> Unit,
    onPaste: () -> Unit,
    onGlide: () -> Unit,
    onText: (ByteArray) -> Unit,
) {
    when (shortcut.action) {
        ShortcutAction.CTRL -> {
            BaasshKeycap(
                text = shortcut.label,
                active = ctrl,
                modifier = Modifier.clickable(onClick = onCtrl),
                height = keyHeight,
                fontSize = fontSize,
            )
        }

        ShortcutAction.ALT -> {
            BaasshKeycap(
                text = shortcut.label,
                active = alt,
                modifier = Modifier.clickable(onClick = onAlt),
                height = keyHeight,
                fontSize = fontSize,
            )
        }

        ShortcutAction.PASTE -> {
            BaasshKeycap(
                text = shortcut.label,
                modifier = Modifier.clickable(onClick = onPaste),
                height = keyHeight,
                fontSize = fontSize,
            )
        }

        ShortcutAction.GLIDE -> {
            BaasshKeycap(
                text = shortcut.label,
                active = glide,
                modifier = Modifier.clickable(onClick = onGlide),
                height = keyHeight,
                fontSize = fontSize,
            )
        }

        ShortcutAction.TEXT -> {
            // The held-key gesture and the repeat loop outlive recomposition (a reconnect
            // swaps the terminal view underneath them), so they must call the current
            // callback instead of the one captured when they started.
            val currentOnText by rememberUpdatedState(onText)
            val send = { currentOnText(shortcut.payload.toByteArray(Charsets.UTF_8)) }
            var pressed by remember(shortcut.id) { mutableStateOf(false) }
            LaunchedEffect(pressed, shortcut.repeatable, shortcut.payload) {
                if (!pressed || !shortcut.repeatable) return@LaunchedEffect
                delay(REPEAT_DELAY_MS)
                while (true) {
                    send()
                    delay(REPEAT_INTERVAL_MS)
                }
            }
            val modifier =
                if (shortcut.repeatable) {
                    Modifier
                        .pointerInput(shortcut.id) {
                            awaitEachGesture {
                                awaitFirstDown(requireUnconsumed = false).consume()
                                pressed = true
                                try {
                                    send()
                                    waitForUpOrCancellation()
                                } finally {
                                    pressed = false
                                }
                            }
                        }.semantics {
                            onClick(label = "Send") {
                                send()
                                true
                            }
                        }
                } else {
                    Modifier.clickable(onClick = send)
                }
            BaasshKeycap(
                text = shortcut.label,
                modifier = modifier,
                height = keyHeight,
                fontSize = fontSize,
            )
        }
    }
}

private const val REPEAT_DELAY_MS = 350L
private const val REPEAT_INTERVAL_MS = 80L
