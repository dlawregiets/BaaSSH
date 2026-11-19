package com.dlawregiets.baassh.feature.settings

import android.content.res.AssetManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.dlawregiets.baassh.core.designsystem.BaasshColors

/** A third-party component distributed in the APK, with the bundled asset files holding its license text. */
data class OpenSourceLicense(
    val name: String,
    val license: String,
    val description: String,
    val assetPaths: List<String>,
)

object OpenSourceLicenses {
    private const val APACHE = "licenses/apache-2.0.txt"

    val entries: List<OpenSourceLicense> = listOf(
        OpenSourceLicense(
            name = "libghostty-vt",
            license = "MIT",
            description = "Terminal emulation. Mitchell Hashimoto, Ghostty contributors.",
            assetPaths = listOf("licenses/ghostty.txt"),
        ),
        OpenSourceLicense(
            name = "libssh2",
            license = "BSD-3-Clause",
            description = "SSH protocol library. The libssh2 project.",
            assetPaths = listOf("licenses/libssh2.txt"),
        ),
        OpenSourceLicense(
            name = "OpenSSL",
            license = "Apache-2.0",
            description = "Cryptography (libcrypto). The OpenSSL Project Authors.",
            assetPaths = listOf(APACHE),
        ),
        OpenSourceLicense(
            name = "SQLCipher for Android",
            license = "BSD-3-Clause",
            description = "Encrypted database. Zetetic LLC. Includes SQLite (public domain) and LibTomCrypt (public domain).",
            assetPaths = listOf("licenses/sqlcipher.txt", "licenses/libtomcrypt.txt"),
        ),
        OpenSourceLicense(
            name = "Bouncy Castle",
            license = "MIT",
            description = "Key parsing and cryptography. The Legion of the Bouncy Castle Inc.",
            assetPaths = listOf("licenses/bouncycastle.txt"),
        ),
        OpenSourceLicense(
            name = "stb_image",
            license = "MIT / Public domain",
            description = "Image decoding. Sean Barrett and contributors.",
            assetPaths = listOf("licenses/stb_image.txt"),
        ),
        OpenSourceLicense(
            name = "JetBrains Mono Nerd Font",
            license = "OFL-1.1",
            description = "Terminal font. JetBrains; patched by the Nerd Fonts project (MIT).",
            assetPaths = listOf("fonts/NOTICE.txt", "fonts/OFL.txt", "licenses/nerd-fonts.txt"),
        ),
        OpenSourceLicense(
            name = "iTerm2 Color Schemes",
            license = "MIT",
            description = "Terminal color themes. Mark Badolato and contributors.",
            assetPaths = listOf("themes/LICENSE.txt"),
        ),
        OpenSourceLicense(
            name = "AndroidX, Jetpack Compose, Kotlin",
            license = "Apache-2.0",
            description = "Including Room, Biometric, and kotlinx.coroutines. The Android Open Source Project and JetBrains.",
            assetPaths = listOf(APACHE),
        ),
    )

    fun loadText(assets: AssetManager, entry: OpenSourceLicense): String =
        entry.assetPaths.joinToString("\n\n") { path ->
            runCatching { assets.open(path).bufferedReader().use { it.readText() } }
                .getOrElse { "License text unavailable ($path)." }
                .trimEnd()
        }
}

@Composable
internal fun OpenSourceLicensesScreen(
    selected: OpenSourceLicense?,
    onSelect: (OpenSourceLicense) -> Unit,
    onClose: () -> Unit,
) {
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
                Text(
                    selected?.name ?: "Open source licenses",
                    style = MaterialTheme.typography.headlineMedium,
                    color = BaasshColors.Text,
                )
                Text(
                    selected?.license ?: "Third-party software included in BaaSSH.",
                    color = BaasshColors.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (selected == null) {
            LicenseList(onSelect)
        } else {
            LicenseText(selected)
        }
    }
}

@Composable
private fun LicenseList(onSelect: (OpenSourceLicense) -> Unit) {
    LazyColumn(modifier = Modifier.fillMaxSize()) {
        items(OpenSourceLicenses.entries) { entry ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSelect(entry) }
                    .padding(vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(entry.name, color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                    Text(entry.description, color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
                Spacer(Modifier.width(10.dp))
                Text(entry.license, color = BaasshColors.Cyan, style = MaterialTheme.typography.labelLarge)
            }
        }
        item { Spacer(Modifier.height(24.dp)) }
    }
}

@Composable
private fun LicenseText(entry: OpenSourceLicense) {
    val assets = LocalContext.current.assets
    val text = remember(entry) { OpenSourceLicenses.loadText(assets, entry) }
    SelectionContainer {
        Text(
            text,
            color = BaasshColors.TextSoft,
            fontFamily = FontFamily.Monospace,
            fontSize = 11.sp,
            lineHeight = 15.sp,
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 24.dp),
        )
    }
}
