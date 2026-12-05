package com.dlawregiets.baassh.feature.settings

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshChip
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshMark
import com.dlawregiets.baassh.core.designsystem.BaasshSectionLabel
import com.dlawregiets.baassh.core.security.AppLockController
import com.dlawregiets.baassh.core.security.BiometricResult
import com.dlawregiets.baassh.core.terminal.AppearanceRepository
import com.dlawregiets.baassh.core.terminal.SessionPreferences
import com.dlawregiets.baassh.core.terminal.TerminalFont
import com.dlawregiets.baassh.core.terminal.TerminalTheme
import com.dlawregiets.baassh.core.update.UpdateController
import com.dlawregiets.baassh.core.update.UpdateState
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
    appLock: AppLockController,
    appearance: AppearanceRepository,
    sessionPreferences: SessionPreferences,
    versionName: String,
    onOpenShortcuts: () -> Unit,
    update: UpdateController? = null,
) {
    var showThemes by remember { mutableStateOf(false) }
    if (showThemes) {
        BackHandler { showThemes = false }
        ThemePickerScreen(
            appearance = appearance,
            onClose = { showThemes = false },
        )
        return
    }
    var showLicenses by remember { mutableStateOf(false) }
    var selectedLicense by remember { mutableStateOf<OpenSourceLicense?>(null) }
    if (showLicenses) {
        val close = {
            if (selectedLicense != null) selectedLicense = null else showLicenses = false
        }
        BackHandler(onBack = close)
        OpenSourceLicensesScreen(
            selected = selectedLicense,
            onSelect = { selectedLicense = it },
            onClose = close,
        )
        return
    }

    val enabled by appLock.enabled.collectAsState()
    val current by appearance.appearance.collectAsState()
    val agentForwarding by sessionPreferences.agentForwarding.collectAsState()
    val updateState = if (update != null) update.state.collectAsState().value else UpdateState.Idle
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BaasshMark(58.dp)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Settings", style = MaterialTheme.typography.headlineLarge, color = BaasshColors.Text)
                Text(
                    "Security, terminal, and session preferences.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BaasshColors.Muted,
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        BaasshSectionLabel("Security")
        BaasshCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Shield, null, tint = BaasshColors.Cyan, modifier = Modifier.size(20.dp))
                Spacer(Modifier.size(9.dp))
                Column(Modifier.weight(1f)) {
                    Text("App lock", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (enabled) "Biometric unlock is required to open BaaSSH." else "Enable biometric unlock on open.",
                        color = BaasshColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Switch(
                    checked = enabled,
                    onCheckedChange = { checked ->
                        if (checked) {
                            scope.launch {
                                message = when (val result = appLock.enable()) {
                                    BiometricResult.Success -> null
                                    BiometricResult.Cancelled -> null
                                    BiometricResult.Lockout -> "Biometric authentication is locked out."
                                    is BiometricResult.Unavailable -> "Biometrics unavailable: ${result.reason}"
                                    is BiometricResult.KeyInvalidated -> "Biometric key was invalidated."
                                    is BiometricResult.Error -> result.message
                                }
                            }
                        } else {
                            appLock.disable()
                            message = null
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = BaasshColors.Cyan,
                        checkedTrackColor = BaasshColors.SurfaceHigh,
                        uncheckedThumbColor = BaasshColors.Muted,
                        uncheckedTrackColor = BaasshColors.SurfaceHigh,
                    ),
                )
            }
            if (enabled) {
                Spacer(Modifier.height(10.dp))
                BaasshButton(
                    text = "Lock now",
                    onClick = { appLock.lock() },
                    primary = false,
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Lock,
                )
            }
            message?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = BaasshColors.Red, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Spacer(Modifier.height(12.dp))
        BaasshCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("SSH agent forwarding", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text(
                        "Remote hosts can use saved keys for git and other services. Signatures use keys protected by your device lock or biometrics.",
                        color = BaasshColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                Switch(
                    checked = agentForwarding,
                    onCheckedChange = sessionPreferences::setAgentForwarding,
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = BaasshColors.Cyan,
                        checkedTrackColor = BaasshColors.SurfaceHigh,
                        uncheckedThumbColor = BaasshColors.Muted,
                        uncheckedTrackColor = BaasshColors.SurfaceHigh,
                    ),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        BaasshCard {
            Text("Credentials", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Private keys are wrapped by a Keystore key bound to biometrics or your screen lock. The database is encrypted with SQLCipher.",
                color = BaasshColors.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        Spacer(Modifier.height(16.dp))
        BaasshSectionLabel("Appearance")
        BaasshCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Font size", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text("${current.fontSizeSp.toInt()} sp", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = current.fontSizeSp,
                onValueChange = { appearance.setFontSize(it) },
                valueRange = 9f..28f,
                steps = 18,
                colors = SliderDefaults.colors(
                    thumbColor = BaasshColors.Cyan,
                    activeTrackColor = BaasshColors.Cyan,
                    inactiveTrackColor = BaasshColors.LineStrong,
                ),
            )
            Spacer(Modifier.height(4.dp))
            FontChooser(
                selected = current.font,
                onSelect = appearance::setFontFamily,
            )
            Spacer(Modifier.height(12.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showThemes = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Color theme", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text(current.themeName, color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                ThemeSwatch(current.theme.palette)
                Spacer(Modifier.size(10.dp))
                Text("Choose", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
        }
        Spacer(Modifier.height(12.dp))
        BaasshCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenShortcuts),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Shortcut bar", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text("Customize keys and change their order.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Text("Edit", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Button size", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text("${current.shortcutKeyHeightDp.toInt()} dp", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = current.shortcutKeyHeightDp,
                onValueChange = { appearance.setShortcutKeyHeight(it) },
                valueRange = 24f..56f,
                steps = 15,
                colors = SliderDefaults.colors(
                    thumbColor = BaasshColors.Cyan,
                    activeTrackColor = BaasshColors.Cyan,
                    inactiveTrackColor = BaasshColors.LineStrong,
                ),
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Font size", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.weight(1f))
                Text("${current.shortcutFontSizeSp.toInt()} sp", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
            Slider(
                value = current.shortcutFontSizeSp,
                onValueChange = { appearance.setShortcutFontSize(it) },
                valueRange = 8f..20f,
                steps = 11,
                colors = SliderDefaults.colors(
                    thumbColor = BaasshColors.Cyan,
                    activeTrackColor = BaasshColors.Cyan,
                    inactiveTrackColor = BaasshColors.LineStrong,
                ),
            )
        }
        Spacer(Modifier.height(16.dp))
        BaasshSectionLabel("About")
        BaasshCard {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showLicenses = true },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Open source licenses", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text("Third-party software included in BaaSSH.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Text("View", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
            if (update != null) {
                Spacer(Modifier.height(12.dp))
                Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Updates", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                        Text(
                            updateSubtitle(updateState, versionName),
                            color = BaasshColors.Muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    updateAction(updateState)?.let { action ->
                        Text(
                            action,
                            color = BaasshColors.Cyan,
                            style = MaterialTheme.typography.labelLarge,
                            modifier = Modifier.clickable {
                                when (updateState) {
                                    // After the grant, the same tap continues the install.
                                    UpdateState.NeedsPermission, is UpdateState.Available -> update.install()
                                    else -> update.check()
                                }
                            },
                        )
                    }
                }
                if (updateState is UpdateState.Available || updateState is UpdateState.Downloading) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Installing closes open sessions.",
                        color = BaasshColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Version $versionName", color = BaasshColors.Dim, style = MaterialTheme.typography.bodyMedium)
            Text("Apache-2.0", color = BaasshColors.Dim, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(32.dp))
    }
}

private fun updateSubtitle(state: UpdateState, versionName: String): String = when (state) {
    UpdateState.Idle -> "Check for a newer release"
    UpdateState.Checking -> "Checking…"
    UpdateState.UpToDate -> "Up to date"
    is UpdateState.Available -> "Version ${state.versionName} is available"
    UpdateState.NeedsPermission -> "Allow installs to update"
    is UpdateState.Downloading -> "Downloading ${state.percent}%"
    UpdateState.Installing -> "Installing…"
    is UpdateState.Failed -> state.message
}

private fun updateAction(state: UpdateState): String? = when (state) {
    UpdateState.Idle, UpdateState.UpToDate, is UpdateState.Failed -> "Check"
    is UpdateState.Available -> "Install"
    UpdateState.NeedsPermission -> "Allow"
    UpdateState.Checking, is UpdateState.Downloading, UpdateState.Installing -> null
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FontChooser(selected: TerminalFont, onSelect: (TerminalFont) -> Unit) {
    Text("Font", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
    Spacer(Modifier.height(6.dp))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        TerminalFont.entries.forEach { font ->
            val active = font == selected
            BaasshChip(
                text = font.label,
                color = if (active) BaasshColors.Void else BaasshColors.TextSoft,
                background = if (active) BaasshColors.Cyan else BaasshColors.SurfaceRaised,
                modifier = Modifier.clickable { onSelect(font) },
            )
        }
    }
}

@Composable
private fun ThemeSwatch(palette: IntArray) {
    Row(
        modifier = Modifier
            .background(BaasshColors.Void, RoundedCornerShape(4.dp))
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(4.dp)),
    ) {
        palette.take(8).forEach { color ->
            Spacer(
                Modifier
                    .size(7.dp)
                    .background(Color(color)),
            )
        }
    }
}

@Composable
private fun ThemePreview(theme: TerminalTheme) {
    val textStyle = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(theme.background), RoundedCornerShape(6.dp))
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(6.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
    ) {
        Row {
            Text("user@baassh", color = Color(theme.foreground), style = textStyle)
            Text(":~$ ", color = Color(theme.palette[2]), style = textStyle)
            Text("ls", color = Color(theme.foreground), style = textStyle)
        }
        Spacer(Modifier.height(2.dp))
        Row {
            Text("README.md  ", color = Color(theme.palette[4]), style = textStyle)
            Text("notes.txt  ", color = Color(theme.palette[3]), style = textStyle)
            Text("src/", color = Color(theme.palette[1]), style = textStyle)
        }
    }
}

@Composable
private fun ThemePickerScreen(appearance: AppearanceRepository, onClose: () -> Unit) {
    val current by appearance.appearance.collectAsState()
    val themes = remember { appearance.listThemes() }
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, themes) {
        if (query.isBlank()) themes else themes.filter { it.contains(query, ignoreCase = true) }
    }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = themes.indexOf(current.themeName).coerceAtLeast(0),
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(14.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Outlined.ArrowBack, "Back", tint = BaasshColors.TextSoft)
            }
            Column(Modifier.weight(1f)) {
                Text("Color theme", style = MaterialTheme.typography.headlineMedium, color = BaasshColors.Text)
                Text(
                    "${themes.size} Ghostty themes",
                    color = BaasshColors.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("Search themes") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(8.dp))
        LazyColumn(state = listState, modifier = Modifier.weight(1f)) {
            items(filtered, key = { it }) { name ->
                val active = name == current.themeName
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            appearance.setTheme(name)
                            onClose()
                        }
                        .padding(vertical = 8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            name,
                            color = if (active) BaasshColors.Cyan else BaasshColors.TextSoft,
                            style = MaterialTheme.typography.bodyLarge,
                            modifier = Modifier.weight(1f),
                        )
                        if (active) {
                            Text("Current", color = BaasshColors.Cyan, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Spacer(Modifier.height(5.dp))
                    val theme = remember(name) { appearance.loadTheme(name) }
                    if (theme != null) ThemePreview(theme)
                }
            }
        }
    }
}
