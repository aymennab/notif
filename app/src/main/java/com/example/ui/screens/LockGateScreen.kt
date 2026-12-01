package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import com.example.system.BiometricHelper
import com.example.ui.components.CalmCard

@Composable
fun LockGateScreen(
    biometricEnabled: Boolean,
    onVerifyPin: (String) -> Boolean,
    onUnlocked: () -> Unit
) {
    val context = LocalContext.current
    var pinInput by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var cooldownSeconds by remember { mutableIntStateOf(0) }

    LaunchedEffect(cooldownSeconds) {
        if (cooldownSeconds > 0) {
            kotlinx.coroutines.delay(1_000L)
            cooldownSeconds -= 1
        }
    }

    LaunchedEffect(biometricEnabled) {
        if (biometricEnabled) {
            val activity = context as? FragmentActivity
            if (activity != null && BiometricHelper.isBiometricAvailable(activity)) {
                BiometricHelper.authenticate(
                    activity = activity,
                    onSuccess = onUnlocked,
                    onError = { msg -> errorMessage = msg }
                )
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        CalmCard(modifier = Modifier.widthIn(max = 420.dp)) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Lock,
                    contentDescription = "NeverBack Locked",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(40.dp)
                )
                Text("NeverBack", style = MaterialTheme.typography.headlineMedium)
                Text(
                    "Enter your private PIN to unlock",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = pinInput,
                    onValueChange = {
                        if (it.length <= 8 && it.all(Char::isDigit)) {
                            pinInput = it
                            errorMessage = null
                        }
                    },
                    label = { Text("PIN") },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    enabled = cooldownSeconds == 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lock_pin_input")
                )

                if (cooldownSeconds > 0) {
                    Text(
                        "Too many incorrect attempts. Try again in ${cooldownSeconds}s.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else {
                    errorMessage?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                    }
                }

                Button(
                    onClick = {
                        if (onVerifyPin(pinInput)) {
                            failedAttempts = 0
                            onUnlocked()
                        } else {
                            failedAttempts += 1
                            pinInput = ""
                            if (failedAttempts >= 5) {
                                cooldownSeconds = 15
                                failedAttempts = 0
                            } else {
                                errorMessage = "Incorrect PIN. Please try again."
                            }
                        }
                    },
                    enabled = pinInput.length >= 4 && cooldownSeconds == 0,
                    modifier = Modifier
                        .fillMaxWidth()
                        .defaultMinSize(minHeight = 48.dp)
                        .testTag("lock_unlock_button")
                ) {
                    Text("Unlock")
                }

                if (biometricEnabled) {
                    val activity = context as? FragmentActivity
                    if (activity != null && BiometricHelper.isBiometricAvailable(activity)) {
                        OutlinedButton(
                            onClick = {
                                BiometricHelper.authenticate(
                                    activity = activity,
                                    onSuccess = onUnlocked,
                                    onError = { msg -> errorMessage = msg }
                                )
                            },
                            modifier = Modifier.fillMaxWidth().defaultMinSize(minHeight = 48.dp)
                        ) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Use Biometrics")
                        }
                    }
                }
            }
        }
    }
}
