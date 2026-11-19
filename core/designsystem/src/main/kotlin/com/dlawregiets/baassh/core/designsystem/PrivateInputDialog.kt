package com.dlawregiets.baassh.core.designsystem

import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider

/**
 * Password/passphrase prompt using the system IME with a password field.
 * Password keyboard types disable suggestions, autofill, and personalized
 * learning; the dialog is also marked FLAG_SECURE.
 */
@Composable
fun PrivateInputDialog(
    title: String,
    subtitle: String,
    onCancel: () -> Unit,
    onSubmit: (ByteArray) -> Unit,
    submitLabel: String = "Connect",
    cancelLabel: String = "Cancel",
    allowEmptySubmit: Boolean = false,
) {
    var value by remember { mutableStateOf("") }
    var revealed by remember { mutableStateOf(false) }
    val focusRequester = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current

    Dialog(onDismissRequest = onCancel) {
        val view = LocalView.current
        DisposableEffect(Unit) {
            val window = (view.parent as? DialogWindowProvider)?.window
            window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE) }
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(BaasshColors.Surface, RoundedCornerShape(22.dp))
                .border(1.dp, BaasshColors.Cyan.copy(alpha = 0.25f), RoundedCornerShape(22.dp))
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.Lock, null, tint = BaasshColors.Cyan, modifier = Modifier.height(20.dp))
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(title, color = BaasshColors.Text, style = MaterialTheme.typography.titleLarge)
                    Text(subtitle, color = BaasshColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            Spacer(Modifier.height(10.dp))
            BasicTextField(
                value = value,
                onValueChange = { value = it },
                singleLine = true,
                textStyle = MaterialTheme.typography.titleLarge.copy(color = BaasshColors.Cyan),
                cursorBrush = SolidColor(BaasshColors.Cyan),
                visualTransformation = if (revealed) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                    autoCorrectEnabled = false,
                ),
                keyboardActions = KeyboardActions(
                    onDone = {
                        if (value.isNotEmpty() || allowEmptySubmit) {
                            onSubmit(value.toByteArray())
                        }
                    },
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .focusRequester(focusRequester)
                    .background(BaasshColors.Void, RoundedCornerShape(9.dp))
                    .border(1.dp, BaasshColors.Cyan.copy(alpha = 0.3f), RoundedCornerShape(9.dp))
                    .padding(12.dp)
                    .semantics {
                        contentDescription = when {
                            value.isEmpty() -> "Password empty"
                            value.length == 1 -> "1 character entered"
                            else -> "${value.length} characters entered"
                        }
                    },
                decorationBox = { innerTextField ->
                    Box {
                        if (value.isEmpty()) {
                            Text(
                                "Private input",
                                color = BaasshColors.Dim,
                                style = MaterialTheme.typography.titleLarge,
                            )
                        }
                        innerTextField()
                    }
                },
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "System password field · no suggestions or learning",
                    color = BaasshColors.Dim,
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    if (revealed) "Hide" else "Show",
                    color = BaasshColors.Cyan,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    softWrap = false,
                    textAlign = TextAlign.End,
                    modifier = Modifier
                        .clickable(
                            onClickLabel = if (revealed) "Hide password" else "Show password",
                        ) { revealed = !revealed }
                        .semantics {
                            contentDescription = if (revealed) "Hide password" else "Show password"
                        },
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BaasshButton(cancelLabel, onClick = onCancel, primary = false, modifier = Modifier.weight(1f))
                BaasshButton(
                    submitLabel,
                    onClick = { onSubmit(value.toByteArray()) },
                    modifier = Modifier.weight(1f),
                    enabled = value.isNotEmpty() || allowEmptySubmit,
                )
            }
        }
        LaunchedEffect(Unit) {
            focusRequester.requestFocus()
            keyboard?.show()
        }
    }
}
