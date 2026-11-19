package com.dlawregiets.baassh.feature.hosts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.data.HostRepository
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshMark
import com.dlawregiets.baassh.core.designsystem.BaasshChip
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshSectionLabel
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostId
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.SshKeySummary
import kotlinx.coroutines.launch
import java.util.UUID

@Composable
fun HostsScreen(
    hostRepository: HostRepository,
    keyRepository: KeyRepository,
    onConnect: (HostProfile) -> Unit,
    onOpenConnection: (String) -> Unit = {},
    findOpenConnection: (String) -> String? = { null },
    modifier: Modifier = Modifier,
) {
    val hosts by hostRepository.observeAll().collectAsState(initial = emptyList())
    val keys by keyRepository.observeAll().collectAsState(initial = emptyList())
    var editing by remember { mutableStateOf<HostProfile?>(null) }
    val scope = rememberCoroutineScope()

    val current = editing
    if (current != null) {
        BackHandler { editing = null }
        HostEditorScreen(
            initial = current,
            keys = keys,
            onCancel = { editing = null },
            onSave = { updated ->
                scope.launch {
                    hostRepository.upsert(updated)
                    editing = null
                }
            },
            onDelete = {
                scope.launch {
                    hostRepository.delete(current.id.value)
                    editing = null
                }
            },
        )
        return
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BaasshMark(58.dp)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Hosts", style = MaterialTheme.typography.headlineLarge, color = BaasshColors.Text)
                Text(
                    "Your keys stay in the vault.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BaasshColors.Muted,
                )
            }
            BaasshChip("${hosts.count { true }} saved", BaasshColors.Cyan, BaasshColors.SurfaceHigh)
        }
        Spacer(Modifier.height(16.dp))
        BaasshButton(
            text = "Add host",
            onClick = {
                editing = HostProfile(
                    id = HostId(UUID.randomUUID().toString()),
                    name = "New host",
                    host = "",
                    port = 22,
                    username = "",
                    authMode = AuthMode.KEY,
                    keyId = keys.firstOrNull()?.id,
                )
            },
            modifier = Modifier.fillMaxWidth(),
            icon = Icons.Outlined.Add,
        )
        Spacer(Modifier.height(16.dp))
        if (hosts.isEmpty()) {
            BaasshCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Dns, null, tint = BaasshColors.Cyan, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.size(10.dp))
                    Column {
                        Text("No hosts yet", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Add a profile, then choose an SSH key or connect with a password.",
                            color = BaasshColors.Muted,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
            }
        } else {
            BaasshSectionLabel("All hosts", "${hosts.size} saved")
            hosts.forEach { host ->
                HostCard(
                    host = host,
                    keys = keys,
                    onClick = {
                        val openTab = findOpenConnection(host.id.value)
                        if (openTab != null) onOpenConnection(openTab) else onConnect(host)
                    },
                    onLongClick = { editing = host },
                    onConnect = { onConnect(host) },
                )
            }
        }
        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun HostCard(
    host: HostProfile,
    keys: List<SshKeySummary>,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onConnect: () -> Unit,
) {
    val keyName = if (host.authMode == AuthMode.PASSWORD) "password at connect" else keys.firstOrNull { it.id == host.keyId }?.name ?: "no key"
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(BaasshColors.Surface, RoundedCornerShape(15.dp))
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(15.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Dns,
            null,
            tint = BaasshColors.Cyan,
            modifier = Modifier
                .size(38.dp)
                .background(BaasshColors.SurfaceHigh, RoundedCornerShape(11.dp))
                .padding(9.dp),
        )
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Text(host.name, color = BaasshColors.Text, style = MaterialTheme.typography.titleMedium)
            Text(
                "${host.username}@${host.host}:${host.port}",
                color = BaasshColors.Muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Key, null, tint = BaasshColors.Lime, modifier = Modifier.size(11.dp))
                Spacer(Modifier.size(4.dp))
                Text(keyName, color = BaasshColors.Dim, style = MaterialTheme.typography.labelSmall)
            }
        }
        BaasshChip("SSH", BaasshColors.Cyan, BaasshColors.SurfaceHigh)
        Text(
            "Connect",
            color = BaasshColors.Cyan,
            style = MaterialTheme.typography.labelMedium,
            modifier = Modifier
                .clickable(onClick = onConnect)
                .padding(start = 8.dp, end = 4.dp),
        )
        Icon(Icons.Outlined.ChevronRight, null, tint = BaasshColors.Dim, modifier = Modifier.size(16.dp))
    }
}
