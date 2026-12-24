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

    suspend fun syncExistingSmsFromSystem(
        pageSize: Int = 200,
        maxMessages: Int = 2500,
        onProgress: (imported: Int) -> Unit = {}
    ): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val contactCache = HashMap<String, String?>()
            val touchedAddresses = LinkedHashSet<String>()
            var importedCount = 0
            var offset = 0

            val projection = arrayOf(
                Telephony.Sms._ID,
                Telephony.Sms.ADDRESS,
                Telephony.Sms.BODY,
                Telephony.Sms.DATE,
                Telephony.Sms.TYPE,
                Telephony.Sms.STATUS,
                Telephony.Sms.SUBSCRIPTION_ID
            )

            while (offset < maxMessages) {
                val uri = Telephony.Sms.CONTENT_URI
                val sortOrder = "${Telephony.Sms.DATE} DESC LIMIT $pageSize OFFSET $offset"
                var rowsInPage = 0

                context.contentResolver.query(uri, projection, null, null, sortOrder)?.use { cursor ->
                    val idIdx = cursor.getColumnIndex(Telephony.Sms._ID)
                    val addrIdx = cursor.getColumnIndex(Telephony.Sms.ADDRESS)
                    val bodyIdx = cursor.getColumnIndex(Telephony.Sms.BODY)
                    val dateIdx = cursor.getColumnIndex(Telephony.Sms.DATE)
                    val typeIdx = cursor.getColumnIndex(Telephony.Sms.TYPE)
                    val statusIdx = cursor.getColumnIndex(Telephony.Sms.STATUS)
                    val subIdx = cursor.getColumnIndex(Telephony.Sms.SUBSCRIPTION_ID)

                    val activeSims = getActiveSims().associateBy { it.subscriptionId }

                    while (cursor.moveToNext()) {
                        rowsInPage++
                        val telephonyId = if (idIdx >= 0) cursor.getLong(idIdx) else -1L
                        val address = if (addrIdx >= 0) cursor.getString(addrIdx).orEmpty().trim() else ""
                        if (address.isEmpty()) continue

                        if (telephonyId > 0 && database.messageDao().countByTelephonyId(telephonyId) > 0) {
                            continue
                        }

                        val body = if (bodyIdx >= 0) cursor.getString(bodyIdx).orEmpty() else ""
                        val timestamp = if (dateIdx >= 0) cursor.getLong(dateIdx) else 0L
                        val type = if (typeIdx >= 0) cursor.getInt(typeIdx) else Telephony.Sms.MESSAGE_TYPE_INBOX
                        val sysStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else Telephony.Sms.STATUS_NONE
                        val subId = if (subIdx >= 0) cursor.getInt(subIdx) else -1

                        val direction = if (type == Telephony.Sms.MESSAGE_TYPE_INBOX) {
                            MessageDirection.INCOMING
                        } else {
                            MessageDirection.OUTGOING
                        }

                        if (database.messageDao().countComposite(address, timestamp, body, direction) > 0) {
                            continue
                        }

                        val status = when (type) {
                            Telephony.Sms.MESSAGE_TYPE_INBOX -> MessageStatus.RECEIVED
                            Telephony.Sms.MESSAGE_TYPE_FAILED -> MessageStatus.FAILED
                            Telephony.Sms.MESSAGE_TYPE_OUTBOX, Telephony.Sms.MESSAGE_TYPE_QUEUED -> MessageStatus.SENDING
                            else -> if (sysStatus == Telephony.Sms.STATUS_COMPLETE) MessageStatus.DELIVERED else MessageStatus.SENT
                        }

                        val contactName = contactCache.getOrPut(normalizeAddress(address)) {
                            resolveContactName(address)
                        }
                        val simSlot = activeSims[subId]?.slotIndex ?: -1

                        database.messageDao().insert(
                            MessageEntity(
                                address = address,
                                contactName = contactName,
                                body = body,
                                timestamp = timestamp,
                                direction = direction,
                                status = status,
                                simSlot = simSlot,
                                subscriptionId = subId,
                                telephonyId = telephonyId.takeIf { it > 0 },
                                sequenceNumber = telephonyId.takeIf { it > 0 }?.let { "SMS-$it" },
                                statusUpdatedAt = timestamp
                            )
                        )
                        touchedAddresses.add(address)
                        importedCount++
                    }
                } ?: break

                onProgress(importedCount)
                if (rowsInPage < pageSize) break
                offset += pageSize
            }

            touchedAddresses.forEach { addr ->
                refreshConversationSummary(addr)
            }
            importedCount
        }
    }

    suspend fun refreshConversationSummary(address: String) = withContext(Dispatchers.IO) {
        val latest = database.messageDao().getLatestForAddress(address)
        if (latest == null) {
            database.conversationDao().deleteByAddress(address)
        } else {
            val contactName = latest.contactName ?: resolveContactName(address)
            database.conversationDao().upsert(
                ConversationEntity(
                    address = address,
                    contactName = contactName,
                    lastMessagePreview = latest.body.take(120),
                    lastTimestamp = latest.timestamp,
                    unreadCount = 0,
                    lastSimSlot = latest.simSlot
                )
            )
        }
    }

    suspend fun sendSmsMessage(
        destination: String,
        body: String,
        subscriptionId: Int = -1
    ): Result<MessageEntity> = withContext(Dispatchers.IO) {
        val activeSims = getActiveSims()
        val resolvedSubId = when {
            subscriptionId > 0 && activeSims.any { it.subscriptionId == subscriptionId } -> subscriptionId
            else -> SubscriptionManager.getDefaultSmsSubscriptionId().takeIf { it > 0 }
                ?: activeSims.firstOrNull()?.subscriptionId
                ?: -1
        }
        val resolvedSlot = activeSims.firstOrNull { it.subscriptionId == resolvedSubId }?.slotIndex ?: -1
        val contactName = resolveContactName(destination)
        val now = System.currentTimeMillis()
        val smsManager = getSmsManager(resolvedSubId)
        val partCount = runCatching { smsManager.divideMessage(body).size.coerceAtLeast(1) }.getOrDefault(1)

        val msg = MessageEntity(
            address = destination,
            contactName = contactName,
            body = body,
            timestamp = now,
            direction = MessageDirection.OUTGOING,
            status = MessageStatus.SENDING,
            simSlot = resolvedSlot,
            subscriptionId = resolvedSubId,
            expectedParts = partCount,
            sentParts = 0,
            deliveredParts = 0,
            statusUpdatedAt = now
        )
        val messageId = database.messageDao().insert(msg)
        database.conversationDao().upsert(
            ConversationEntity(
                address = destination,
                contactName = contactName,
                lastMessagePreview = body.take(120),
                lastTimestamp = now,
                unreadCount = 0,
                lastSimSlot = resolvedSlot
            )
        )

        // Dispatch is strictly separated from Telephony provider writes so a provider
        // permission/insert warning never falsely marks a sent SMS as FAILED.
        val dispatchResult = dispatchRawSms(
            destination = destination,
            body = body,
            subscriptionId = resolvedSubId,
            action = SmsSentStatusReceiver.ACTION_SMS_SENT,
            extraId = messageId,
            extraKey = SmsSentStatusReceiver.EXTRA_MESSAGE_ID
        )

        if (dispatchResult.isFailure) {
            val errMsg = dispatchResult.exceptionOrNull()?.message ?: "Unable to submit SMS to carrier"
            database.messageDao().updateStatusWithDetail(
                id = messageId,
                status = MessageStatus.FAILED,
                detail = errMsg
            )
            return@withContext Result.failure(dispatchResult.exceptionOrNull() ?: IllegalStateException(errMsg))
        }

        // Write to system Sent provider on a best-effort basis after successful queue.
        val telephonyId = runCatching {
            val values = ContentValues().apply {
                put(Telephony.Sms.ADDRESS, destination)
                put(Telephony.Sms.BODY, body)
                put(Telephony.Sms.DATE, now)
                put(Telephony.Sms.READ, 1)
                put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX)
            }
            context.contentResolver.insert(Telephony.Sms.Sent.CONTENT_URI, values)
                ?.lastPathSegment?.toLongOrNull()
        }.getOrNull()

        val updated = msg.copy(
            id = messageId,
            telephonyId = telephonyId,
            sequenceNumber = telephonyId?.let { "SMS-$it" },
            status = MessageStatus.SENDING
        )
        if (telephonyId != null) {
            database.messageDao().update(updated)
        }
        Result.success(updated)
    }

    fun dispatchRawSms(
        destination: String,
        body: String,
        subscriptionId: Int,
        action: String,
        extraId: Long,
        extraKey: String
    ): Result<Int> = runCatching {
        val smsManager = getSmsManager(subscriptionId)
        val parts = smsManager.divideMessage(body)
        val totalParts = parts.size.coerceAtLeast(1)
        val sentIntents = ArrayList<PendingIntent>(totalParts)
        val deliveredIntents = ArrayList<PendingIntent>(totalParts)
        val nonce = System.currentTimeMillis() and 0xFFFFL

        parts.indices.forEach { index ->
            val sentReqCode = (((action.hashCode() and 0x7F) shl 20) xor ((extraId.toInt() and 0x3FFF) shl 6) xor (index and 0x3F))
            val sentIntent = Intent(action).apply {
                setPackage(context.packageName)
                putExtra(extraKey, extraId)
                putExtra(SmsSentStatusReceiver.EXTRA_PART_INDEX, index)
                putExtra(SmsSentStatusReceiver.EXTRA_TOTAL_PARTS, totalParts)
                putExtra(SmsSentStatusReceiver.EXTRA_SUBSCRIPTION_ID, subscriptionId)
                putExtra(SmsSentStatusReceiver.EXTRA_ATTEMPT_NONCE, nonce)
            }
            sentIntents.add(
                PendingIntent.getBroadcast(
                    context,
                    sentReqCode,
                    sentIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            if (action == SmsSentStatusReceiver.ACTION_SMS_SENT) {
                val delReqCode = sentReqCode xor 0x40000000
                val deliveredIntent = Intent(SmsSentStatusReceiver.ACTION_SMS_DELIVERED).apply {
                    setPackage(context.packageName)
                    putExtra(extraKey, extraId)
                    putExtra(SmsSentStatusReceiver.EXTRA_PART_INDEX, index)
                    putExtra(SmsSentStatusReceiver.EXTRA_TOTAL_PARTS, totalParts)
                    putExtra(SmsSentStatusReceiver.EXTRA_SUBSCRIPTION_ID, subscriptionId)
                    putExtra(SmsSentStatusReceiver.EXTRA_ATTEMPT_NONCE, nonce)
                }
                deliveredIntents.add(
                    PendingIntent.getBroadcast(
                        context,
                        delReqCode,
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
        totalParts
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
