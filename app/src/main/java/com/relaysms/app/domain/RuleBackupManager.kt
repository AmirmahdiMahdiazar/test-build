package com.relaysms.app.domain

import com.relaysms.app.data.model.ExtractedFieldConfig
import com.relaysms.app.data.model.RegexRuleEntity
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID
import java.util.regex.Pattern
import java.util.regex.PatternSyntaxException

enum class DuplicateStrategy {
    SKIP,
    REPLACE,
    RENAME
}

@Serializable
data class PortableRegexRule(
    val id: String,
    val name: String,
    val pattern: String,
    val ignoreCase: Boolean = true,
    val multiline: Boolean = false,
    val dotAll: Boolean = false,
    val enabled: Boolean = true,
    val priority: Int = 1,
    val fields: List<ExtractedFieldConfig> = emptyList(),
    val template: String
)

@Serializable
data class RuleBackupPackage(
    val format: String = FORMAT_ID,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val exportedAt: Long = System.currentTimeMillis(),
    val appVersion: String = "1.2.0",
    val rules: List<PortableRegexRule>
) {
    companion object {
        const val FORMAT_ID = "relaysms-rules"
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

data class RuleImportCandidate(
    val rule: PortableRegexRule,
    val isValidPattern: Boolean,
    val patternError: String? = null,
    val duplicateOfRuleId: String? = null,
    val duplicateReason: String? = null
)

data class RuleImportResult(
    val imported: Int,
    val replaced: Int,
    val skipped: Int,
    val invalid: Int
)

object RuleBackupManager {

    private val json = Json {
        prettyPrint = true
        encodeDefaults = true
        ignoreUnknownKeys = true
    }

    fun exportToJson(rules: List<RegexRuleEntity>): String {
        val portable = rules.map { entity ->
            PortableRegexRule(
                id = entity.id,
                name = entity.name,
                pattern = entity.pattern,
                ignoreCase = entity.ignoreCase,
                multiline = entity.multiline,
                dotAll = entity.dotMatchesAll,
                enabled = entity.enabled,
                priority = entity.priority,
                fields = RegexEngine.decodeFields(entity.extractedFieldsJson),
                template = entity.template
            )
        }
        return json.encodeToString(RuleBackupPackage(rules = portable))
    }

    fun parseAndPreview(rawJson: String, existingRules: List<RegexRuleEntity>): Result<List<RuleImportCandidate>> {
        return runCatching {
            val pkg = json.decodeFromString<RuleBackupPackage>(rawJson)
            require(pkg.format == RuleBackupPackage.FORMAT_ID) {
                "Unsupported file format. Expected a .smsrules backup file."
            }
            require(pkg.schemaVersion in 1..RuleBackupPackage.CURRENT_SCHEMA_VERSION) {
                "Unsupported .smsrules schema version: ${pkg.schemaVersion}"
            }

            pkg.rules.map { rule ->
                var flags = 0
                if (rule.ignoreCase) flags = flags or Pattern.CASE_INSENSITIVE
                if (rule.multiline) flags = flags or Pattern.MULTILINE
                if (rule.dotAll) flags = flags or Pattern.DOTALL

                val patternErr = try {
                    Pattern.compile(rule.pattern, flags)
                    null
                } catch (e: PatternSyntaxException) {
                    e.description ?: "Invalid regex pattern"
                }

                val matchByName = existingRules.firstOrNull { it.name.equals(rule.name.trim(), ignoreCase = true) }
                val matchByPattern = existingRules.firstOrNull { it.pattern == rule.pattern }
                val dup = matchByName ?: matchByPattern
                val dupReason = when {
                    matchByName != null && matchByPattern != null -> "Same name and pattern"
                    matchByName != null -> "Same rule name"
                    matchByPattern != null -> "Same regex pattern"
                    else -> null
                }

                RuleImportCandidate(
                    rule = rule,
                    isValidPattern = patternErr == null && rule.name.isNotBlank() && rule.pattern.isNotBlank(),
                    patternError = patternErr,
                    duplicateOfRuleId = dup?.id,
                    duplicateReason = dupReason
                )
            }
        }
    }

    fun buildEntitiesForImport(
        selected: List<RuleImportCandidate>,
        existingRules: List<RegexRuleEntity>,
        duplicateStrategy: DuplicateStrategy
    ): Pair<List<RegexRuleEntity>, RuleImportResult> {
        val toSave = mutableListOf<RegexRuleEntity>()
        val usedNames = existingRules.map { it.name.lowercase() }.toMutableSet()
        var imported = 0
        var replaced = 0
        var skipped = 0
        var invalid = 0

        for (candidate in selected) {
            if (!candidate.isValidPattern) {
                invalid++
                continue
            }
            val r = candidate.rule
            if (candidate.duplicateOfRuleId != null) {
                when (duplicateStrategy) {
                    DuplicateStrategy.SKIP -> {
                        skipped++
                        continue
                    }
                    DuplicateStrategy.REPLACE -> {
                        toSave += RegexRuleEntity(
                            id = candidate.duplicateOfRuleId,
                            name = r.name.trim(),
                            pattern = r.pattern,
                            ignoreCase = r.ignoreCase,
                            multiline = r.multiline,
                            dotMatchesAll = r.dotAll,
                            enabled = r.enabled,
                            extractedFieldsJson = RegexEngine.encodeFields(r.fields),
                            template = r.template,
                            priority = r.priority,
                            updatedAt = System.currentTimeMillis()
                        )
                        replaced++
                    }
                    DuplicateStrategy.RENAME -> {
                        var candidateName = "${r.name.trim()} (Imported)"
                        var counter = 2
                        while (usedNames.contains(candidateName.lowercase())) {
                            candidateName = "${r.name.trim()} (Imported $counter)"
                            counter++
                        }
                        usedNames.add(candidateName.lowercase())
                        toSave += RegexRuleEntity(
                            id = UUID.randomUUID().toString(),
                            name = candidateName,
                            pattern = r.pattern,
                            ignoreCase = r.ignoreCase,
                            multiline = r.multiline,
                            dotMatchesAll = r.dotAll,
                            enabled = r.enabled,
                            extractedFieldsJson = RegexEngine.encodeFields(r.fields),
                            template = r.template,
                            priority = r.priority,
                            updatedAt = System.currentTimeMillis()
                        )
                        imported++
                    }
                }
            } else {
                usedNames.add(r.name.trim().lowercase())
                toSave += RegexRuleEntity(
                    id = UUID.randomUUID().toString(),
                    name = r.name.trim(),
                    pattern = r.pattern,
                    ignoreCase = r.ignoreCase,
                    multiline = r.multiline,
                    dotMatchesAll = r.dotAll,
                    enabled = r.enabled,
                    extractedFieldsJson = RegexEngine.encodeFields(r.fields),
                    template = r.template,
                    priority = r.priority,
                    updatedAt = System.currentTimeMillis()
                )
                imported++
            }
        }

        return toSave to RuleImportResult(imported, replaced, skipped, invalid)
    }
}
