package dev.airflix.nativeapp

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ForegroundInfo
import androidx.work.WorkerParameters
import kotlinx.coroutines.*

internal class NativeDownloadWorker(
    context: Context,
    parameters: WorkerParameters,
) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val id = inputData.getString(NativeDownloadRepository.INPUT_ID) ?: return Result.failure()
        val repository = NativeDownloadRepository(applicationContext)
        val initial = repository.record(id) ?: return Result.success()
        if (initial.status in setOf(NativeDownloadStatus.PAUSED, NativeDownloadStatus.CANCELED)) return Result.success()
        return try {
            setForeground(createForegroundInfo(initial))
            coroutineScope {
                val notifications = launch(Dispatchers.IO) {
                    var previous = initial.transferText
                    while (true) {
                        delay(750)
                        val record = repository.record(id) ?: break
                        if (record.status == NativeDownloadStatus.DOWNLOADING && record.transferText != previous) {
                            setForeground(createForegroundInfo(record))
                            previous = record.transferText
                        }
                    }
                }
                try {
                    withContext(Dispatchers.IO) { repository.execute(id) }
                } finally {
                    notifications.cancelAndJoin()
                }
            }
            Result.success()
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            if (runAttemptCount < MAX_RETRIES) {
                repository.markRetry(id, failure.localizedMessage.orEmpty())
                Result.retry()
            } else {
                repository.fail(id, failure.localizedMessage ?: "Download failed.")
                Result.failure()
            }
        }
    }

    private fun createForegroundInfo(record: NativeDownloadRecord): ForegroundInfo {
        val channelId = "airflix-downloads"
        val manager = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(NotificationChannel(channelId, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val notification: Notification = NotificationCompat.Builder(applicationContext, channelId)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(record.title)
            .setContentText(record.transferText)
            .setProgress(100, record.percent ?: 0, record.percent == null)
            .setOnlyAlertOnce(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .build()
        val notificationId = id.hashCode() and Int.MAX_VALUE
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(notificationId, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(notificationId, notification)
        }
    }

    companion object {
        private const val MAX_RETRIES = 4
    }
}

