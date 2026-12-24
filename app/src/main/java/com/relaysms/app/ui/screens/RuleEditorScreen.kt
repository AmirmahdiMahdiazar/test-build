package com.relaysms.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.model.ExtractedFieldConfig
import com.relaysms.app.data.model.RegexRuleEntity
import com.relaysms.app.domain.RegexEngine
import com.relaysms.app.domain.RegexEvaluationResult
import com.relaysms.app.domain.SmsMetadata
import com.relaysms.app.ui.theme.StatusError
import com.relaysms.app.ui.theme.StatusSuccess
import com.relaysms.app.ui.theme.SurfaceCard
import kotlinx.coroutines.launch
import java.util.UUID

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuleEditorScreen(
    app: RelaySmsApp,
    ruleId: String?,
    onBack: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var pattern by remember { mutableStateOf("") }
    var ignoreCase by remember { mutableStateOf(true) }
    var multiline by remember { mutableStateOf(false) }
    var dotAll by remember { mutableStateOf(false) }
    var template by remember {
        mutableStateOf("Rule: {{rule_name}} Sender: {{sender_name}} Phone: {{sender_phone}} Received: {{received_at}} Code: {{code}}")
    }
    var fields by remember {
        mutableStateOf(listOf(ExtractedFieldConfig(UUID.randomUUID().toString(), "code", "1", "Extracted Code")))
    }
    var sampleSms by remember { mutableStateOf("Your verification code is 482913. Valid for 5 minutes.") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(ruleId) {
        if (ruleId != null) {
            app.database.regexRuleDao().getById(ruleId)?.let { existing ->
                name = existing.name
                pattern = existing.pattern
                ignoreCase = existing.ignoreCase
                multiline = existing.multiline
                dotAll = existing.dotMatchesAll
                template = existing.template
                fields = RegexEngine.decodeFields(existing.extractedFieldsJson)
            }
        }
    }

    val draftRule = RegexRuleEntity(
        id = ruleId ?: UUID.randomUUID().toString(),
        name = name.ifBlank { "Untitled Rule" },
        pattern = pattern,
        ignoreCase = ignoreCase,
        multiline = multiline,
        dotMatchesAll = dotAll,
        extractedFieldsJson = RegexEngine.encodeFields(fields),
        template = template
    )
    val testResult = remember(draftRule, sampleSms) {
        RegexEngine.evaluate(
            draftRule,
            SmsMetadata("+1234567890", "Bank", System.currentTimeMillis(), "TEST-1", 0, sampleSms)
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (ruleId == null) "New Regex Rule" else "Edit Regex Rule") },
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
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Rule Name") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(value = pattern, onValueChange = { pattern = it }, label = { Text("Regex Pattern") }, modifier = Modifier.fillMaxWidth())

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = ignoreCase, onCheckedChange = { ignoreCase = it })
                Text("Ignore case")
                Checkbox(checked = multiline, onCheckedChange = { multiline = it })
                Text("Multiline")
                Checkbox(checked = dotAll, onCheckedChange = { dotAll = it })
                Text("Dot all")
            }

            Text("Extracted Fields", style = MaterialTheme.typography.titleSmall)
            fields.forEachIndexed { idx, field ->
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = field.fieldName,
                        onValueChange = { v -> fields = fields.toMutableList().also { it[idx] = field.copy(fieldName = v) } },
                        label = { Text("Field") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = field.captureGroup,
                        onValueChange = { v -> fields = fields.toMutableList().also { it[idx] = field.copy(captureGroup = v) } },
                        label = { Text("Group #/Name") },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = field.outputLabel,
                        onValueChange = { v -> fields = fields.toMutableList().also { it[idx] = field.copy(outputLabel = v) } },
                        label = { Text("Label") },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            OutlinedButton(
                onClick = {
                    fields = fields + ExtractedFieldConfig(UUID.randomUUID().toString(), "", "", "")
                }
            ) { Text("Add Extracted Field") }

            OutlinedTextField(
                value = template,
                onValueChange = { template = it },
                label = { Text("Forwarding Message Template") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "Built-in variables: {{rule_name}}, {{sender_phone}}, {{sender_name}}, {{received_at}}, {{message_id}}, {{sim_slot}}, {{raw_body}}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Text("Regex Testing Tool", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = sampleSms,
                onValueChange = { sampleSms = it },
                label = { Text("Sample SMS Text") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth()
            )

            Card(colors = CardDefaults.cardColors(containerColor = SurfaceCard), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (testResult) {
                        is RegexEvaluationResult.Matched -> {
                            Text("Matched", color = StatusSuccess)
                            testResult.extractedFields.forEach { (k, v) -> Text("$k = $v") }
                            Text("Preview: ${testResult.renderedMessage}", style = MaterialTheme.typography.bodySmall)
                        }
                        is RegexEvaluationResult.NoMatch -> Text("No match on sample SMS")
                        is RegexEvaluationResult.InvalidPattern -> Text("Invalid regex: ${testResult.message}", color = StatusError)
                    }
                }
            }

            Spacer(modifier = Modifier.height(4.dp))
            Button(
                onClick = {
                    scope.launch {
                        app.database.regexRuleDao().upsert(draftRule)
                        onBack()
                    }
                },
                enabled = name.isNotBlank() && pattern.isNotBlank() && testResult !is RegexEvaluationResult.InvalidPattern,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Rule")
            }
        }
    }
}
