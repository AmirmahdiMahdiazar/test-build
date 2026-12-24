package com.relaysms.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.role.DefaultSmsRoleHelper
import com.relaysms.app.worker.SmsForwardingWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class SmsFallbackReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        // When default SMS app, SmsDeliverReceiver handles persistence and forwarding.
        if (DefaultSmsRoleHelper.isDefaultSmsApp(context)) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages.first().displayOriginatingAddress.orEmpty()
        val body = messages.joinToString(separator = "") { it.displayMessageBody.orEmpty() }
        val timestamp = messages.first().timestampMillis
        val subscriptionId = intent.getIntExtra("subscription", -1)
        val simSlot = intent.getIntExtra("slot", -1)

        val pendingResult = goAsync()
        val app = context.applicationContext as RelaySmsApp

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val saved = app.smsRepository.recordIncomingSms(
                    sender = sender,
                    body = body,
                    timestamp = timestamp,
                    subscriptionId = subscriptionId,
                    simSlot = simSlot,
                    persistToSystemProvider = false
                )
                if (app.smsRepository.isConversationMonitored(sender)) {
                    SmsForwardingWorker.enqueueForMessage(context, saved.id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
