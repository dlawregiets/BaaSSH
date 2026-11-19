package com.dlawregiets.baassh.feature.hosts

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshChip
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.model.AuthMode
import com.dlawregiets.baassh.core.model.HostProfile
import com.dlawregiets.baassh.core.model.SshKeySummary

@Composable
fun HostEditorScreen(
    initial: HostProfile,
    keys: List<SshKeySummary>,
    onCancel: () -> Unit,
    onSave: (HostProfile) -> Unit,
    onDelete: (() -> Unit)? = null,
) {
    var name by remember(initial.id) { mutableStateOf(initial.name) }
    var host by remember(initial.id) { mutableStateOf(initial.host) }
    var port by remember(initial.id) { mutableStateOf(initial.port.toString()) }
    var username by remember(initial.id) { mutableStateOf(initial.username) }
    var keyId by remember(initial.id) { mutableStateOf(initial.keyId) }
    var authMode by remember(initial.id) { mutableStateOf(initial.authMode) }

    Column(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .background(BaasshColors.Surface)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                Icons.Outlined.ArrowBack,
                "Back",
                tint = BaasshColors.TextSoft,
                modifier = Modifier
                    .size(36.dp)
                    .clickable(onClick = onCancel)
                    .padding(8.dp),
            )
            Spacer(Modifier.size(8.dp))
            Text("Host", style = MaterialTheme.typography.titleLarge, color = BaasshColors.Text, modifier = Modifier.weight(1f))
            Text(
                "Save",
                color = BaasshColors.Cyan,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.clickable {
                    val parsedPort = port.toIntOrNull()?.coerceIn(1, 65535) ?: 22
                    onSave(
                        initial.copy(
                            name = name.ifBlank { "New host" },
                            host = host.trim(),
                            port = parsedPort,
                            username = username.trim(),
                            authMode = authMode,
                            keyId = if (authMode == AuthMode.KEY) keyId else null,
                            updatedAt = java.time.Instant.now(),
                        ),
                    )
                },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp),
        ) {
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = host,
                    onValueChange = { host = it },
                    label = { Text("Host") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = port,
                    onValueChange = { port = it.filter(Char::isDigit) },
                    label = { Text("Port") },
                    singleLine = true,
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.size(width = 104.dp, height = 56.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = username,
                onValueChange = { username = it },
                label = { Text("Username") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            BaasshCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Protocol", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.weight(1f))
                    BaasshChip("SSH", BaasshColors.Cyan, BaasshColors.SurfaceHigh)
                }
                Spacer(Modifier.height(4.dp))
                Text("SSH only in v1. Mosh is not part of this build.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
            }
            Spacer(Modifier.height(10.dp))
            BaasshCard {
                Text("Authentication", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AuthChoice("SSH key", authMode == AuthMode.KEY, Modifier.weight(1f)) { authMode = AuthMode.KEY }
                    AuthChoice("Password at connect", authMode == AuthMode.PASSWORD, Modifier.weight(1f)) { authMode = AuthMode.PASSWORD }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    if (authMode == AuthMode.KEY) "The private key is unlocked with biometrics."
                    else "The password is typed with the system password field at connect; it is not stored.",
                    color = BaasshColors.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            Spacer(Modifier.height(10.dp))
            BaasshCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Key, null, tint = BaasshColors.Lime, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(7.dp))
                    Text("SSH key", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                }
                Spacer(Modifier.height(8.dp))
                if (authMode == AuthMode.PASSWORD) {
                    Text("Password entry is collected at connection time.", color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                } else if (keys.isEmpty()) {
                    Text(
                        "No keys saved. Generate one in the Keys tab before connecting.",
                        color = BaasshColors.Muted,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (authMode == AuthMode.KEY) keys.forEach { key ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
                            .background(
                                if (key.id == keyId) BaasshColors.SurfaceHigh else BaasshColors.Surface,
                                RoundedCornerShape(10.dp),
                            )
                            .border(
                                1.dp,
                                if (key.id == keyId) BaasshColors.Cyan else BaasshColors.Line,
                                RoundedCornerShape(10.dp),
                            )
                            .clickable { keyId = key.id }
                            .padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(key.name, color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                            Text(
                                key.fingerprintSha256,
                                color = BaasshColors.Dim,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 1,
                            )
                        }
                        if (key.id == keyId) {
                            Icon(Icons.Outlined.Check, null, tint = BaasshColors.Cyan, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            BaasshButton(
                text = "Save host",
                onClick = {
                    val parsedPort = port.toIntOrNull()?.coerceIn(1, 65535) ?: 22
                    onSave(
                        initial.copy(
                            name = name.ifBlank { "New host" },
                            host = host.trim(),
                            port = parsedPort,
                            username = username.trim(),
                            authMode = authMode,
                            keyId = if (authMode == AuthMode.KEY) keyId else null,
                            updatedAt = java.time.Instant.now(),
                        ),
                    )
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Outlined.Check,
            )
            if (onDelete != null) {
                Spacer(Modifier.height(10.dp))
                Text(
                    "Delete host",
                    color = BaasshColors.Red,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier
                        .clickable(onClick = onDelete)
                        .padding(vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(28.dp))
        }
    }
}

@Composable
private fun AuthChoice(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier = modifier
            .background(if (selected) BaasshColors.SurfaceHigh else BaasshColors.Surface, RoundedCornerShape(9.dp))
            .border(1.dp, if (selected) BaasshColors.Cyan else BaasshColors.Line, RoundedCornerShape(9.dp))
            .clickable(onClick = onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = if (selected) BaasshColors.Text else BaasshColors.Muted, style = MaterialTheme.typography.labelMedium)
        Spacer(Modifier.weight(1f))
        if (selected) Icon(Icons.Outlined.Check, null, tint = BaasshColors.Cyan, modifier = Modifier.size(14.dp))
    }
}
