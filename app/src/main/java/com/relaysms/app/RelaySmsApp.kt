package com.relaysms.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.os.Build
import com.relaysms.app.data.local.RelayDatabase
import com.relaysms.app.data.local.SettingsDataStore
import com.relaysms.app.data.repository.SmsRepository
import com.relaysms.app.domain.ForwardingProcessor

class RelaySmsApp : Application() {

    lateinit var database: RelayDatabase
        private set

    lateinit var settingsDataStore: SettingsDataStore
        private set

    lateinit var smsRepository: SmsRepository
        private set

    lateinit var forwardingProcessor: ForwardingProcessor
        private set

    override fun onCreate() {
        super.onCreate()
        database = RelayDatabase.getInstance(this)
        settingsDataStore = SettingsDataStore(this)
        smsRepository = SmsRepository(this, database)
        forwardingProcessor = ForwardingProcessor(
            context = this,
            database = database,
            settings = settingsDataStore,
            smsRepository = smsRepository
        )
        createNotificationChannels()
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = getSystemService(NotificationManager::class.java)

            val messageChannel = NotificationChannel(
                CHANNEL_MESSAGES,
                getString(R.string.channel_messages_name),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = getString(R.string.channel_messages_desc)
            }

            val forwardingChannel = NotificationChannel(
                CHANNEL_FORWARDING,
                getString(R.string.channel_forwarding_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.channel_forwarding_desc)
            }

            manager.createNotificationChannels(listOf(messageChannel, forwardingChannel))
        }
    }

    companion object {
        const val CHANNEL_MESSAGES = "relay_incoming_messages"
        const val CHANNEL_FORWARDING = "relay_forwarding_status"
    }
}
