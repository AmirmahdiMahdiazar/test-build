package com.relaysms.app.service

import android.app.Service
import android.content.Intent
import android.net.Uri
import android.os.IBinder
import android.telephony.TelephonyManager
import com.relaysms.app.RelaySmsApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class HeadlessSmsSendService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == TelephonyManager.ACTION_RESPOND_VIA_MESSAGE) {
            val message = intent.getStringExtra(Intent.EXTRA_TEXT)
            val uri: Uri? = intent.data
            val destination = uri?.schemeSpecificPart?.substringBefore("?").orEmpty()

            if (!message.isNullOrBlank() && destination.isNotBlank()) {
                val app = applicationContext as RelaySmsApp
                CoroutineScope(Dispatchers.IO).launch {
                    app.smsRepository.sendSmsMessage(destination, message)
                    stopSelf(startId)
                }
                return START_NOT_STICKY
            }
        }
        stopSelf(startId)
        return START_NOT_STICKY
    }
}
