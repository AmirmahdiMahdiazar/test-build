package com.relaysms.app.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.relaysms.app.RelaySmsApp
import java.util.concurrent.TimeUnit

class SmsForwardingWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as RelaySmsApp
        val messageId = inputData.getLong(KEY_MESSAGE_ID, -1L)
        val retryLogId = inputData.getLong(KEY_RETRY_LOG_ID, -1L)

        return try {
            if (messageId > 0) {
                val msg = app.database.messageDao().getById(messageId) ?: return Result.success()
                app.forwardingProcessor.processIncomingMessage(msg)
                Result.success()
            } else if (retryLogId > 0) {
                val log = app.database.forwardingLogDao().getById(retryLogId) ?: return Result.success()
                app.database.forwardingLogDao().update(
                    log.copy(attemptCount = log.attemptCount + 1, updatedAt = System.currentTimeMillis())
                )
                val ok = app.forwardingProcessor.dispatchForwardLog(retryLogId)
                if (ok) Result.success() else Result.retry()
            } else {
                Result.success()
            }
        } catch (_: Exception) {
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val KEY_MESSAGE_ID = "message_id"
        private const val KEY_RETRY_LOG_ID = "retry_log_id"

        fun enqueueForMessage(context: Context, messageId: Long) {
            val req = OneTimeWorkRequestBuilder<SmsForwardingWorker>()
                .setInputData(workDataOf(KEY_MESSAGE_ID to messageId))
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }

        fun enqueueRetry(context: Context, logId: Long) {
            val req = OneTimeWorkRequestBuilder<SmsForwardingWorker>()
                .setInputData(workDataOf(KEY_RETRY_LOG_ID to logId))
                .setInitialDelay(30, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}
