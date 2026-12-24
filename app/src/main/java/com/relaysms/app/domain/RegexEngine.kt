package com.relaysms.app.domain

import com.relaysms.app.data.model.ExtractedFieldConfig
import com.relaysms.app.data.model.RegexRuleEntity
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

data class SmsMetadata(
    val senderPhone: String,
    val senderName: String?,
    val receivedTimestamp: Long,
    val messageId: String,
    val simSlot: Int,
    val rawBody: String
)

sealed interface RegexEvaluationResult {
    data class Matched(
        val ruleId: String,
        val ruleName: String,
        val matchedText: String,
        val matchStart: Int,
        val matchEnd: Int,
        val extractedFields: Map<String, String>,
        val renderedMessage: String
    ) : RegexEvaluationResult

    data class NoMatch(val ruleId: String, val ruleName: String) : RegexEvaluationResult
    data class InvalidPattern(val message: String) : RegexEvaluationResult
}

object RegexEngine {

    private val json = Json { ignoreUnknownKeys = true }

    fun decodeFields(fieldsJson: String): List<ExtractedFieldConfig> {
        return runCatching {
            json.decodeFromString<List<ExtractedFieldConfig>>(fieldsJson)
        }.getOrDefault(emptyList())
    }

    fun encodeFields(fields: List<ExtractedFieldConfig>): String {
        return json.encodeToString(kotlinx.serialization.builtins.ListSerializer(ExtractedFieldConfig.serializer()), fields)
    }

    fun evaluate(rule: RegexRuleEntity, metadata: SmsMetadata): RegexEvaluationResult {
        var flags = 0
        if (rule.ignoreCase) flags = flags or Pattern.CASE_INSENSITIVE
        if (rule.multiline) flags = flags or Pattern.MULTILINE
        if (rule.dotMatchesAll) flags = flags or Pattern.DOTALL

        val pattern = try {
            Pattern.compile(rule.pattern, flags)
        } catch (e: PatternSyntaxException) {
            return RegexEvaluationResult.InvalidPattern(e.description ?: e.message ?: "Invalid regex pattern")
        }

        val matcher = pattern.matcher(metadata.rawBody)
        if (!matcher.find()) {
            return RegexEvaluationResult.NoMatch(rule.id, rule.name)
        }

        val configs = decodeFields(rule.extractedFieldsJson)
        val extracted = linkedMapOf<String, String>()

        configs.forEach { cfg ->
            val groupRef = cfg.captureGroup.trim()
            val value = try {
                val idx = groupRef.toIntOrNull()
                if (idx != null) {
                    if (idx in 0..matcher.groupCount()) matcher.group(idx).orEmpty() else ""
                } else if (groupRef.isNotEmpty()) {
                    matcher.group(groupRef).orEmpty()
                } else {
                    ""
                }
            } catch (_: IllegalArgumentException) {
                ""
            }
            extracted[cfg.fieldName.trim()] = value
        }

        val rendered = renderTemplate(
            template = rule.template,
            ruleName = rule.name,
            metadata = metadata,
            extractedFields = extracted
        )

        return RegexEvaluationResult.Matched(
            ruleId = rule.id,
            ruleName = rule.name,
            matchedText = matcher.group(0).orEmpty(),
            matchStart = matcher.start(),
            matchEnd = matcher.end(),
            extractedFields = extracted,
            renderedMessage = rendered
        )
    }

    fun renderTemplate(
        template: String,
        ruleName: String,
        metadata: SmsMetadata,
        extractedFields: Map<String, String>
    ): String {
        val dateObj = Date(metadata.receivedTimestamp)
        val fullFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US)
        val dateFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)
        val timeFmt = SimpleDateFormat("HH:mm", Locale.US)

        val simLabel = when {
            metadata.simSlot >= 0 -> "SIM ${metadata.simSlot + 1}"
            else -> "Default SIM"
        }

        val variables = linkedMapOf(
            "rule_name" to ruleName,
            "sender_phone" to metadata.senderPhone,
            "sender_name" to (metadata.senderName?.takeIf { it.isNotBlank() } ?: metadata.senderPhone),
            "received_at" to fullFmt.format(dateObj),
            "received_date" to dateFmt.format(dateObj),
            "received_time" to timeFmt.format(dateObj),
            "message_id" to metadata.messageId,
            "sim_slot" to simLabel,
            "raw_body" to metadata.rawBody
        )
        extractedFields.forEach { (key, value) ->
            variables[key] = value
        }

        return Regex("\\{\\{\\s*([a-zA-Z0-9_]+)\\s*\\}\\}").replace(template) { match ->
            val key = match.groupValues[1]
            variables[key] ?: match.value
        }
    }

    fun isValidPhoneNumber(input: String): Boolean {
        val cleaned = input.trim().replace("[\\s()-]".toRegex(), "")
        return Regex("^\\+?[1-9]\\d{6,14}$").matches(cleaned)
    }
}
