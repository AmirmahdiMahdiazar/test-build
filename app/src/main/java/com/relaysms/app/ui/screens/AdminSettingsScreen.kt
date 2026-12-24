package com.relaysms.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.local.AutomationSettings
import com.relaysms.app.data.model.MatchMode
import com.relaysms.app.domain.RegexEngine
import com.relaysms.app.ui.theme.StatusError
import com.relaysms.app.ui.theme.StatusSuccess
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AdminSettingsScreen(
    app: RelaySmsApp,
    isDefaultSms: Boolean,
    onRequestDefaultSmsRole: () -> Unit,
    onRequestPermissions: () -> Unit
) {
    val settings by app.settingsDataStore.settingsFlow.collectAsState(initial = AutomationSettings())
    var phoneInput by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(settings.adminPhoneNumber) {
        if (phoneInput.isEmpty() && settings.adminPhoneNumber.isNotEmpty()) {
            phoneInput = settings.adminPhoneNumber
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Admin Settings") }) }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Administrator Phone Number", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = if (settings.adminPhoneNumber.isNotBlank()) "Current: ${settings.adminPhoneNumber}" else "Not configured",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { phoneInput = it; feedback = null },
                        label = { Text("E.164 Phone Number (e.g. +14155550199)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (RegexEngine.isValidPhoneNumber(phoneInput)) {
                                    scope.launch { app.settingsDataStore.saveAdminPhone(phoneInput) }
                                    isError = false
                                    feedback = "Admin phone saved."
                                } else {
                                    isError = true
                                    feedback = "Enter a valid phone number (7–15 digits, optional +)."
                                }
                            }
                        ) { Text("Save") }
                        OutlinedButton(
                            onClick = {
                                scope.launch { app.settingsDataStore.clearAdminPhone() }
                                phoneInput = ""
                                isError = false
                                feedback = "Admin phone deleted."
                            }
                        ) { Text("Delete") }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    app.forwardingProcessor.sendTestForward(settings.adminPhoneNumber)
                                        .onSuccess {
                                            isError = false
                                            feedback = "Test SMS queued to admin number."
                                        }
                                        .onFailure {
                                            isError = true
                                            feedback = it.message
                                        }
                                }
                            },
                            enabled = settings.adminPhoneNumber.isNotBlank()
                        ) { Text("Test SMS") }
                    }
                    feedback?.let {
                        Text(it, color = if (isError) StatusError else StatusSuccess, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Automatic Forwarding", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.autoForwardEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { app.settingsDataStore.setAutoForwardEnabled(enabled) }
                            },
                            enabled = settings.adminPhoneNumber.isNotBlank()
                        )
                    }
                    Text("Matching Mode", style = MaterialTheme.typography.titleSmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = settings.matchMode == MatchMode.FIRST_MATCH,
                            onClick = { scope.launch { app.settingsDataStore.setMatchMode(MatchMode.FIRST_MATCH) } },
                            label = { Text("First matching rule") }
                        )
                        FilterChip(
                            selected = settings.matchMode == MatchMode.ALL_MATCHES,
                            onClick = { scope.launch { app.settingsDataStore.setMatchMode(MatchMode.ALL_MATCHES) } },
                            label = { Text("All matching rules") }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Duplicate Detection (${settings.duplicateWindowMinutes} min)", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.duplicateDetectionEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { app.settingsDataStore.setDuplicateDetection(enabled, settings.duplicateWindowMinutes) }
                            }
                        )
                    }
                    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Retry Failed Forwards (up to ${settings.maxRetryAttempts}x)", modifier = Modifier.weight(1f))
                        Switch(
                            checked = settings.retryFailedEnabled,
                            onCheckedChange = { enabled ->
                                scope.launch { app.settingsDataStore.setRetryConfig(enabled, settings.maxRetryAttempts) }
                            }
                        )
                    }
                }
            }

            Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Default SMS Role & Permissions", style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (isDefaultSms) "Relay SMS is currently your default SMS application."
                        else "Relay SMS is not the default SMS app yet.",
                        color = if (isDefaultSms) StatusSuccess else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!isDefaultSms) {
                            Button(onClick = onRequestDefaultSmsRole) { Text("Set as Default SMS App") }
                        }
                        OutlinedButton(onClick = onRequestPermissions) { Text("Review Permissions") }
                    }
                }
            }
        }
    }
}
