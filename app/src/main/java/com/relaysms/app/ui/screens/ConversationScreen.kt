package com.relaysms.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.model.MessageDirection
import com.relaysms.app.data.model.MessageEntity
import com.relaysms.app.ui.theme.SurfaceElevated
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConversationScreen(
    app: RelaySmsApp,
    address: String,
    onBack: () -> Unit
) {
    val messages by app.database.messageDao().observeByAddress(address).collectAsState(initial = emptyList())
    val activeSims = remember { app.smsRepository.getActiveSims() }
    var selectedSubId by remember { mutableIntStateOf(activeSims.firstOrNull()?.subscriptionId ?: -1) }
    var draft by remember { mutableStateOf("") }
    var selectedMessage by remember { mutableStateOf<MessageEntity?>(null) }
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }

    val normalizedAddress = remember(address) { app.smsRepository.normalizeAddress(address) }
    val isMonitoredState by app.database.monitoredConversationDao()
        .observeIsEnabled(normalizedAddress)
        .collectAsState(initial = false)
    val isMonitored = isMonitoredState == true
    val contactName = messages.firstOrNull()?.contactName

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(contactName ?: address)
                        Text(
                            text = if (isMonitored) "Monitoring enabled" else "Not monitored",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (isMonitored) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                },
                actions = {
                    Switch(
                        checked = isMonitored,
                        onCheckedChange = { enabled ->
                            scope.launch {
                                app.smsRepository.setConversationMonitoring(
                                    address = address,
                                    contactName = contactName,
                                    enabled = enabled
                                )
                            }
                        }
                    )
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            LazyColumn(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    val outgoing = msg.direction == MessageDirection.OUTGOING
                    val statusLabel = when (msg.status) {
                        com.relaysms.app.data.model.MessageStatus.SENDING -> "Sending"
                        com.relaysms.app.data.model.MessageStatus.SENT -> "Sent"
                        com.relaysms.app.data.model.MessageStatus.DELIVERED -> "Delivered"
                        com.relaysms.app.data.model.MessageStatus.FAILED -> "Failed"
                        com.relaysms.app.data.model.MessageStatus.RECEIVED -> "Received"
                    }
                    val statusColor = when (msg.status) {
                        com.relaysms.app.data.model.MessageStatus.DELIVERED -> com.relaysms.app.ui.theme.StatusSuccess
                        com.relaysms.app.data.model.MessageStatus.FAILED -> com.relaysms.app.ui.theme.StatusError
                        com.relaysms.app.data.model.MessageStatus.SENDING -> com.relaysms.app.ui.theme.StatusWarning
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateItem(),
                        horizontalArrangement = if (outgoing) Arrangement.End else Arrangement.Start
                    ) {
                        Card(
                            modifier = Modifier
                                .widthIn(max = 300.dp)
                                .clickable { selectedMessage = msg },
                            colors = CardDefaults.cardColors(
                                containerColor = if (outgoing) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f)
                                else SurfaceElevated
                            )
                        ) {
                            Column(modifier = Modifier.padding(12.dp)) {
                                Text(msg.body, style = MaterialTheme.typography.bodyMedium)
                                androidx.compose.animation.AnimatedContent(
                                    targetState = statusLabel,
                                    label = "msgStatus"
                                ) { label ->
                                    Text(
                                        text = if (outgoing) "${dateFmt.format(Date(msg.timestamp))} · $label"
                                        else dateFmt.format(Date(msg.timestamp)),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (outgoing) statusColor else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                msg.statusDetail?.takeIf { msg.status == com.relaysms.app.data.model.MessageStatus.FAILED }?.let { err ->
                                    Text(err, style = MaterialTheme.typography.labelSmall, color = com.relaysms.app.ui.theme.StatusError)
                                }
                            }
                        }
                    }
                }
            }

            if (activeSims.size > 1) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    activeSims.forEach { sim ->
                        FilterChip(
                            selected = selectedSubId == sim.subscriptionId,
                            onClick = { selectedSubId = sim.subscriptionId },
                            label = { Text("SIM ${sim.slotIndex + 1} · ${sim.displayName}") }
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("Type SMS message") }
                )
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = {
                        val text = draft.trim()
                        if (text.isNotEmpty()) {
                            draft = ""
                            scope.launch {
                                app.smsRepository.sendSmsMessage(address, text, selectedSubId)
                            }
                        }
                    }
                ) {
                    Icon(Icons.AutoMirrored.Outlined.Send, contentDescription = "Send SMS")
                }
            }
        }
    }

    selectedMessage?.let { msg ->
        AlertDialog(
            onDismissRequest = { selectedMessage = null },
            title = { Text("Message Details") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Address: ${msg.address}")
                    Text("Direction: ${msg.direction.name}")
                    Text("Status: ${msg.status.name}")
                    Text("Received: ${dateFmt.format(Date(msg.timestamp))}")
                    Text("ID: ${msg.sequenceNumber ?: "MSG-${msg.id}"}")
                    if (msg.simSlot >= 0) Text("SIM Slot: SIM ${msg.simSlot + 1}")
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        scope.launch { app.database.messageDao().deleteById(msg.id) }
                        selectedMessage = null
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { selectedMessage = null }) { Text("Close") }
            }
        )
    }
}
