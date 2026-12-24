package com.relaysms.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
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
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    app: RelaySmsApp,
    isDefaultSms: Boolean,
    onRequestDefaultSmsRole: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onNewMessage: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var syncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf<String?>(null) }
    val conversations by remember(query) {
        if (query.isBlank()) app.database.conversationDao().observeAll()
        else app.database.conversationDao().search(query.trim())
    }.collectAsState(initial = emptyList())
    val monitoredEntries by app.database.monitoredConversationDao().observeEnabled()
        .collectAsState(initial = emptyList())
    val monitoredKeys = remember(monitoredEntries) {
        monitoredEntries.map { it.normalizedAddress }.toSet()
    }
    val scope = rememberCoroutineScope()
    val timeFmt = remember { SimpleDateFormat("MMM d, HH:mm", Locale.US) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Messages", fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(
                        enabled = !syncing,
                        onClick = {
                            scope.launch {
                                syncing = true
                                syncStatus = "Syncing device SMS history..."
                                try {
                                    val result = app.smsRepository.syncExistingSmsFromSystem(
                                        onProgress = { imported ->
                                            syncStatus = "Synced $imported messages..."
                                        }
                                    )
                                    syncStatus = result.fold(
                                        onSuccess = { count ->
                                            if (count > 0) {
                                                "Imported $count new SMS messages"
                                            } else {
                                                "Inbox is up to date"
                                            }
                                        },
                                        onFailure = { error ->
                                            "Sync failed: ${error.message ?: "Unknown error"}"
                                        }
                                    )
                                } catch (error: Exception) {
                                    syncStatus = "Sync failed: ${error.message ?: "Unknown error"}"
                                } finally {
                                    syncing = false
                                }
                            }
                        }
                    ) {
                        Icon(Icons.Outlined.Sync, contentDescription = "Sync SMS inbox")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onNewMessage) {
                Icon(Icons.Outlined.Add, contentDescription = "New message")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            AnimatedVisibility(
                visible = syncing || syncStatus != null,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
                    if (syncing) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                    syncStatus?.let { status ->
                        Text(
                            text = status,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = !isDefaultSms,
                enter = fadeIn() + expandVertically(),
                exit = fadeOut() + shrinkVertically()
            ) {
                Column {
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Default SMS app required", style = MaterialTheme.typography.titleSmall)
                                Text(
                                    "Set Relay SMS as default for full send, receive, and Inbox sync.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Button(onClick = onRequestDefaultSmsRole) {
                                Text("Enable")
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("Search conversations or messages") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true
            )

            Spacer(modifier = Modifier.height(12.dp))

            Crossfade(targetState = conversations.isEmpty(), label = "conversations-empty") { isEmpty ->
                if (isEmpty) {
                    Text(
                        "No conversations yet. Tap Sync above to import device SMS or + to start a new message.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 24.dp)
                    )
                } else {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(conversations, key = { it.address }) { item ->
                            Column(modifier = Modifier.animateItem()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            scope.launch { app.database.conversationDao().markRead(item.address) }
                                            onOpenConversation(item.address)
                                        }
                                        .padding(vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text(
                                                text = item.contactName?.takeIf { it.isNotBlank() } ?: item.address,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = if (item.unreadCount > 0) FontWeight.Bold else FontWeight.Medium
                                            )
                                            Text(
                                                text = timeFmt.format(Date(item.lastTimestamp)),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = item.lastMessagePreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (monitoredKeys.contains(app.smsRepository.normalizeAddress(item.address))) {
                                            Text(
                                                text = "Monitored",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                    }
                                    IconButton(
                                        onClick = {
                                            scope.launch {
                                                app.database.messageDao().deleteByAddress(item.address)
                                                app.database.conversationDao().deleteByAddress(item.address)
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Outlined.Delete, contentDescription = "Delete conversation")
                                    }
                                }
                                HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                            }
                        }
                    }
                }
            }
        }
    }
}
