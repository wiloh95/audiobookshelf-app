package com.audiobookshelf.app.podcastauto

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.audiobookshelf.app.MainActivity
import com.audiobookshelf.app.R
import com.audiobookshelf.app.data.LibraryItem
import com.audiobookshelf.app.data.Podcast
import com.audiobookshelf.app.data.PodcastEpisode
import com.audiobookshelf.app.device.DeviceManager
import com.audiobookshelf.app.managers.DbManager
import com.audiobookshelf.app.plugins.AbsLogger
import com.audiobookshelf.app.server.ApiHandler
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Background check for podcasts with auto-download or notifications turned on (fork feature).
 * 1. Asks the server to check the podcast's RSS feed for new episodes (admin users only, errors ignored).
 * 2. Episodes published after the toggle was turned on are "new":
 *    - notify: one notification per podcast for episodes not notified before
 *    - auto-download: queued for the phone, only on an unmetered (Wi-Fi) network
 */
class PodcastAutoWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {

  override suspend fun doWork(): Result {
    val ctx = applicationContext
    val settings = PodcastAutoStore.getAll(ctx)
    if (settings.values.none { it.isActive }) return Result.success()

    DbManager.initialize(ctx)
    if (DeviceManager.serverConnectionConfig == null) {
      DeviceManager.serverConnectionConfig = DeviceManager.deviceData.getLastServerConnectionConfig()
    }
    if (DeviceManager.serverConnectionConfig == null) {
      AbsLogger.error(TAG, "No server connection saved, skipping")
      return Result.success()
    }

    val apiHandler = ApiHandler(ctx)
    val onWifi = isUnmetered(ctx)

    for (setting in settings.values.filter { it.isActive }) {
      setting.lastCheckAt = System.currentTimeMillis()
      try {
        // Fetching the item first also refreshes the access token if needed
        if (fetchItem(apiHandler, setting.libraryItemId) == null) {
          setting.lastResult = "Could not reach the server"
          continue
        }
        askServerToCheckFeed(setting.libraryItemId)
        val item = fetchItem(apiHandler, setting.libraryItemId) ?: continue
        val podcast = item.media as? Podcast ?: continue
        setting.title = podcast.metadata.title
        val newEpisodes = (podcast.episodes ?: emptyList<PodcastEpisode>())
                .filter { (it.publishedAt ?: 0L) > setting.enabledAt }
                .sortedBy { it.publishedAt ?: 0L }

        var queued = 0
        if (setting.notify) {
          val toNotify = newEpisodes.filter { it.id !in setting.notifiedEpisodeIds }
          if (toNotify.isNotEmpty()) {
            showNotification(ctx, setting, toNotify)
            setting.notifiedEpisodeIds.addAll(toNotify.map { it.id })
          }
        }

        if (setting.autoDownload && onWifi) {
          val localItem = DeviceManager.dbManager.getLocalLibraryItemByLId(item.id)
          val localEpisodeIds = (localItem?.media as? Podcast)?.episodes?.mapNotNull { it.serverEpisodeId }?.toSet() ?: emptySet()
          val queuedIds = DeviceManager.dbManager.getDownloadItems().map { it.id }.toSet()
          newEpisodes
                  .filter { it.id !in setting.downloadedEpisodeIds && it.id !in localEpisodeIds && "${item.id}-${it.id}" !in queuedIds }
                  .forEach { episode ->
                    val error = enqueue(ctx, item, episode)
                    // The download queue is saved, so even if the service could not start now it resumes when the app opens
                    if (error == null || error.startsWith("Unable to start")) {
                      setting.downloadedEpisodeIds.add(episode.id)
                      queued++
                      AbsLogger.info(TAG, "Auto-download queued: ${setting.title} / ${episode.title}${if (error != null) " ($error)" else ""}")
                    } else {
                      AbsLogger.error(TAG, "Auto-download failed for ${episode.title}: $error")
                    }
                  }
        }
        setting.lastResult = when {
          queued > 0 -> "Downloading $queued new episode${if (queued == 1) "" else "s"}"
          newEpisodes.isEmpty() -> "No new episodes"
          setting.autoDownload && !onWifi -> "${newEpisodes.size} new, waiting for Wi-Fi"
          else -> "${newEpisodes.size} new episode${if (newEpisodes.size == 1) "" else "s"}"
        }
        AbsLogger.info(TAG, "Checked ${setting.title}: ${setting.lastResult}")
      } catch (e: Exception) {
        setting.lastResult = "Check failed: ${e.message}"
        AbsLogger.error(TAG, "Check failed for ${setting.title}: ${e.message}")
      }
    }

    // Save the episode ids we handled, but keep any toggle changes made while we ran
    val latest = PodcastAutoStore.getAll(ctx)
    settings.values.forEach { handled ->
      latest[handled.libraryItemId]?.let {
        if (it.enabledAt == handled.enabledAt) {
          it.notifiedEpisodeIds.addAll(handled.notifiedEpisodeIds)
          it.downloadedEpisodeIds.addAll(handled.downloadedEpisodeIds)
          it.title = handled.title
          it.lastCheckAt = handled.lastCheckAt
          it.lastResult = handled.lastResult
        }
      }
    }
    PodcastAutoStore.saveAll(ctx, latest)
    // Android 12+ refuses to start the download foreground service from a plain background job,
    // so hand the start over to an expedited job (which is allowed to).
    if (settings.values.any { it.lastResult.startsWith("Downloading") }) PodcastDownloadKickWorker.start(ctx)
    return Result.success()
  }

  private suspend fun fetchItem(apiHandler: ApiHandler, libraryItemId: String): LibraryItem? =
          suspendCancellableCoroutine { cont ->
            apiHandler.getLibraryItemWithProgress(libraryItemId, null) { if (cont.isActive) cont.resume(it) }
          }

  private suspend fun enqueue(ctx: Context, item: LibraryItem, episode: PodcastEpisode): String? =
          suspendCancellableCoroutine { cont ->
            PodcastEpisodeDownloader.enqueue(ctx, item, episode) { if (cont.isActive) cont.resume(it) }
          }

  /** Server endpoint used by the web UI's "Check for new episodes". Downloads to the server in the background. */
  private fun askServerToCheckFeed(libraryItemId: String) {
    try {
      val request = Request.Builder()
              .url("${DeviceManager.serverAddress}/api/podcasts/$libraryItemId/checknew?limit=3")
              .addHeader("Authorization", "Bearer ${DeviceManager.token}")
              .build()
      httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) AbsLogger.info(TAG, "Server feed check returned ${response.code}")
      }
    } catch (e: Exception) {
      AbsLogger.info(TAG, "Server feed check failed: ${e.message}")
    }
  }

  private fun isUnmetered(ctx: Context): Boolean {
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
  }

  private fun showNotification(ctx: Context, setting: PodcastAutoSetting, episodes: List<PodcastEpisode>) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
      return
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = ctx.getSystemService(NotificationManager::class.java)
      manager.createNotificationChannel(NotificationChannel(CHANNEL_ID, "New podcast episodes", NotificationManager.IMPORTANCE_DEFAULT))
    }
    val intent = Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    val pendingIntent = PendingIntent.getActivity(ctx, setting.libraryItemId.hashCode(), intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    val latest = episodes.last()
    val text = if (episodes.size == 1) latest.title ?: "New episode" else "${episodes.size} new episodes, latest: ${latest.title}"
    val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.icon_monochrome)
            .setContentTitle(setting.title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pendingIntent)
            .setAutoCancel(true)
            .build()
    NotificationManagerCompat.from(ctx).notify(setting.libraryItemId.hashCode(), notification)
  }

  companion object {
    private const val TAG = "PodcastAutoWorker"
    private const val CHANNEL_ID = "podcast_new_episodes"
    private const val PERIODIC_WORK = "podcast-auto-check"
    private const val ONE_TIME_WORK = "podcast-auto-check-now"
    private const val CHECK_HOURS = 1L
    private val httpClient = OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build()

    private val constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Starts or stops the periodic check depending on whether any podcast has a toggle on. */
    fun schedule(context: Context) {
      val workManager = WorkManager.getInstance(context)
      if (PodcastAutoStore.hasActive(context)) {
        val request = PeriodicWorkRequestBuilder<PodcastAutoWorker>(CHECK_HOURS, TimeUnit.HOURS)
                .setConstraints(constraints)
                .build()
        workManager.enqueueUniquePeriodicWork(PERIODIC_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
      } else {
        workManager.cancelUniqueWork(PERIODIC_WORK)
      }
    }

    fun checkNow(context: Context) {
      val request = OneTimeWorkRequestBuilder<PodcastAutoWorker>().setConstraints(constraints).build()
      WorkManager.getInstance(context).enqueueUniqueWork(ONE_TIME_WORK, ExistingWorkPolicy.REPLACE, request)
    }
  }
}
