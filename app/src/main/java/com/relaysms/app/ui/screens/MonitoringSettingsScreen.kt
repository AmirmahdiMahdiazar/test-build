package com.relaysms.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.relaysms.app.domain.RegexEngine
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch

private data class MonitoringRowItem(
    val normalizedAddress: String,
    val displayAddress: String,
    val contactName: String?,
    val enabled: Boolean
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MonitoringSettingsScreen(
    app: RelaySmsApp,
    onOpenConversation: (String) -> Unit
) {
    val conversations by app.database.conversationDao().observeAll().collectAsState(initial = emptyList())
    val monitored by app.database.monitoredConversationDao().observeAll().collectAsState(initial = emptyList())
    var query by remember { mutableStateOf("") }
    var filterMode by remember { mutableStateOf("all") }
    var showAddDialog by remember { mutableStateOf(false) }
    var newPhone by remember { mutableStateOf("") }
    var newError by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val rows = remember(conversations, monitored, query, filterMode) {
        val map = linkedMapOf<String, MonitoringRowItem>()
        monitored.forEach { entry ->
            map[entry.normalizedAddress] = MonitoringRowItem(
                normalizedAddress = entry.normalizedAddress,
                displayAddress = entry.displayAddress,
                contactName = entry.contactName,
                enabled = entry.enabled
            )
        }
        conversations.forEach { conv ->
            val key = app.smsRepository.normalizeAddress(conv.address)
            if (!map.containsKey(key)) {
                map[key] = MonitoringRowItem(
                    normalizedAddress = key,
                    displayAddress = conv.address,
                    contactName = conv.contactName,
                    enabled = false
                )
            }
        }
        val q = query.trim().lowercase()
        map.values
            .filter { item ->
                when (filterMode) {
                    "enabled" -> item.enabled
                    "off" -> !item.enabled
                    else -> true
                }
            }
            .filter { item ->
                q.isEmpty() ||
                    item.displayAddress.lowercase().contains(q) ||
                    (item.contactName?.lowercase()?.contains(q) == true)
            }
            .sortedWith(compareByDescending<MonitoringRowItem> { it.enabled }.thenBy { it.contactName ?: it.displayAddress })
    }

    val enabledCount = monitored.count { it.enabled }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Monitoring Settings") },
                actions = {
                    if (enabledCount > 0) {
                        TextButton(onClick = { scope.launch { app.database.monitoredConversationDao().disableAll() } }) {
                            Text("Disable All")
                        }
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Outlined.Add, contentDescription = "Add monitored phone number")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("$enabledCount monitored conversation(s)", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Monitoring is disabled by default. Only messages from conversations enabled here are evaluated by regex rules or forwarded.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search contacts or phone numbers") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = filterMode == "all", onClick = { filterMode = "all" }, label = { Text("All") })
                FilterChip(selected = filterMode == "enabled", onClick = { filterMode = "enabled" }, label = { Text("Monitored") })
                FilterChip(selected = filterMode == "off", onClick = { filterMode = "off" }, label = { Text("Off") })
            }
            Spacer(modifier = Modifier.height(8.dp))

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(rows, key = { it.normalizedAddress }) { row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenConversation(row.displayAddress) }
                            .padding(vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(row.contactName ?: row.displayAddress, style = MaterialTheme.typography.titleSmall)
                            Text(
                                row.displayAddress,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = row.enabled,
                            onCheckedChange = { checked ->
                                scope.launch {
                                    app.smsRepository.setConversationMonitoring(
                                        address = row.displayAddress,
                                        contactName = row.contactName,
                                        enabled = checked
                                    )
                                }
                            }
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }

    if (showAddDialog) {
        AlertDialog(
            onDismissRequest = { showAddDialog = false; newError = null },
            title = { Text("Monitor Phone Number") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newPhone,
                        onValueChange = { newPhone = it; newError = null },
                        label = { Text("Sender Phone Number") },
                        singleLine = true
                    )
                    newError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (RegexEngine.isValidPhoneNumber(newPhone)) {
                            scope.launch {
                                app.smsRepository.setConversationMonitoring(
                                    address = newPhone.trim(),
                                    contactName = null,
                                    enabled = true
                                )
                            }
                            newPhone = ""
                            newError = null
                            showAddDialog = false
                        } else {
                            newError = "Enter a valid phone number (7–15 digits)."
                        }
                    }
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false; newError = null }) { Text("Cancel") }
            }
        )
    }
}
