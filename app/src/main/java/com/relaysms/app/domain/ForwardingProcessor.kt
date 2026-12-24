package com.relaysms.app.domain

import android.content.Context
import com.relaysms.app.data.local.RelayDatabase
import com.relaysms.app.data.local.SettingsDataStore
import com.relaysms.app.data.model.ForwardStatus
import com.relaysms.app.data.model.ForwardingLogEntity
import com.relaysms.app.data.model.MatchMode
import com.relaysms.app.data.model.MessageEntity
import com.relaysms.app.data.model.ProcessedFingerprintEntity
import com.relaysms.app.data.repository.SmsRepository
import com.relaysms.app.receiver.SmsSentStatusReceiver
import java.security.MessageDigest

class ForwardingProcessor(
    private val context: Context,
    private val database: RelayDatabase,
    private val settings: SettingsDataStore,
    private val smsRepository: SmsRepository
) {

    suspend fun processIncomingMessage(message: MessageEntity) {
        // Selective monitoring gate: NEVER evaluate regex rules or forward
        // messages from conversations that are not explicitly enabled by the user.
        if (!smsRepository.isConversationMonitored(message.address)) return

        val cfg = settings.current()
        if (!cfg.autoForwardEnabled) return
        if (!RegexEngine.isValidPhoneNumber(cfg.adminPhoneNumber)) return

        val enabledRules = database.regexRuleDao().getEnabledRules()
        if (enabledRules.isEmpty()) return

        val metadata = SmsMetadata(
            senderPhone = message.address,
            senderName = message.contactName,
            receivedTimestamp = message.timestamp,
            messageId = message.sequenceNumber ?: "MSG-${message.id}",
            simSlot = message.simSlot,
            rawBody = message.body
        )

        val windowMs = cfg.duplicateWindowMinutes * 60_000L
        val now = System.currentTimeMillis()
        database.fingerprintDao().pruneOlderThan(now - (24 * 60 * 60_000L))

        for (rule in enabledRules) {
            val result = RegexEngine.evaluate(rule, metadata)
            if (result !is RegexEvaluationResult.Matched) continue

            val fingerprint = sha256("${message.address}|${message.body}|${rule.id}")
            if (cfg.duplicateDetectionEnabled) {
                val recent = database.fingerprintDao().findRecent(fingerprint, now - windowMs)
                if (recent != null) {
                    database.forwardingLogDao().insert(
                        ForwardingLogEntity(
                            messageId = message.id,
                            ruleId = rule.id,
                            ruleName = rule.name,
                            senderPhone = message.address,
                            senderName = message.contactName,
                            destinationAdmin = cfg.adminPhoneNumber,
                            renderedBody = result.renderedMessage,
                            status = ForwardStatus.SKIPPED_DUPLICATE,
                            attemptCount = 0,
                            maxAttempts = cfg.maxRetryAttempts,
                            lastError = "Suppressed duplicate within ${cfg.duplicateWindowMinutes} min window"
                        )
                    )
                    if (cfg.matchMode == MatchMode.FIRST_MATCH) break else continue
                }
            }

            database.fingerprintDao().insert(
                ProcessedFingerprintEntity(
                    hash = fingerprint,
                    messageId = message.id,
                    ruleId = rule.id,
                    createdAt = now
                )
            )

            val logId = database.forwardingLogDao().insert(
                ForwardingLogEntity(
                    messageId = message.id,
                    ruleId = rule.id,
                    ruleName = rule.name,
                    senderPhone = message.address,
                    senderName = message.contactName,
                    destinationAdmin = cfg.adminPhoneNumber,
                    renderedBody = result.renderedMessage,
                    status = ForwardStatus.PENDING,
                    attemptCount = 1,
                    maxAttempts = cfg.maxRetryAttempts,
                    simSubscriptionId = cfg.preferredSimSubscriptionId
                )
            )

            dispatchForwardLog(logId)

            if (cfg.matchMode == MatchMode.FIRST_MATCH) break
        }
    }

    suspend fun dispatchForwardLog(logId: Long): Boolean {
        val log = database.forwardingLogDao().getById(logId) ?: return false
        val sendResult = smsRepository.dispatchRawSms(
            destination = log.destinationAdmin,
            body = log.renderedBody,
            subscriptionId = log.simSubscriptionId,
            action = SmsSentStatusReceiver.ACTION_FORWARD_SENT,
            extraId = log.id,
            extraKey = SmsSentStatusReceiver.EXTRA_LOG_ID
        )
        return if (sendResult.isSuccess) {
            true
        } else {
            val nextStatus = if (log.attemptCount < log.maxAttempts) {
                ForwardStatus.RETRYING
            } else {
                ForwardStatus.FAILED
            }
            database.forwardingLogDao().update(
                log.copy(
                    status = nextStatus,
                    lastError = sendResult.exceptionOrNull()?.message ?: "Unable to queue SMS",
                    updatedAt = System.currentTimeMillis()
                )
            )
            false
        }
    }

    suspend fun sendTestForward(adminPhone: String): Result<Long> {
        if (!RegexEngine.isValidPhoneNumber(adminPhone)) {
            return Result.failure(IllegalArgumentException("Invalid admin phone number"))
        }
        val cfg = settings.current()
        val body = "Relay SMS test message. Admin forwarding is configured and ready."
        val logId = database.forwardingLogDao().insert(
            ForwardingLogEntity(
                messageId = -1L,
                ruleId = "test-sms",
                ruleName = "Test SMS",
                senderPhone = "Local Device",
                senderName = "Relay SMS",
                destinationAdmin = adminPhone,
                renderedBody = body,
                status = ForwardStatus.PENDING,
                attemptCount = 1,
                maxAttempts = 1,
                simSubscriptionId = cfg.preferredSimSubscriptionId
            )
        )
        val ok = dispatchForwardLog(logId)
        return if (ok) Result.success(logId) else Result.failure(IllegalStateException("Failed to send test SMS"))
    }

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }
}
