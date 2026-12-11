package com.audiobookshelf.app.podcastauto

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.Constraints
import com.audiobookshelf.app.R
import com.audiobookshelf.app.managers.DbManager
import com.audiobookshelf.app.plugins.AbsLogger
import com.audiobookshelf.app.services.DownloadServiceHost

/**
 * Starts the download foreground service for auto-downloaded episodes (fork feature).
 * Expedited work is exempt from Android 12+'s ban on starting foreground services from the background.
 */
class PodcastDownloadKickWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
  override suspend fun doWork(): Result {
    DbManager.initialize(applicationContext)
    val ok = DownloadServiceHost.kickFromBackground(applicationContext)
    AbsLogger.info(TAG, "Started download service from background: $ok")
    return Result.success()
  }

  override suspend fun getForegroundInfo(): ForegroundInfo {
    val ctx = applicationContext
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      ctx.getSystemService(NotificationManager::class.java)
              .createNotificationChannel(NotificationChannel("podcast_auto_start", "Podcast auto-download", NotificationManager.IMPORTANCE_LOW))
    }
    val notification = NotificationCompat.Builder(ctx, "podcast_auto_start")
            .setSmallIcon(R.drawable.icon)
            .setContentTitle("Starting podcast download")
            .setOngoing(true)
            .build()
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      ForegroundInfo(12, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
    } else {
      ForegroundInfo(12, notification)
    }
  }

  companion object {
    private const val TAG = "PodcastDownloadKick"
    fun start(context: Context) {
      val request = OneTimeWorkRequestBuilder<PodcastDownloadKickWorker>()
              .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
              .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
              .build()
      WorkManager.getInstance(context).enqueueUniqueWork("podcast-auto-download-kick", ExistingWorkPolicy.REPLACE, request)
    }
  }
}
