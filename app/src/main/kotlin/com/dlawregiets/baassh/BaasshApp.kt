package com.dlawregiets.baassh

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.activity.compose.BackHandler
import android.app.Activity
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.feature.hosts.HostsScreen
import com.dlawregiets.baassh.feature.keys.KeysScreen
import com.dlawregiets.baassh.feature.settings.SettingsScreen
import com.dlawregiets.baassh.feature.terminal.ShortcutEditorScreen
import com.dlawregiets.baassh.feature.terminal.TerminalScreen

private enum class RootTab(val label: String, val icon: ImageVector) {
    Hosts("Hosts", Icons.Outlined.Dns),
    Keys("Keys", Icons.Outlined.Key),
    Terminal("Terminal", Icons.Outlined.Terminal),
    Settings("Settings", Icons.Outlined.Settings),
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun BaasshApp(container: AppContainer) {
    val locked by container.appLock.locked.collectAsState()
    if (locked) {
        LockScreen(container.appLock)
        return
    }
    val onboarded by container.onboarding.completed.collectAsState()
    if (!onboarded) {
        FirstRunScreen(container.appLock, onComplete = container.onboarding::complete)
        return
    }

    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var showShortcuts by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current
    val tab = RootTab.entries[tabIndex]

    BackHandler {
        when {
            showShortcuts -> showShortcuts = false
            tab != RootTab.Hosts -> tabIndex = RootTab.Hosts.ordinal
            else -> (context as? Activity)?.moveTaskToBack(true)
        }
    }

    LaunchedEffect(Unit) { container.shortcutRepository.ensureDefaults() }

    Scaffold(
        containerColor = BaasshColors.Void,
        // Lift the whole scaffold (content and bottom bar) above the keyboard so the
        // terminal resizes exactly once per IME transition; the bar never hides and
        // reappears, which would cause a second layout jump. Insets are handled only
        // here (imePadding) - manifest adjustResize is gone and edge-to-edge is on.
        modifier = Modifier.imePadding(),
        bottomBar = {
            if (!WindowInsets.isImeVisible) {
                RootBottomBar(
                    selected = tab,
                    onSelect = {
                        showShortcuts = false
                        tabIndex = it.ordinal
                    },
                )
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
            if (showShortcuts) {
                ShortcutEditorScreen(
                    repository = container.shortcutRepository,
                    onClose = { showShortcuts = false },
                )
            } else when (tab) {
                RootTab.Hosts -> HostsScreen(
                    hostRepository = container.hostRepository,
                    keyRepository = container.keyRepository,
                    onConnect = {
                        container.terminalController.connect(it)
                        tabIndex = RootTab.Terminal.ordinal
                    },
                    onOpenConnection = { id ->
                        container.terminalController.activate(id)
                        tabIndex = RootTab.Terminal.ordinal
                    },
                    findOpenConnection = container.terminalController::mostRecentConnectionTab,
                )
                RootTab.Keys -> KeysScreen(
                    keyRepository = container.keyRepository,
                    onBeginExternalFlow = container.appLock::beginExternalFlow,
                    onEndExternalFlow = container.appLock::endExternalFlow,
                )
                RootTab.Terminal -> TerminalScreen(
                    controller = container.terminalController,
                    shortcutRepository = container.shortcutRepository,
                    appearanceRepository = container.appearanceRepository,
                    sessionPreferences = container.sessionPreferences,
                    hostRepository = container.hostRepository,
                    onOpenHosts = { tabIndex = RootTab.Hosts.ordinal },
                    onOpenKeys = { tabIndex = RootTab.Keys.ordinal },
                    onOpenSettings = { tabIndex = RootTab.Settings.ordinal },
                    onSessionActiveChanged = { count ->
                        if (count > 0) SessionService.start(context, count) else SessionService.stop(context)
                    },
                )
                RootTab.Settings -> SettingsScreen(
                    appLock = container.appLock,
                    appearance = container.appearanceRepository,
                    sessionPreferences = container.sessionPreferences,
                    versionName = BuildConfig.VERSION_NAME,
                    onOpenShortcuts = { showShortcuts = true },
                    // The dev build has another application id and signing key, so it cannot be updated this way.
                    update = if (BuildConfig.DEBUG) null else container.updateController,
                )
            }
        }
    }
}

@Composable
private fun RootBottomBar(selected: RootTab, onSelect: (RootTab) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BaasshColors.Surface)
            .windowInsetsPadding(WindowInsets.navigationBars)
            .height(66.dp)
            .padding(horizontal = 16.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.SpaceAround,
        verticalAlignment = Alignment.Top,
    ) {
        RootTab.entries.forEach { tab ->
            val active = tab == selected
            Column(
                modifier = Modifier
                    .clickable { onSelect(tab) }
                    .padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(
                    imageVector = tab.icon,
                    contentDescription = tab.label,
                    tint = if (active) BaasshColors.Cyan else BaasshColors.Dim,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = tab.label,
                    color = if (active) BaasshColors.Cyan else BaasshColors.Dim,
                    style = MaterialTheme.typography.labelSmall,
                )
            }
        }
    }
}
