package com.dlawregiets.baassh.feature.terminal

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutAction
import com.dlawregiets.baassh.core.designsystem.BaasshKeycap

@Composable
internal fun ShortcutKey(
    shortcut: Shortcut,
    ctrl: Boolean,
    alt: Boolean,
    keyHeight: Dp = 30.dp,
    fontSize: TextUnit = 11.sp,
    onCtrl: () -> Unit,
    onAlt: () -> Unit,
    onPaste: () -> Unit,
    onText: (ByteArray) -> Unit,
) {
    when (shortcut.action) {
        ShortcutAction.CTRL -> BaasshKeycap(
            text = shortcut.label,
            active = ctrl,
            modifier = Modifier.clickable(onClick = onCtrl),
            height = keyHeight,
            fontSize = fontSize,
        )
        ShortcutAction.ALT -> BaasshKeycap(
            text = shortcut.label,
            active = alt,
            modifier = Modifier.clickable(onClick = onAlt),
            height = keyHeight,
            fontSize = fontSize,
        )
        ShortcutAction.PASTE -> BaasshKeycap(
            text = shortcut.label,
            modifier = Modifier.clickable(onClick = onPaste),
            height = keyHeight,
            fontSize = fontSize,
        )
        ShortcutAction.TEXT -> BaasshKeycap(
            text = shortcut.label,
            modifier = Modifier.clickable { onText(shortcut.payload.toByteArray(Charsets.UTF_8)) },
            height = keyHeight,
            fontSize = fontSize,
        )
    }
}
