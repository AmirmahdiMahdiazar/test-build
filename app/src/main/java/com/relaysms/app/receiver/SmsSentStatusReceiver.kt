package com.relaysms.app.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.data.model.ForwardStatus
import com.relaysms.app.data.model.MessageStatus
import com.relaysms.app.worker.SmsForwardingWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsSentStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val app = context.applicationContext as RelaySmsApp
        val succeeded = resultCode == Activity.RESULT_OK
        val totalParts = intent.getIntExtra(EXTRA_TOTAL_PARTS, 1).coerceAtLeast(1)
        val errorDetail = if (succeeded) null else describeSmsError(resultCode)

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_SMS_SENT -> {
                        val msgId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
                        if (msgId <= 0) return@launch
                        val msg = app.database.messageDao().getById(msgId) ?: return@launch

                        // Monotonic guard: never downgrade DELIVERED or overwrite completed SENT
                        // due to delayed or duplicate carrier broadcasts.
                        if (msg.status == MessageStatus.DELIVERED) return@launch

                        if (succeeded) {
                            val nextSentParts = (msg.sentParts + 1).coerceAtMost(totalParts)
                            val newStatus = if (nextSentParts >= totalParts) MessageStatus.SENT else MessageStatus.SENDING
                            val updated = msg.copy(
                                expectedParts = totalParts,
                                sentParts = nextSentParts,
                                status = if (newStatus.rank() >= msg.status.rank()) newStatus else msg.status,
                                statusDetail = if (newStatus == MessageStatus.SENT) null else "Submitting ($nextSentParts/$totalParts)",
                                statusUpdatedAt = System.currentTimeMillis()
                            )
                            app.database.messageDao().update(updated)
                            if (newStatus == MessageStatus.SENT) {
                                updateSystemSmsType(context, msg.telephonyId, Telephony.Sms.MESSAGE_TYPE_SENT, Telephony.Sms.STATUS_NONE)
                            }
                        } else if (msg.status != MessageStatus.SENT) {
                            app.database.messageDao().updateStatusWithDetail(
                                id = msgId,
                                status = MessageStatus.FAILED,
                                detail = errorDetail
                            )
                            updateSystemSmsType(context, msg.telephonyId, Telephony.Sms.MESSAGE_TYPE_FAILED, Telephony.Sms.STATUS_FAILED)
                        }
                    }

                    ACTION_SMS_DELIVERED -> {
                        val msgId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
                        if (msgId <= 0 || !succeeded) return@launch
                        val msg = app.database.messageDao().getById(msgId) ?: return@launch
                        val nextDelivered = (msg.deliveredParts + 1).coerceAtMost(totalParts)
                        val fullyDelivered = nextDelivered >= totalParts
                        val updated = msg.copy(
                            expectedParts = totalParts,
                            deliveredParts = nextDelivered,
                            status = if (fullyDelivered) MessageStatus.DELIVERED else msg.status.coerceAtLeastSent(),
                            statusDetail = if (fullyDelivered) "Delivered" else "Delivering ($nextDelivered/$totalParts)",
                            statusUpdatedAt = System.currentTimeMillis()
                        )
                        app.database.messageDao().update(updated)
                        if (fullyDelivered) {
                            updateSystemSmsType(context, msg.telephonyId, Telephony.Sms.MESSAGE_TYPE_SENT, Telephony.Sms.STATUS_COMPLETE)
                        }
                    }

                    ACTION_FORWARD_SENT -> {
                        val logId = intent.getLongExtra(EXTRA_LOG_ID, -1L)
                        if (logId <= 0) return@launch
                        val log = app.database.forwardingLogDao().getById(logId) ?: return@launch
                        if (log.status == ForwardStatus.SENT) return@launch
                        if (succeeded) {
                            app.database.forwardingLogDao().update(
                                log.copy(
                                    status = ForwardStatus.SENT,
                                    lastError = null,
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                        } else {
                            val canRetry = log.attemptCount < log.maxAttempts
                            app.database.forwardingLogDao().update(
                                log.copy(
                                    status = if (canRetry) ForwardStatus.RETRYING else ForwardStatus.FAILED,
                                    lastError = errorDetail ?: "Carrier send failed (code $resultCode)",
                                    updatedAt = System.currentTimeMillis()
                                )
                            )
                            if (canRetry) {
                                SmsForwardingWorker.enqueueRetry(context, log.id)
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun MessageStatus.coerceAtLeastSent(): MessageStatus {
        return if (this == MessageStatus.DELIVERED) this else MessageStatus.SENT
    }

    private fun updateSystemSmsType(context: Context, telephonyId: Long?, type: Int, status: Int) {
        if (telephonyId == null || telephonyId <= 0) return
        runCatching {
            val values = ContentValues().apply {
                put(Telephony.Sms.TYPE, type)
                put(Telephony.Sms.STATUS, status)
            }
            context.contentResolver.update(
                Telephony.Sms.CONTENT_URI,
                values,
                "${Telephony.Sms._ID} = ?",
                arrayOf(telephonyId.toString())
            )
        }
    }

    private fun describeSmsError(code: Int): String = when (code) {
        SmsManager.RESULT_ERROR_GENERIC_FAILURE -> "Carrier reported a generic failure"
        SmsManager.RESULT_ERROR_NO_SERVICE -> "No cellular service available"
        SmsManager.RESULT_ERROR_NULL_PDU -> "Invalid message PDU"
        SmsManager.RESULT_ERROR_RADIO_OFF -> "Airplane mode or cellular radio is off"
        SmsManager.RESULT_ERROR_LIMIT_EXCEEDED -> "SMS sending rate limit exceeded"
        else -> "Send failed (code $code)"
    }

    companion object {
        const val ACTION_SMS_SENT = "com.relaysms.app.ACTION_SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.relaysms.app.ACTION_SMS_DELIVERED"
        const val ACTION_FORWARD_SENT = "com.relaysms.app.ACTION_FORWARD_SENT"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
        const val EXTRA_LOG_ID = "extra_log_id"
        const val EXTRA_PART_INDEX = "extra_part_index"
        const val EXTRA_TOTAL_PARTS = "extra_total_parts"
        const val EXTRA_SUBSCRIPTION_ID = "extra_subscription_id"
        const val EXTRA_ATTEMPT_NONCE = "extra_attempt_nonce"
    }
}
