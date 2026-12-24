package com.relaysms.app.data.repository

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.provider.Telephony
import android.telephony.SmsManager
import android.telephony.SubscriptionManager
import com.relaysms.app.data.local.RelayDatabase
import com.relaysms.app.data.model.ConversationEntity
import com.relaysms.app.data.model.MessageDirection
import com.relaysms.app.data.model.MessageEntity
import com.relaysms.app.data.model.MessageStatus
import com.relaysms.app.receiver.SmsSentStatusReceiver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SimCardInfo(
    val subscriptionId: Int,
    val slotIndex: Int,
    val displayName: String,
    val carrierName: String
)

data class ContactSummary(
    val name: String,
    val phoneNumber: String
)

class SmsRepository(
    private val context: Context,
    private val database: RelayDatabase
) {

    @SuppressLint("MissingPermission")
    fun getActiveSims(): List<SimCardInfo> {
        return runCatching {
            val sm = context.getSystemService(SubscriptionManager::class.java)
            sm?.activeSubscriptionInfoList.orEmpty().map { info ->
                SimCardInfo(
                    subscriptionId = info.subscriptionId,
                    slotIndex = info.simSlotIndex,
                    displayName = info.displayName?.toString() ?: "SIM ${info.simSlotIndex + 1}",
                    carrierName = info.carrierName?.toString() ?: ""
                )
            }
        }.getOrDefault(emptyList())
    }

    fun resolveContactName(phoneNumber: String): String? {
        if (phoneNumber.isBlank()) return null
        return runCatching {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(phoneNumber)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { cursor ->
                if (cursor.moveToFirst()) cursor.getString(0) else null
            }
        }.getOrNull()
    }

    suspend fun queryContacts(filter: String): List<ContactSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val results = mutableListOf<ContactSummary>()
            val selection = if (filter.isNotBlank()) {
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ? OR ${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ?"
            } else null
            val args = if (filter.isNotBlank()) arrayOf("%$filter%", "%$filter%") else null

            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                selection,
                args,
                "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC"
            )?.use { cursor ->
                while (cursor.moveToNext() && results.size < 100) {
                    val name = cursor.getString(0) ?: continue
                    val number = cursor.getString(1) ?: continue
                    results += ContactSummary(name, number)
                }
            }
            results.distinctBy { it.phoneNumber.replace("\\s+".toRegex(), "") }
        }.getOrDefault(emptyList())
    }

    suspend fun recordIncomingSms(
        sender: String,
        body: String,
        timestamp: Long,
        subscriptionId: Int,
        simSlot: Int,
        persistToSystemProvider: Boolean
    ): MessageEntity = withContext(Dispatchers.IO) {
        val contactName = resolveContactName(sender)
        val telephonyId = if (persistToSystemProvider) {
            runCatching {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, sender)
                    put(Telephony.Sms.BODY, body)
                    put(Telephony.Sms.DATE, timestamp)
                    put(Telephony.Sms.READ, 0)
                    put(Telephony.Sms.SEEN, 0)
                }
                context.contentResolver.insert(Telephony.Sms.Inbox.CONTENT_URI, values)
                    ?.lastPathSegment?.toLongOrNull()
            }.getOrNull()
        } else null

        val entity = MessageEntity(
            address = sender,
            contactName = contactName,
            body = body,
            timestamp = timestamp,
            direction = MessageDirection.INCOMING,
            status = MessageStatus.RECEIVED,
            simSlot = simSlot,
            subscriptionId = subscriptionId,
            telephonyId = telephonyId,
            sequenceNumber = telephonyId?.let { "SMS-$it" }
        )

        val insertedId = database.messageDao().insert(entity)
        database.conversationDao().upsert(
            ConversationEntity(
                address = sender,
                contactName = contactName,
                lastMessagePreview = body.take(120),
                lastTimestamp = timestamp,
                unreadCount = 1,
                lastSimSlot = simSlot
            )
        )
        entity.copy(id = insertedId)
    }

    fun normalizeAddress(phone: String): String {
        return phone.trim().replace("[\\s()-]".toRegex(), "").lowercase()
    }

    suspend fun isConversationMonitored(address: String): Boolean = withContext(Dispatchers.IO) {
        val key = normalizeAddress(address)
        if (key.isEmpty()) return@withContext false
        // Default is strictly FALSE unless the user explicitly enabled monitoring.
        database.monitoredConversationDao().isEnabled(key) == true
    }

    suspend fun setConversationMonitoring(
        address: String,
        contactName: String?,
        enabled: Boolean
    ) = withContext(Dispatchers.IO) {
        val key = normalizeAddress(address)
        if (key.isEmpty()) return@withContext
        val resolvedName = contactName?.takeIf { it.isNotBlank() } ?: resolveContactName(address)
        database.monitoredConversationDao().upsert(
            com.relaysms.app.data.model.MonitoredConversationEntity(
                normalizedAddress = key,
                displayAddress = address.trim(),
                contactName = resolvedName,
                enabled = enabled,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    suspend fun sendSmsMessage(
        destination: String,
        body: String,
        subscriptionId: Int = -1
    ): Result<MessageEntity> = withContext(Dispatchers.IO) {
        val contactName = resolveContactName(destination)
        val now = System.currentTimeMillis()
        val msg = MessageEntity(
            address = destination,
            contactName = contactName,
            body = body,
            timestamp = now,
            direction = MessageDirection.OUTGOING,
            status = MessageStatus.SENDING,
            subscriptionId = subscriptionId
        )
        val messageId = database.messageDao().insert(msg)
        database.conversationDao().upsert(
            ConversationEntity(
                address = destination,
                contactName = contactName,
                lastMessagePreview = body.take(120),
                lastTimestamp = now,
                unreadCount = 0
            )
        )

        dispatchRawSms(
            destination = destination,
            body = body,
            subscriptionId = subscriptionId,
            action = SmsSentStatusReceiver.ACTION_SMS_SENT,
            extraId = messageId,
            extraKey = SmsSentStatusReceiver.EXTRA_MESSAGE_ID
        ).onSuccess {
            runCatching {
                val values = ContentValues().apply {
                    put(Telephony.Sms.ADDRESS, destination)
                    put(Telephony.Sms.BODY, body)
                    put(Telephony.Sms.DATE, now)
                    put(Telephony.Sms.READ, 1)
                }
                context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
            }
            Result.success(msg.copy(id = messageId, status = MessageStatus.SENT))
        }.onFailure { err ->
            database.messageDao().updateStatus(messageId, MessageStatus.FAILED)
            return@withContext Result.failure(err)
        }
        Result.success(msg.copy(id = messageId, status = MessageStatus.SENDING))
    }

    fun dispatchRawSms(
        destination: String,
        body: String,
        subscriptionId: Int,
        action: String,
        extraId: Long,
        extraKey: String
    ): Result<Unit> = runCatching {
        val smsManager = getSmsManager(subscriptionId)
        val parts = smsManager.divideMessage(body)
        val sentIntents = ArrayList<PendingIntent>(parts.size)
        val deliveredIntents = ArrayList<PendingIntent>(parts.size)

        parts.indices.forEach { index ->
            val sentIntent = Intent(action).apply {
                setPackage(context.packageName)
                putExtra(extraKey, extraId)
                putExtra(SmsSentStatusReceiver.EXTRA_PART_INDEX, index)
            }
            sentIntents.add(
                PendingIntent.getBroadcast(
                    context,
                    ((extraId * 100) + index).toInt(),
                    sentIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            if (action == SmsSentStatusReceiver.ACTION_SMS_SENT) {
                val deliveredIntent = Intent(SmsSentStatusReceiver.ACTION_SMS_DELIVERED).apply {
                    setPackage(context.packageName)
                    putExtra(extraKey, extraId)
                }
                deliveredIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        ((extraId * 100) + index + 50).toInt(),
                        deliveredIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                )
            }
        }

        if (parts.size > 1) {
            smsManager.sendMultipartTextMessage(
                destination,
                null,
                parts,
                sentIntents,
                deliveredIntents.takeIf { it.isNotEmpty() }
            )
        } else {
            smsManager.sendTextMessage(
                destination,
                null,
                body,
                sentIntents.firstOrNull(),
                deliveredIntents.firstOrNull()
            )
        }
    }

    private fun getSmsManager(subscriptionId: Int): SmsManager {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val base = context.getSystemService(SmsManager::class.java)
            if (subscriptionId > 0) base.createForSubscriptionId(subscriptionId) else base
        } else {
            @Suppress("DEPRECATION")
            if (subscriptionId > 0) SmsManager.getSmsManagerForSubscriptionId(subscriptionId)
            else SmsManager.getDefault()
        }
    }
}
