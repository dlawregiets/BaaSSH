package com.dlawregiets.baassh

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshMark
import com.dlawregiets.baassh.core.designsystem.BaasshCard
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.security.AppLockController
import com.dlawregiets.baassh.core.security.BiometricResult
import kotlinx.coroutines.launch

@Composable
fun FirstRunScreen(appLock: AppLockController, onComplete: () -> Unit) {
    BackToTaskOnBack()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        BaasshMark(124.dp)
        Spacer(Modifier.height(14.dp))
        Text("Welcome to BaaSSH", style = MaterialTheme.typography.headlineLarge, color = BaasshColors.Text, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(
            "BaaSSH keeps private keys and passwords inside the Android Keystore. Saved keys use biometrics or your device screen lock.",
            style = MaterialTheme.typography.bodyLarge,
            color = BaasshColors.Muted,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(22.dp))
        BaasshCard {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(Icons.Outlined.Fingerprint, null, tint = BaasshColors.Cyan, modifier = Modifier.size(34.dp))
                Spacer(Modifier.height(8.dp))
                Text("Biometric app lock", color = BaasshColors.TextSoft, style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(4.dp))
                Text(
                    "Unlock BaaSSH with a fingerprint, or your device screen lock, and protect saved credentials.",
                    color = BaasshColors.Muted,
                    style = MaterialTheme.typography.bodyMedium,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(12.dp))
                BaasshButton(
                    text = if (busy) "Waiting for biometrics…" else "Enable biometric lock",
                    onClick = {
                        if (busy) return@BaasshButton
                        busy = true
                        scope.launch {
                            message = when (val result = appLock.enable()) {
                                BiometricResult.Success -> {
                                    onComplete()
                                    null
                                }
                                BiometricResult.Cancelled -> null
                                BiometricResult.Lockout -> "Biometric authentication is locked out."
                                is BiometricResult.Unavailable -> "Biometrics unavailable: ${result.reason}"
                                is BiometricResult.KeyInvalidated -> "Biometric key was invalidated."
                                is BiometricResult.Error -> result.message
                            }
                            busy = false
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    icon = Icons.Outlined.Lock,
                )
            }
        }
        message?.let {
            Spacer(Modifier.height(10.dp))
            Text(it, color = BaasshColors.Red, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
        }
        Spacer(Modifier.height(14.dp))
        Text(
            "Not now",
            color = BaasshColors.Muted,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onComplete)
                .padding(vertical = 10.dp),
            textAlign = TextAlign.Center,
        )
    }
}
