package com.assistant.gemini.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import kotlinx.coroutines.delay

/**
 * Obfuscated text field for API keys, Telegram api_hash, verification codes, and 2FA passwords.
 * Masked by default with a "Show" button that temporarily reveals the value for [revealDurationSec]
 * seconds before automatically hiding it again.
 */
@Composable
fun SecretTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Password,
    revealDurationSec: Int = 15
) {
    var revealed by remember { mutableStateOf(false) }
    var remainingSec by remember { mutableIntStateOf(0) }

    LaunchedEffect(revealed) {
        if (revealed) {
            remainingSec = revealDurationSec
            while (remainingSec > 0) {
                delay(1000L)
                remainingSec--
            }
            revealed = false
        } else {
            remainingSec = 0
        }
    }

    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (revealed) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
            TextButton(
                onClick = { revealed = !revealed }
            ) {
                Text(
                    if (revealed) {
                        "Hide (${remainingSec}s)"
                    } else {
                        "Show"
                    }
                )
            }
        },
        modifier = modifier
    )
}
