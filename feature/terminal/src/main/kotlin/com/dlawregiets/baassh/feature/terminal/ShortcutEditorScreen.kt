package com.dlawregiets.baassh.feature.terminal

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.ArrowDownward
import androidx.compose.material.icons.outlined.ArrowUpward
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutAction
import com.dlawregiets.baassh.core.data.ShortcutRepository
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshKeycap
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun ShortcutEditorScreen(
    repository: ShortcutRepository,
    onClose: () -> Unit,
) {
    val shortcuts by repository.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var adding by remember { mutableStateOf(false) }
    var draggedId by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.ArrowBack, "Back", tint = BaasshColors.TextSoft)
            }
            Column(Modifier.weight(1f)) {
                Text("Shortcut bar", style = MaterialTheme.typography.headlineMedium, color = BaasshColors.Text)
                Text("Drag the handle or use the arrows to choose what your thumb reaches first.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("Live preview", color = BaasshColors.Dim, style = MaterialTheme.typography.labelSmall)
        ShortcutPreview(shortcuts)
        Spacer(Modifier.height(8.dp))
        shortcuts.forEach { shortcut ->
            key(shortcut.id) {
                ShortcutRow(
                    shortcut = shortcut,
                    dragging = draggedId == shortcut.id,
                    onDragging = { active -> draggedId = if (active) shortcut.id else null },
                    onToggle = { enabled ->
                        scope.launch { repository.upsert(shortcut.copy(enabled = enabled)) }
                    },
                    onUp = { scope.launch { repository.move(shortcut.id, -1) } },
                    onDown = { scope.launch { repository.move(shortcut.id, 1) } },
                    onDelete = { scope.launch { repository.delete(shortcut.id) } },
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                ShortcutAction.CTRL to "Add CTRL",
                ShortcutAction.ALT to "Add ALT",
                ShortcutAction.PASTE to "Add PASTE",
            ).forEach { (action, label) ->
                if (shortcuts.none { it.action == action }) {
                    BaasshButton(
                        text = label,
                        onClick = {
                            scope.launch {
                                repository.upsert(
                                    Shortcut(
                                        id = UUID.randomUUID().toString(),
                                        label = action.name,
                                        payload = "",
                                        order = shortcuts.size,
                                        enabled = true,
                                        action = action,
                                    ),
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
                        primary = false,
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BaasshButton(
                text = "Add custom key",
                onClick = { adding = true },
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.Add,
                primary = false,
            )
            BaasshButton(
                text = "Add line break",
                onClick = {
                    scope.launch {
                        repository.upsert(
                            Shortcut(
                                id = UUID.randomUUID().toString(),
                                label = "Line break",
                                payload = "",
                                order = shortcuts.size,
                                enabled = true,
                                lineBreak = true,
                            ),
                        )
                    }
                },
                modifier = Modifier.weight(1f),
                primary = false,
            )
        }
        Spacer(Modifier.height(28.dp))
    }

    if (adding) {
        AddShortcutDialog(
            onDismiss = { adding = false },
            onAdd = { label, payload ->
                adding = false
                scope.launch {
                    repository.upsert(
                        Shortcut(
                            id = UUID.randomUUID().toString(),
                            label = label,
                            payload = payload,
                            order = shortcuts.size,
                            enabled = true,
                        ),
                    )
                }
            },
        )
    }
}

@Composable
private fun ShortcutRow(
    shortcut: Shortcut,
    dragging: Boolean,
    onDragging: (Boolean) -> Unit,
    onToggle: (Boolean) -> Unit,
    onUp: () -> Unit,
    onDown: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 6.dp)
            .background(if (dragging) BaasshColors.SurfaceHigh else BaasshColors.Surface, RoundedCornerShape(12.dp))
            .border(
                if (dragging) 2.dp else 1.dp,
                if (dragging) BaasshColors.Cyan else BaasshColors.Line,
                RoundedCornerShape(12.dp),
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        DragHandle(
            onMoveUp = onUp,
            onMoveDown = onDown,
            onDragging = onDragging,
        )
        Spacer(Modifier.size(4.dp))
        Column(Modifier.weight(1f)) {
            Text(shortcut.label, color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
            Text(
                when {
                    shortcut.lineBreak -> "Forces the following keys onto a new row"
                    shortcut.action == ShortcutAction.CTRL -> "Modifier key: one-shot CTRL"
                    shortcut.action == ShortcutAction.ALT -> "Modifier key: one-shot ALT"
                    shortcut.action == ShortcutAction.PASTE -> "Pastes the clipboard"
                    else -> ShortcutKeys.describePayload(shortcut.payload)
                },
                color = BaasshColors.Dim,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        IconButton(onClick = onUp) { Icon(Icons.Outlined.ArrowUpward, "Move up", tint = BaasshColors.Muted, modifier = Modifier.size(16.dp)) }
        IconButton(onClick = onDown) { Icon(Icons.Outlined.ArrowDownward, "Move down", tint = BaasshColors.Muted, modifier = Modifier.size(16.dp)) }
        Switch(
            checked = shortcut.enabled,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(checkedThumbColor = BaasshColors.Cyan, uncheckedThumbColor = BaasshColors.Muted),
            modifier = Modifier.size(36.dp),
        )
        IconButton(onClick = onDelete) { Icon(Icons.Outlined.Delete, "Delete shortcut", tint = BaasshColors.Red, modifier = Modifier.size(16.dp)) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutPreview(shortcuts: List<Shortcut>) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
            .background(BaasshColors.Surface, RoundedCornerShape(12.dp))
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(12.dp))
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        shortcuts.filter { it.enabled }.forEach { shortcut ->
            if (shortcut.lineBreak) {
                Spacer(Modifier.fillMaxWidth().height(1.dp))
            } else {
                ShortcutKey(
                    shortcut = shortcut,
                    ctrl = false,
                    alt = false,
                    onCtrl = {},
                    onAlt = {},
                    onPaste = {},
                    onText = {},
                )
            }
        }
    }
}

@Composable
private fun DragHandle(
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDragging: (Boolean) -> Unit,
) {
    var accumulated by remember { mutableStateOf(0f) }
    Icon(
        Icons.Outlined.DragHandle,
        contentDescription = "Drag to reorder",
        tint = BaasshColors.Dim,
        modifier = Modifier
            .size(24.dp)
            .pointerInput(Unit) {
                val threshold = 44.dp.toPx()
                detectDragGesturesAfterLongPress(
                    onDragStart = { onDragging(true) },
                    onDragEnd = {
                        accumulated = 0f
                        onDragging(false)
                    },
                    onDragCancel = {
                        accumulated = 0f
                        onDragging(false)
                    },
                    onDrag = { change, drag ->
                        change.consume()
                        accumulated += drag.y
                        while (accumulated <= -threshold) {
                            accumulated += threshold
                            onMoveUp()
                        }
                        while (accumulated >= threshold) {
                            accumulated -= threshold
                            onMoveDown()
                        }
                    },
                )
            },
    )
}

@Composable
private fun AddShortcutDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Unit) {
    var label by remember { mutableStateOf("") }
    var payload by remember { mutableStateOf("") }
    var keys by remember { mutableStateOf("") }
    val parsed = remember(keys) { if (keys.isBlank()) null else ShortcutKeys.parse(keys) }
    val canAdd = label.isNotBlank() && (if (keys.isBlank()) payload.isNotEmpty() else parsed != null)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add custom key") },
        text = {
            Column {
                OutlinedTextField(label, { label = it }, label = { Text("Label") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    payload,
                    { payload = it },
                    label = { Text("Text to send") },
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    keys,
                    { keys = it },
                    label = { Text("Keys, e.g. ctrl-a d") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                if (keys.isBlank()) {
                    Text("Use the shortcut bar for named keys. Custom actions send text.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                } else if (parsed != null) {
                    Text(
                        "Sends: ${ShortcutKeys.describePayload(ShortcutKeys.toPayload(parsed))}",
                        color = BaasshColors.Cyan,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text("Can't parse those keys. Try ctrl-a, alt-x, esc, or plain characters.", color = BaasshColors.Red, style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                if (canAdd) onAdd(label, if (keys.isBlank()) payload else ShortcutKeys.toPayload(parsed!!))
            }) {
                Text("Add", color = BaasshColors.Cyan)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel", color = BaasshColors.Muted) } },
        containerColor = BaasshColors.Surface,
    )
}
