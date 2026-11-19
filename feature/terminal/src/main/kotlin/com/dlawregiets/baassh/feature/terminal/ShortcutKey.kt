package com.dlawregiets.baassh.feature.terminal

import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutAction
import com.dlawregiets.baassh.core.designsystem.BaasshKeycap

@Composable
internal fun ShortcutKey(
    shortcut: Shortcut,
    ctrl: Boolean,
    alt: Boolean,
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
        )
        ShortcutAction.ALT -> BaasshKeycap(
            text = shortcut.label,
            active = alt,
            modifier = Modifier.clickable(onClick = onAlt),
        )
        ShortcutAction.PASTE -> BaasshKeycap(
            text = shortcut.label,
            modifier = Modifier.clickable(onClick = onPaste),
        )
        ShortcutAction.TEXT -> BaasshKeycap(
            text = shortcut.label,
            modifier = Modifier.clickable { onText(shortcut.payload.toByteArray(Charsets.UTF_8)) },
        )
    }
}
