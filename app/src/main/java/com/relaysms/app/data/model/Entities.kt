package com.relaysms.app.data.model

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

enum class MessageDirection {
    INCOMING,
    OUTGOING
}

enum class MessageStatus {
    RECEIVED,
    SENDING,
    SENT,
    DELIVERED,
    FAILED;

    fun rank(): Int = when (this) {
        FAILED -> 0
        SENDING -> 1
        RECEIVED -> 2
        SENT -> 2
        DELIVERED -> 3
    }
}

enum class ForwardStatus {
    PENDING,
    RETRYING,
    SENT,
    FAILED,
    SKIPPED_DUPLICATE
}

enum class MatchMode {
    FIRST_MATCH,
    ALL_MATCHES
}

@Serializable
data class ExtractedFieldConfig(
    val id: String,
    val fieldName: String,
    val captureGroup: String,
    val outputLabel: String
)

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey val address: String,
    val contactName: String?,
    val lastMessagePreview: String,
    val lastTimestamp: Long,
    val unreadCount: Int = 0,
    val lastSimSlot: Int = -1
)

@Entity(tableName = "monitored_conversations")
data class MonitoredConversationEntity(
    @PrimaryKey val normalizedAddress: String,
    val displayAddress: String,
    val contactName: String?,
    val enabled: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "messages",
    indices = [
        Index(value = ["address"]),
        Index(value = ["timestamp"]),
        Index(value = ["telephonyId"])
    ]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val address: String,
    val contactName: String?,
    val body: String,
    val timestamp: Long,
    val direction: MessageDirection,
    val status: MessageStatus,
    val simSlot: Int = -1,
    val subscriptionId: Int = -1,
    val telephonyId: Long? = null,
    val sequenceNumber: String? = null,
    val expectedParts: Int = 1,
    val sentParts: Int = 0,
    val deliveredParts: Int = 0,
    val statusDetail: String? = null,
    val statusUpdatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "regex_rules")
data class RegexRuleEntity(
    @PrimaryKey val id: String,
    val name: String,
    val pattern: String,
    val ignoreCase: Boolean = true,
    val multiline: Boolean = false,
    val dotMatchesAll: Boolean = false,
    val enabled: Boolean = true,
    val extractedFieldsJson: String = "[]",
    val template: String,
    val priority: Int = 0,
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "forwarding_logs",
    indices = [Index(value = ["status"]), Index(value = ["createdAt"])]
)
data class ForwardingLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val messageId: Long,
    val ruleId: String,
    val ruleName: String,
    val senderPhone: String,
    val senderName: String?,
    val destinationAdmin: String,
    val renderedBody: String,
    val status: ForwardStatus,
    val attemptCount: Int = 1,
    val maxAttempts: Int = 3,
    val lastError: String? = null,
    val simSubscriptionId: Int = -1,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "processed_fingerprints")
data class ProcessedFingerprintEntity(
    @PrimaryKey val hash: String,
    val messageId: Long,
    val ruleId: String,
    val createdAt: Long = System.currentTimeMillis()
)
