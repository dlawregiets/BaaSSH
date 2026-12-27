package com.dlawregiets.baassh.feature.terminal

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.dlawregiets.baassh.core.data.HostRepository
import com.dlawregiets.baassh.core.data.Shortcut
import com.dlawregiets.baassh.core.data.ShortcutRepository
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshKeycap
import com.dlawregiets.baassh.core.designsystem.BaasshMark
import com.dlawregiets.baassh.core.designsystem.BaasshStatus
import com.dlawregiets.baassh.core.designsystem.PrivateInputDialog
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.terminal.AppearanceRepository
import com.dlawregiets.baassh.core.terminal.SessionPreferences
import com.dlawregiets.baassh.core.terminal.TerminalEngine

@Composable
fun TerminalScreen(
    controller: TerminalController,
    shortcutRepository: ShortcutRepository,
    appearanceRepository: AppearanceRepository,
    sessionPreferences: SessionPreferences,
    hostRepository: HostRepository,
    onOpenHosts: () -> Unit,
    onOpenKeys: () -> Unit,
    onOpenSettings: () -> Unit,
    onSessionActiveChanged: (Int) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val tabs by controller.tabs.collectAsState()
    val activeId by controller.activeId.collectAsState()
    val active = tabs.firstOrNull { it.id == activeId }
    val hostKeyPrompt by controller.hostKeyPrompt.collectAsState()
    val passwordPrompt by controller.passwordPrompt.collectAsState()
    val shortcuts by shortcutRepository.observeAll().collectAsState(initial = emptyList())
    val hosts by hostRepository.observeAll().collectAsState(initial = emptyList())
    var showHostPicker by remember { mutableStateOf(false) }
    var showNoHosts by remember { mutableStateOf(false) }
    val appearance by appearanceRepository.appearance.collectAsState()
    val agentForwarding by sessionPreferences.agentForwarding.collectAsState()
    val glide by controller.glideTyping.collectAsState()

    LaunchedEffect(appearance) { controller.applyAppearance(appearance) }
    LaunchedEffect(agentForwarding) { controller.setAgentForwarding(agentForwarding) }
    var ctrl by remember { mutableStateOf(false) }
    var alt by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pendingPaste by remember { mutableStateOf<String?>(null) }
    var selectedText by remember { mutableStateOf<String?>(null) }
    val clipboard = LocalClipboardManager.current
    val sessionCount = tabs.count { it.state == "connected" }
    val context = LocalContext.current
    val notificationPermission =
        rememberLauncherForActivityResult(
            ActivityResultContracts.RequestPermission(),
        ) {}
    LaunchedEffect(sessionCount) {
        if (sessionCount > 0 && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onSessionActiveChanged(sessionCount)
    }

    LaunchedEffect(activeId) {
        ctrl = false
        alt = false
        selectedText = null
        active?.view?.ctrlLatched = false
        active?.view?.altLatched = false
        active?.view?.onSelectionChanged = { selectedText = it }
        active?.view?.onUserInput = { menuOpen = false }
        active?.view?.onModifierConsumed = {
            ctrl = false
            alt = false
        }
    }

    LaunchedEffect(Unit) {
        shortcutRepository.ensureDefaults()
        controller.ensureInitialTabs()
    }

    fun hideKeyboard() {
        active?.view?.dismissKeyboard()
    }

    Box(
        modifier =
            modifier
                .fillMaxSize()
                .background(BaasshColors.TerminalBackground),
    ) {
        Column(Modifier.fillMaxSize()) {
            TabBar(
                controller = controller,
                tabs = tabs,
                activeId = activeId,
                onNewTab = {
                    when {
                        hosts.isEmpty() -> showNoHosts = true
                        hosts.size == 1 -> controller.connect(hosts.first())
                        else -> showHostPicker = true
                    }
                },
                onOpenMenu = { menuOpen = true },
            )
            ConnectionStrip(
                state = active?.state ?: "idle",
                hostKey = active?.hostKey,
                error = active?.error,
                canReconnect =
                    active?.host != null &&
                        active.state in setOf("saved", "closed", "offline", "auth failed", "shell failed"),
                onReconnect = { active?.let(controller::reconnect) },
            )
            // Wrap the terminal and the selection strip in one Box so the strip can overlay
            // the terminal instead of changing its measured size. Adding/removing the strip
            // must not resize the terminal, or it would reflow the grid and clear the
            // selection the user is still dragging.
            Box(
                modifier =
                    Modifier
                        .fillMaxWidth()
                        .weight(1f),
            ) {
                if (active != null) {
                    key(active.id) {
                        AndroidView(
                            factory = { active.view },
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            BaasshMark(92.dp)
                            Spacer(Modifier.height(8.dp))
                            Text("No open sessions", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "Connect to a host from the Hosts tab.",
                                color = BaasshColors.Dim,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
                selectedText?.let { text ->
                    Row(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .align(Alignment.BottomCenter)
                                .height(34.dp)
                                .background(BaasshColors.Surface)
                                .border(1.dp, BaasshColors.Line)
                                .padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("${text.length} chars selected", color = BaasshColors.Muted, style = MaterialTheme.typography.labelSmall)
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Copy",
                            color = BaasshColors.Cyan,
                            style = MaterialTheme.typography.labelLarge,
                            modifier =
                                Modifier.clickable {
                                    clipboard.setText(AnnotatedString(text))
                                    active?.view?.clearSelection()
                                },
                        )
                        Spacer(Modifier.size(14.dp))
                        Text(
                            "Cancel",
                            color = BaasshColors.Dim,
                            style = MaterialTheme.typography.labelMedium,
                            modifier = Modifier.clickable { active?.view?.clearSelection() },
                        )
                    }
                }
            }
            ShortcutBar(
                shortcuts = shortcuts,
                ctrl = ctrl,
                alt = alt,
                glide = glide,
                keyHeight = appearance.shortcutKeyHeightDp.dp,
                fontSize = appearance.shortcutFontSizeSp.sp,
                onCtrl = {
                    ctrl = !ctrl
                    active?.view?.ctrlLatched = ctrl
                },
                onAlt = {
                    alt = !alt
                    active?.view?.altLatched = alt
                },
                onPaste = {
                    val text = clipboard.getText()?.text
                    val view = active?.view
                    if (!text.isNullOrEmpty() && view != null) {
                        if (view.paste(text) == TerminalEngine.PasteResult.REJECTED) {
                            pendingPaste = text
                        }
                    }
                },
                onGlide = { controller.setGlideTyping(!glide) },
                onKey = { bytes -> active?.view?.sendShortcut(bytes) },
            )
        }
        if (menuOpen) {
            Box(
                Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) { detectTapGestures { menuOpen = false } },
            )
            Column(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 48.dp, end = 6.dp)
                    .width(190.dp)
                    .background(BaasshColors.Surface, RoundedCornerShape(10.dp))
                    .border(1.dp, BaasshColors.Line, RoundedCornerShape(10.dp))
                    .padding(vertical = 4.dp),
            ) {
                NavigationMenuItem("Hosts list", Icons.Outlined.Dns) {
                    menuOpen = false
                    hideKeyboard()
                    onOpenHosts()
                }
                NavigationMenuItem("Keys", Icons.Outlined.Key) {
                    menuOpen = false
                    hideKeyboard()
                    onOpenKeys()
                }
                NavigationMenuItem("Settings", Icons.Outlined.Settings) {
                    menuOpen = false
                    hideKeyboard()
                    onOpenSettings()
                }
            }
        }
    }

    hostKeyPrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = { controller.trustHostKey(prompt.tabId, false) },
            title = { Text(if (prompt.keyTypeChanged) "Host key type changed?" else "Trust this host?") },
            text = {
                Column {
                    Text(
                        if (prompt.keyTypeChanged) {
                            "This server previously used a different key type. Only continue if you expected this change."
                        } else {
                            "First connection to this server."
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(prompt.fingerprint, color = BaasshColors.Cyan, style = MaterialTheme.typography.labelSmall)
                    Spacer(Modifier.height(8.dp))
                    Text("Verify this SHA-256 fingerprint before trusting the server.", color = BaasshColors.Muted)
                }
            },
            confirmButton = {
                TextButton(onClick = { controller.trustHostKey(prompt.tabId, true) }) {
                    Text("Trust and connect", color = BaasshColors.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { controller.trustHostKey(prompt.tabId, false) }) {
                    Text("Cancel", color = BaasshColors.Muted)
                }
            },
            containerColor = BaasshColors.Surface,
        )
    }

    if (showHostPicker) {
        AlertDialog(
            onDismissRequest = { showHostPicker = false },
            title = { Text("Connect to host") },
            text = {
                Column(
                    Modifier
                        .heightIn(max = 360.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    hosts.forEach { host ->
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    showHostPicker = false
                                    controller.connect(host)
                                }.padding(vertical = 10.dp),
                        ) {
                            Text(host.name, color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                            Text(
                                "${host.username}@${host.host}:${host.port}",
                                color = BaasshColors.Muted,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHostPicker = false }) {
                    Text("Cancel", color = BaasshColors.Muted)
                }
            },
            containerColor = BaasshColors.Surface,
        )
    }

    if (showNoHosts) {
        AlertDialog(
            onDismissRequest = { showNoHosts = false },
            title = { Text("No hosts configured") },
            text = { Text("Add a host before opening another tab.", color = BaasshColors.Muted) },
            confirmButton = {
                TextButton(onClick = {
                    showNoHosts = false
                    onOpenHosts()
                }) {
                    Text("Open Hosts", color = BaasshColors.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNoHosts = false }) {
                    Text("Cancel", color = BaasshColors.Muted)
                }
            },
            containerColor = BaasshColors.Surface,
        )
    }

    pendingPaste?.let { text ->
        AlertDialog(
            onDismissRequest = { pendingPaste = null },
            title = { Text("Paste anyway?") },
            text = {
                Column {
                    Text("This text contains line breaks or paste markers that can run commands immediately.", color = BaasshColors.Muted)
                    Spacer(Modifier.height(8.dp))
                    Text(text.take(160), color = BaasshColors.TextSoft, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingPaste = null
                    active?.view?.paste(text, allowUnsafe = true)
                }) {
                    Text("Paste", color = BaasshColors.Cyan)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingPaste = null }) {
                    Text("Cancel", color = BaasshColors.Muted)
                }
            },
            containerColor = BaasshColors.Surface,
        )
    }

    passwordPrompt?.let { prompt ->
        PrivateInputDialog(
            title = prompt.title,
            subtitle = "No password is stored. Enter it for this connection.",
            onCancel = { controller.submitPassword(prompt.tabId, null) },
            onSubmit = { controller.submitPassword(prompt.tabId, it) },
        )
    }
}

@Composable
private fun TabBar(
    controller: TerminalController,
    tabs: List<TerminalTabUi>,
    activeId: String?,
    onNewTab: () -> Unit,
    onOpenMenu: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(44.dp)
                .background(BaasshColors.Surface)
                .border(1.dp, BaasshColors.Line),
        verticalAlignment = Alignment.Bottom,
    ) {
        Row(
            modifier =
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            tabs.forEach { tab ->
                val selected = tab.id == activeId
                Row(
                    modifier =
                        Modifier
                            .height(40.dp)
                            .widthIn(min = 72.dp)
                            .padding(end = 3.dp)
                            .background(
                                if (selected) BaasshColors.Void else BaasshColors.Surface,
                                RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp),
                            ).border(
                                1.dp,
                                if (selected) BaasshColors.Line else BaasshColors.Surface,
                                RoundedCornerShape(topStart = 9.dp, topEnd = 9.dp),
                            ).clickable { controller.activate(tab.id) }
                            .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .background(
                                if (tab.state == "connected") BaasshColors.Lime else BaasshColors.Amber,
                                RoundedCornerShape(50),
                            ),
                    )
                    Spacer(Modifier.size(6.dp))
                    Text(
                        tab.title,
                        color = if (selected) BaasshColors.Text else BaasshColors.Muted,
                        style = MaterialTheme.typography.labelLarge,
                        maxLines = 1,
                    )
                    Spacer(Modifier.size(8.dp))
                    Text(
                        "×",
                        color = BaasshColors.Dim,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.clickable { controller.close(tab.id) },
                    )
                }
            }
            Icon(
                Icons.Outlined.Add,
                contentDescription = "New terminal tab",
                tint = BaasshColors.Dim,
                modifier =
                    Modifier
                        .size(38.dp)
                        .clickable(onClick = onNewTab)
                        .padding(10.dp),
            )
        }
        IconButton(
            onClick = onOpenMenu,
            modifier = Modifier.size(42.dp),
        ) {
            Icon(Icons.Outlined.Menu, "Open navigation menu", tint = BaasshColors.TextSoft)
        }
    }
}

@Composable
private fun NavigationMenuItem(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, tint = BaasshColors.Cyan, modifier = Modifier.size(18.dp))
        Spacer(Modifier.size(12.dp))
        Text(label, color = BaasshColors.TextSoft, style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun ConnectionStrip(
    state: String,
    hostKey: String?,
    error: String?,
    canReconnect: Boolean,
    onReconnect: () -> Unit,
) {
    Row(
        modifier =
            Modifier
                .fillMaxWidth()
                .height(23.dp)
                .background(BaasshColors.Void)
                .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BaasshStatus(state, if (state == "connected") BaasshColors.Lime else BaasshColors.Amber)
        Spacer(Modifier.size(8.dp))
        Text(
            error ?: hostKey?.substringAfter(" ")?.take(30) ?: "libghostty-vt",
            color = if (error != null) BaasshColors.Red else BaasshColors.Dim,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            modifier = Modifier.weight(1f),
        )
        if (canReconnect) {
            Text(
                "Reconnect",
                color = BaasshColors.Cyan,
                style = MaterialTheme.typography.labelMedium,
                modifier = Modifier.clickable(onClick = onReconnect),
            )
        }
        Spacer(Modifier.size(8.dp))
        BaasshMark(18.dp)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ShortcutBar(
    shortcuts: List<Shortcut>,
    ctrl: Boolean,
    alt: Boolean,
    glide: Boolean,
    keyHeight: Dp,
    fontSize: TextUnit,
    onCtrl: () -> Unit,
    onAlt: () -> Unit,
    onPaste: () -> Unit,
    onGlide: () -> Unit,
    onKey: (ByteArray) -> Unit,
) {
    FlowRow(
        modifier =
            Modifier
                .fillMaxWidth()
                .background(BaasshColors.Surface)
                .padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        shortcuts.filter { it.enabled }.forEach { shortcut ->
            if (shortcut.lineBreak) {
                Spacer(Modifier.fillMaxWidth().height(1.dp))
            } else {
                ShortcutKey(
                    shortcut = shortcut,
                    ctrl = ctrl,
                    alt = alt,
                    glide = glide,
                    keyHeight = keyHeight,
                    fontSize = fontSize,
                    onCtrl = onCtrl,
                    onAlt = onAlt,
                    onPaste = onPaste,
                    onGlide = onGlide,
                    onText = onKey,
                )
            }
        }
    }
}
