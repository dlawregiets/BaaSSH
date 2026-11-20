package com.dlawregiets.baassh

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Fingerprint
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import com.dlawregiets.baassh.core.designsystem.BaasshButton
import com.dlawregiets.baassh.core.designsystem.BaasshColors
import com.dlawregiets.baassh.core.designsystem.BaasshSheepOutlineMark
import com.dlawregiets.baassh.core.security.AppLockController
import com.dlawregiets.baassh.core.security.BiometricResult
import kotlinx.coroutines.launch

@Composable
fun LockScreen(appLock: AppLockController) {
    BackToTaskOnBack()
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.radialGradient(
                    listOf(BaasshColors.Cyan.copy(alpha = 0.10f), BaasshColors.Void),
                    radius = 900f,
                ),
            ),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier.padding(32.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(82.dp)
                    // White tile: the outline mark is black on white.
                    .background(Color.White, RoundedCornerShape(24.dp)),
                contentAlignment = Alignment.Center,
            ) {
                BaasshSheepOutlineMark(58.dp)
            }
            Spacer(Modifier.height(24.dp))
            Text("BaaSSH", style = MaterialTheme.typography.displayLarge, color = BaasshColors.Text)
            Text(
                "SSH Client for Android",
                style = MaterialTheme.typography.labelMedium,
                color = BaasshColors.Dim,
            )
            Spacer(Modifier.height(42.dp))
            Box(
                modifier = Modifier
                    .size(86.dp)
                    .background(BaasshColors.Cyan.copy(alpha = 0.08f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.Fingerprint,
                    null,
                    tint = BaasshColors.Cyan,
                    modifier = Modifier.size(42.dp),
                )
            }
            Spacer(Modifier.height(18.dp))
            Text("Unlock with biometrics", color = BaasshColors.Text, style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Text(
                "Unlock to reach your sessions.",
                color = BaasshColors.Muted,
                style = MaterialTheme.typography.bodyMedium,
            )
            Spacer(Modifier.height(22.dp))
            BaasshButton(
                text = "Unlock",
                onClick = {
                    scope.launch {
                        message = when (val result = appLock.unlock()) {
                            BiometricResult.Success -> null
                            BiometricResult.Cancelled -> null
                            BiometricResult.Lockout -> "Biometric authentication is locked out."
                            is BiometricResult.Unavailable -> "Biometrics unavailable: ${result.reason}"
                            is BiometricResult.KeyInvalidated -> "Biometric key was invalidated."
                            is BiometricResult.Error -> result.message
                        }
                    }
                },
            )
            message?.let {
                Spacer(Modifier.height(10.dp))
                Text(it, color = BaasshColors.Red, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}
