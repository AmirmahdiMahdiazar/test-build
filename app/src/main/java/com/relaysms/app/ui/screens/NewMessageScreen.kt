package com.relaysms.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.repository.ContactSummary
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewMessageScreen(
    app: RelaySmsApp,
    initialBody: String,
    onBack: () -> Unit,
    onSent: (String) -> Unit
) {
    var recipient by remember { mutableStateOf("") }
    var body by remember { mutableStateOf(initialBody) }
    var contacts by remember { mutableStateOf<List<ContactSummary>>(emptyList()) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(recipient) {
        contacts = app.smsRepository.queryContacts(recipient)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("New Message") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp)
        ) {
            OutlinedTextField(
                value = recipient,
                onValueChange = { recipient = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Phone number or contact name") },
                singleLine = true
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = body,
                onValueChange = { body = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text("Message") },
                minLines = 3
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(
                onClick = {
                    val dest = recipient.trim()
                    val text = body.trim()
                    if (dest.isNotEmpty() && text.isNotEmpty()) {
                        scope.launch {
                            app.smsRepository.sendSmsMessage(dest, text)
                            onSent(dest)
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = recipient.isNotBlank() && body.isNotBlank()
            ) {
                Text("Send SMS")
            }
            Spacer(modifier = Modifier.height(16.dp))
            Text("Contacts", style = MaterialTheme.typography.titleSmall)
            LazyColumn(modifier = Modifier.weight(1f)) {
                items(contacts) { c ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { recipient = c.phoneNumber }
                            .padding(vertical = 10.dp)
                    ) {
                        Text(c.name, style = MaterialTheme.typography.bodyMedium)
                        Text(
                            c.phoneNumber,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
                }
            }
        }
    }
}
