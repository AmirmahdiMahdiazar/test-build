package com.relaysms.app.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.domain.DuplicateStrategy
import com.relaysms.app.domain.RuleBackupManager
import com.relaysms.app.domain.RuleImportCandidate
import com.relaysms.app.ui.theme.RelayAnimatedSwitch
import com.relaysms.app.ui.theme.StatusError
import com.relaysms.app.ui.theme.StatusSuccess
import com.relaysms.app.ui.theme.StatusWarning
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch
import java.io.File

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RulesScreen(
    app: RelaySmsApp,
    onCreateRule: () -> Unit,
    onEditRule: (String) -> Unit
) {
    val context = LocalContext.current
    val rules by app.database.regexRuleDao().observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var bannerMessage by remember { mutableStateOf<String?>(null) }
    var bannerError by remember { mutableStateOf(false) }

    var importPreview by remember { mutableStateOf<List<RuleImportCandidate>?>(null) }
    val selectedIndexes = remember { mutableStateListOf<Int>() }
    var duplicateStrategy by remember { mutableStateOf(DuplicateStrategy.SKIP) }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val json = RuleBackupManager.exportToJson(rules)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                }.onSuccess {
                    bannerError = false
                    bannerMessage = "Exported ${rules.size} rules to .smsrules file."
                }.onFailure { err ->
                    bannerError = true
                    bannerMessage = "Export failed: ${err.message}"
                }
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                runCatching {
                    val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                        ?: throw IllegalStateException("Could not read file")
                    RuleBackupManager.parseAndPreview(raw, rules).getOrThrow()
                }.onSuccess { candidates ->
                    importPreview = candidates
                    selectedIndexes.clear()
                    candidates.forEachIndexed { idx, c -> if (c.isValidPattern) selectedIndexes.add(idx) }
                }.onFailure { err ->
                    bannerError = true
                    bannerMessage = "Import failed: ${err.message}"
                }
            }
        }
    }

    fun shareRulesBackup() {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(exportDir, "relay-sms-rules.smsrules")
            file.writeText(RuleBackupManager.exportToJson(rules))
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val share = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(share, "Share .smsrules Backup"))
        }.onFailure { err ->
            bannerError = true
            bannerMessage = "Share failed: ${err.message}"
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Regex Rules") },
                actions = {
                    IconButton(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                        Icon(Icons.Outlined.Upload, contentDescription = "Import .smsrules")
                    }
                    IconButton(
                        onClick = { exportLauncher.launch("relay-sms-rules.smsrules") },
                        enabled = rules.isNotEmpty()
                    ) {
                        Icon(Icons.Outlined.Download, contentDescription = "Export .smsrules")
                    }
                    IconButton(onClick = { shareRulesBackup() }, enabled = rules.isNotEmpty()) {
                        Icon(Icons.Outlined.Share, contentDescription = "Share rules")
                    }
                }
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onCreateRule) {
                Icon(Icons.Outlined.Add, contentDescription = "Add rule")
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp)
        ) {
            AnimatedVisibility(visible = bannerMessage != null) {
                bannerMessage?.let { msg ->
                    Card(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 10.dp),
                        colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(msg, color = if (bannerError) StatusError else StatusSuccess, modifier = Modifier.weight(1f))
                            TextButton(onClick = { bannerMessage = null }) { Text("Dismiss") }
                        }
                    }
                }
            }

            if (rules.isEmpty()) {
                Text(
                    "No regex rules yet. Tap + to create a rule or import a .smsrules backup.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp)
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(rules, key = { it.id }) { rule ->
                        Card(
                            modifier = Modifier
                                .fillMaxWidth()
                                .animateItem()
                                .animateContentSize()
                                .clickable { onEditRule(rule.id) },
                            colors = CardDefaults.cardColors(containerColor = SurfaceCard)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(rule.name, style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        rule.pattern,
                                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                RelayAnimatedSwitch(
                                    checked = rule.enabled,
                                    onCheckedChange = { checked ->
                                        scope.launch { app.database.regexRuleDao().setEnabled(rule.id, checked) }
                                    }
                                )
                                IconButton(
                                    onClick = {
                                        scope.launch { app.database.regexRuleDao().deleteById(rule.id) }
                                    }
                                ) {
                                    Icon(Icons.Outlined.Delete, contentDescription = "Delete rule")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    importPreview?.let { candidates ->
        AlertDialog(
            onDismissRequest = { importPreview = null },
            title = { Text("Import .smsrules Preview") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Duplicate handling:", style = MaterialTheme.typography.labelMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        DuplicateStrategy.entries.forEach { st ->
                            FilterChip(
                                selected = duplicateStrategy == st,
                                onClick = { duplicateStrategy = st },
                                label = { Text(st.name.lowercase().replaceFirstChar { it.uppercase() }) }
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(4.dp))
                    candidates.forEachIndexed { idx, c ->
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                            Checkbox(
                                checked = selectedIndexes.contains(idx),
                                enabled = c.isValidPattern,
                                onCheckedChange = { checked ->
                                    if (checked && !selectedIndexes.contains(idx)) selectedIndexes.add(idx)
                                    if (!checked) selectedIndexes.remove(idx)
                                }
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(c.rule.name, style = MaterialTheme.typography.bodyMedium)
                                Text(c.rule.pattern, style = MaterialTheme.typography.labelSmall.copy(fontFamily = FontFamily.Monospace))
                                if (!c.isValidPattern) {
                                    Text("Invalid: ${c.patternError}", color = StatusError, style = MaterialTheme.typography.labelSmall)
                                } else if (c.duplicateReason != null) {
                                    Text("Duplicate (${c.duplicateReason})", color = StatusWarning, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val chosen = candidates.filterIndexed { i, _ -> selectedIndexes.contains(i) }
                        scope.launch {
                            val (entities, res) = RuleBackupManager.buildEntitiesForImport(chosen, rules, duplicateStrategy)
                            entities.forEach { app.database.regexRuleDao().upsert(it) }
                            bannerError = false
                            bannerMessage = "Imported ${res.imported}, replaced ${res.replaced}, skipped ${res.skipped}."
                            importPreview = null
                        }
                    }
                ) { Text("Import Selected") }
            },
            dismissButton = {
                TextButton(onClick = { importPreview = null }) { Text("Cancel") }
            }
        )
    }
}
