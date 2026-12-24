package com.relaysms.app.receiver

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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

        CoroutineScope(Dispatchers.IO).launch {
            try {
                when (intent.action) {
                    ACTION_SMS_SENT -> {
                        val msgId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
                        if (msgId > 0) {
                            app.database.messageDao().updateStatus(
                                msgId,
                                if (succeeded) MessageStatus.SENT else MessageStatus.FAILED
                            )
                        }
                    }

                    ACTION_SMS_DELIVERED -> {
                        val msgId = intent.getLongExtra(EXTRA_MESSAGE_ID, -1L)
                        if (msgId > 0 && succeeded) {
                            app.database.messageDao().updateStatus(msgId, MessageStatus.DELIVERED)
                        }
                    }

                    ACTION_FORWARD_SENT -> {
                        val logId = intent.getLongExtra(EXTRA_LOG_ID, -1L)
                        if (logId > 0) {
                            val log = app.database.forwardingLogDao().getById(logId) ?: return@launch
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
                                        lastError = "Carrier send failed (code $resultCode)",
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                                if (canRetry) {
                                    SmsForwardingWorker.enqueueRetry(context, log.id)
                                }
                            }
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SMS_SENT = "com.relaysms.app.ACTION_SMS_SENT"
        const val ACTION_SMS_DELIVERED = "com.relaysms.app.ACTION_SMS_DELIVERED"
        const val ACTION_FORWARD_SENT = "com.relaysms.app.ACTION_FORWARD_SENT"
        const val EXTRA_MESSAGE_ID = "extra_message_id"
        const val EXTRA_LOG_ID = "extra_log_id"
        const val EXTRA_PART_INDEX = "extra_part_index"
    }
}
