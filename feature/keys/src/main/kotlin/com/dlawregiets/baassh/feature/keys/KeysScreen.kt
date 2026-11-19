package com.dlawregiets.baassh.feature.keys

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Key
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.data.KeyRepository
import com.dlawregiets.baassh.core.designsystem.PrivateInputDialog
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshMark
import com.dlawregiets.baassh.core.designsystem.BaasshChip
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshSectionLabel
import com.dlawregiets.baassh.core.model.KeyAlgorithm
import com.dlawregiets.baassh.core.model.SshKeySummary
import com.dlawregiets.baassh.core.security.PassphraseRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun KeysScreen(
    keyRepository: KeyRepository,
    onBeginExternalFlow: () -> Unit = {},
    onEndExternalFlow: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val keys by keyRepository.observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var error by remember { mutableStateOf<String?>(null) }
    var generating by remember { mutableStateOf(false) }
    var pendingImport by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var pendingNameImport by remember { mutableStateOf<Pair<String, ByteArray>?>(null) }
    var pendingGenerate by remember { mutableStateOf<Pair<String, KeyAlgorithm>?>(null) }
    var renaming by remember { mutableStateOf<SshKeySummary?>(null) }

    fun importBytes(name: String, bytes: ByteArray) {
        scope.launch {
            try {
                keyRepository.importPem(name, bytes)
                error = null
                bytes.fill(0)
            } catch (e: PassphraseRequiredException) {
                pendingImport = name to bytes
                error = null
            } catch (e: Exception) {
                error = e.message ?: "Key import failed"
                bytes.fill(0)
            }
        }
    }

    val importer = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        onEndExternalFlow()
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val bytes = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                } ?: throw IllegalStateException("Could not read key file")
                val suggested = withContext(Dispatchers.IO) {
                    context.contentResolver.query(
                        uri,
                        arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),
                        null,
                        null,
                        null,
                    )?.use { cursor ->
                        if (cursor.moveToFirst()) cursor.getString(0) else null
                    }
                }
                    ?.substringBeforeLast('.')
                    ?.trim()
                    ?.take(60)
                    ?.takeIf { it.isNotBlank() }
                    ?: "Imported key"
                pendingNameImport = suggested to bytes
            } catch (e: Exception) {
                error = e.message ?: "Key import failed"
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp),
    ) {
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BaasshMark(58.dp)
            Spacer(Modifier.size(10.dp))
            Column(Modifier.weight(1f)) {
                Text("Keys", style = MaterialTheme.typography.headlineLarge, color = BaasshColors.Text)
                Text(
                    "Private material is wrapped by the Keystore.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BaasshColors.Muted,
                )
            }
            BaasshChip("${keys.size} saved", BaasshColors.Cyan, BaasshColors.SurfaceHigh)
        }
        Spacer(Modifier.height(14.dp))
        BaasshCard {
            Row(verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Shield, null, tint = BaasshColors.Cyan, modifier = Modifier.size(18.dp))
                Spacer(Modifier.size(8.dp))
                Text(
                    "Biometric or screen-lock authentication protects key use. Keys and passphrases never appear in backups or logs.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = BaasshColors.TextSoft,
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            BaasshButton(
                text = "Generate",
                onClick = { generating = true },
                modifier = Modifier.weight(1f),
                icon = Icons.Outlined.Add,
            )
            BaasshButton(
                text = "Import",
                onClick = {
                    onBeginExternalFlow()
                    importer.launch(arrayOf("application/octet-stream", "text/plain", "*/*"))
                },
                modifier = Modifier.weight(1f),
                primary = false,
                icon = Icons.Outlined.Download,
            )
            BaasshButton(
                text = "Paste",
                onClick = {
                    val text = clipboard.getText()?.text
                    if (text.isNullOrBlank()) {
                        error = "Clipboard has no key text."
                    } else {
                        pendingNameImport = "Pasted key" to text.toByteArray(Charsets.UTF_8)
                    }
                },
                modifier = Modifier.weight(1f),
                primary = false,
            )
        }
        error?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = BaasshColors.Red, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.height(8.dp))
        BaasshSectionLabel("Vault", "${keys.size} keys")
        if (keys.isEmpty()) {
            Text(
                "No keys yet. Generate an Ed25519 key or import a PEM key.",
                color = BaasshColors.Muted,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(vertical = 12.dp),
            )
        }
        keys.forEach { key ->
            KeyCard(
                key = key,
                onRename = { renaming = key },
                onCopy = { clipboard.setText(AnnotatedString(key.publicKeyOpenSsh)) },
                onDelete = {
                    scope.launch {
                        try {
                            keyRepository.delete(key.id)
                        } catch (e: Exception) {
                            error = e.message ?: "Delete failed"
                        }
                    }
                },
            )
        }
        Spacer(Modifier.height(32.dp))
    }

    if (generating) {
        GenerateKeyDialog(
            onDismiss = { generating = false },
            onGenerate = { name, algorithm ->
                generating = false
                pendingGenerate = name to algorithm
            },
        )
    }

    pendingNameImport?.let { (suggested, bytes) ->
        KeyNameDialog(
            title = "Name this key",
            initial = suggested,
            confirmLabel = "Import",
            onDismiss = {
                pendingNameImport = null
                bytes.fill(0)
            },
            onConfirm = { name ->
                pendingNameImport = null
                importBytes(name, bytes)
            },
        )
    }

    pendingImport?.let { (name, bytes) ->
        PrivateInputDialog(
            title = "Key passphrase",
            subtitle = "This private key is encrypted. Enter its passphrase.",
            submitLabel = "Unlock",
            onCancel = {
                pendingImport = null
                bytes.fill(0)
            },
            onSubmit = { passphraseBytes ->
                val passphrase = passphraseBytes.toString(Charsets.UTF_8).toCharArray()
                passphraseBytes.fill(0)
                pendingImport = null
                scope.launch {
                    try {
                        keyRepository.importPem(name, bytes, passphrase)
                        error = null
                    } catch (e: Exception) {
                        error = e.message ?: "Key import failed"
                    } finally {
                        passphrase.fill('\u0000')
                        bytes.fill(0)
                    }
                }
            },
        )
    }

    renaming?.let { key ->
        KeyNameDialog(
            title = "Rename key",
            initial = key.name,
            confirmLabel = "Save",
            onDismiss = { renaming = null },
            onConfirm = { name ->
                renaming = null
                scope.launch {
                    try {
                        keyRepository.rename(key.id, name)
                        error = null
                    } catch (e: Exception) {
                        error = e.message ?: "Rename failed"
                    }
                }
            },
        )
    }

    pendingGenerate?.let { (name, algorithm) ->
        PrivateInputDialog(
            title = "Protect this key",
            subtitle = "Add an optional passphrase. It is stored with the key in the Keystore.",
            submitLabel = "Use passphrase",
            cancelLabel = "No passphrase",
            onCancel = {
                pendingGenerate = null
                scope.launch {
                    try {
                        keyRepository.generate(name, algorithm, null)
                        error = null
                    } catch (e: Exception) {
                        error = e.message ?: "Key generation failed"
                    }
                }
            },
            onSubmit = { passphraseBytes ->
                val passphrase = passphraseBytes.toString(Charsets.UTF_8).toCharArray()
                passphraseBytes.fill(0)
                pendingGenerate = null
                scope.launch {
                    try {
                        keyRepository.generate(name, algorithm, passphrase)
                        error = null
                    } catch (e: Exception) {
                        error = e.message ?: "Key generation failed"
                    } finally {
                        passphrase.fill('\u0000')
                    }
                }
            },
        )
    }
}

@Composable
private fun KeyCard(
    key: SshKeySummary,
    onRename: () -> Unit,
    onCopy: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
            .background(BaasshColors.Surface, RoundedCornerShape(15.dp))
            .border(1.dp, BaasshColors.Line, RoundedCornerShape(15.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.Key,
            null,
            tint = BaasshColors.Lime,
            modifier = Modifier
                .size(38.dp)
                .background(BaasshColors.SurfaceHigh, RoundedCornerShape(11.dp))
                .padding(9.dp),
        )
        Spacer(Modifier.size(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    key.name,
                    color = BaasshColors.Text,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.size(6.dp))
                BaasshChip(
                    if (key.algorithm == KeyAlgorithm.ED25519) "ED25519" else "RSA 4096",
                    BaasshColors.Lime,
                    BaasshColors.SurfaceHigh,
                )
            }
            Text(
                key.fingerprintSha256,
                color = BaasshColors.Dim,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                "${key.usedByHostCount} hosts use this key",
                color = BaasshColors.Muted,
                style = MaterialTheme.typography.labelSmall,
            )
        }
        IconButton(onClick = onRename) {
            Icon(Icons.Outlined.Edit, "Rename key", tint = BaasshColors.Muted, modifier = Modifier.size(17.dp))
        }
        IconButton(onClick = onCopy) {
            Icon(Icons.Outlined.ContentCopy, "Copy public key", tint = BaasshColors.Muted, modifier = Modifier.size(17.dp))
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Outlined.Delete, "Delete key", tint = BaasshColors.Red, modifier = Modifier.size(17.dp))
        }
    }
}

@Composable
private fun KeyNameDialog(
    title: String,
    initial: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = BaasshColors.Text) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { if (it.length <= 60) name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val trimmed = name.trim()
                    if (trimmed.isNotEmpty()) onConfirm(trimmed)
                },
            ) {
                Text(confirmLabel, color = BaasshColors.Cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = BaasshColors.Muted) }
        },
        containerColor = BaasshColors.Surface,
    )
}

@Composable
private fun GenerateKeyDialog(
    onDismiss: () -> Unit,
    onGenerate: (String, KeyAlgorithm) -> Unit,
) {
    var name by remember { mutableStateOf("id_ed25519") }
    var algorithm by remember { mutableStateOf(KeyAlgorithm.ED25519) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Generate key", color = BaasshColors.Text) },
        text = {
            Column {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    BaasshButton(
                        "Ed25519",
                        onClick = { algorithm = KeyAlgorithm.ED25519 },
                        primary = algorithm == KeyAlgorithm.ED25519,
                        modifier = Modifier.weight(1f),
                    )
                    BaasshButton(
                        "RSA 4096",
                        onClick = { algorithm = KeyAlgorithm.RSA_4096 },
                        primary = algorithm == KeyAlgorithm.RSA_4096,
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "A biometric prompt is required to wrap the private key.",
                    color = BaasshColors.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { if (name.isNotBlank()) onGenerate(name, algorithm) }) {
                Text("Generate", color = BaasshColors.Cyan)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = BaasshColors.Muted) }
        },
        containerColor = BaasshColors.Surface,
    )
}
