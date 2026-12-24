package com.relaysms.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.model.ForwardStatus
import com.relaysms.app.ui.theme.StatusError
import com.relaysms.app.ui.theme.StatusSuccess
import com.relaysms.app.ui.theme.StatusWarning
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ForwardingHistoryScreen(app: RelaySmsApp) {
    val logs by app.database.forwardingLogDao().observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val dateFmt = remember { SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Forwarding History") },
                actions = {
                    if (logs.isNotEmpty()) {
                        TextButton(onClick = { scope.launch { app.database.forwardingLogDao().clearAll() } }) {
                            Text("Clear")
                        }
                    }
                }
            )
        }
    ) { padding ->
        if (logs.isEmpty()) {
            Column(modifier = Modifier.fillMaxSize().padding(padding).padding(24.dp)) {
                Text("No forwarding activity yet.")
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(logs, key = { it.id }) { log ->
                    val statusColor = when (log.status) {
                        ForwardStatus.SENT -> StatusSuccess
                        ForwardStatus.FAILED -> StatusError
                        ForwardStatus.RETRYING, ForwardStatus.PENDING -> StatusWarning
                        ForwardStatus.SKIPPED_DUPLICATE -> MaterialTheme.colorScheme.onSurfaceVariant
                    }
                    Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(log.ruleName, style = MaterialTheme.typography.titleSmall)
                                Text(log.status.name, color = statusColor, style = MaterialTheme.typography.labelMedium)
                            }
                            Text(
                                "From ${log.senderName ?: log.senderPhone} to ${log.destinationAdmin} · ${dateFmt.format(Date(log.createdAt))}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(log.renderedBody, style = MaterialTheme.typography.bodySmall)
                            log.lastError?.let {
                                Text(it, color = StatusError, style = MaterialTheme.typography.labelSmall)
                            }
                            if (log.status == ForwardStatus.FAILED || log.status == ForwardStatus.RETRYING) {
                                TextButton(
                                    onClick = {
                                        scope.launch {
                                            app.database.forwardingLogDao().update(
                                                log.copy(attemptCount = log.attemptCount + 1)
                                            )
                                            app.forwardingProcessor.dispatchForwardLog(log.id)
                                        }
                                    }
                                ) {
                                    Text("Retry Now")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
