package com.relaysms.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.relaysms.app.RelaySmsApp
import com.relaysms.app.worker.SmsForwardingWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_LOCKED_BOOT_COMPLETED
        ) return

        val pendingResult = goAsync()
        val app = context.applicationContext as RelaySmsApp
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.database.forwardingLogDao().getRetryable().forEach { log ->
                    SmsForwardingWorker.enqueueRetry(context, log.id)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
