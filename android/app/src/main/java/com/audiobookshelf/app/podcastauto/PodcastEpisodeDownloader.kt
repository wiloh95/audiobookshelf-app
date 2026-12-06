package com.audiobookshelf.app.podcastauto

import android.content.Context
import com.audiobookshelf.app.data.LibraryItem
import com.audiobookshelf.app.data.LocalFolder
import com.audiobookshelf.app.data.PodcastEpisode
import com.audiobookshelf.app.device.DeviceManager
import com.audiobookshelf.app.models.DownloadItem
import com.audiobookshelf.app.models.DownloadItemPart
import com.audiobookshelf.app.services.DownloadServiceHost
import java.io.File

/**
 * Queues a podcast episode download from outside the web view (fork feature).
 * Mirrors the podcast branch of AbsDownloader.startLibraryItemDownload, always to internal app storage.
 * Keep in step with that function when rebasing on upstream.
 */
object PodcastEpisodeDownloader {
  fun enqueue(context: Context, libraryItem: LibraryItem, episode: PodcastEpisode, callback: (String?) -> Unit) {
    val localFolderId = "internal-podcast"
    var localFolder = DeviceManager.dbManager.getLocalFolder(localFolderId)
    if (localFolder == null) {
      localFolder = LocalFolder(localFolderId, "Internal App Storage", "", "", "", "internal", "podcast")
      DeviceManager.dbManager.saveLocalFolder(localFolder)
    }

    val filesDir = context.applicationContext.filesDir
    val itemFolderPath = "$filesDir/downloads/${libraryItem.id}"
    val tempFolderPath = "$filesDir/download-staging/${libraryItem.id}"
    val podcastTitle = cleanStringForFileSystem(libraryItem.media.metadata.title)

    val audioTrack = episode.audioTrack
    val audioFileIno = episode.audioFile?.ino
    if (audioTrack == null || audioFileIno == null) {
      callback("Episode has no audio file")
      return
    }

    val downloadItem = DownloadItem(
            "${libraryItem.id}-${episode.id}", libraryItem.id, episode.id, libraryItem.userMediaProgress,
            DeviceManager.serverConnectionConfig?.id ?: "", DeviceManager.serverAddress, DeviceManager.serverUserId,
            libraryItem.mediaType, itemFolderPath, localFolder, podcastTitle, podcastTitle, libraryItem.media, mutableListOf())

    val filename = getFilenameFromRelPath(audioTrack.relPath)
    downloadItem.downloadItemParts.add(
            DownloadItemPart.make(downloadItem.id, filename, audioTrack.metadata?.size ?: 0,
                    File("$tempFolderPath/$filename.part"), File("$itemFolderPath/$filename"), podcastTitle,
                    "/api/items/${libraryItem.id}/file/$audioFileIno/download", localFolder, null, audioTrack, episode))

    if (libraryItem.media.coverPath?.isNotEmpty() == true) {
      val coverFile = libraryItem.libraryFiles?.find { it.metadata.path == libraryItem.media.coverPath }
      downloadItem.downloadItemParts.add(
              DownloadItemPart.make(downloadItem.id, "cover.jpg", coverFile?.metadata?.size ?: 0,
                      File("$tempFolderPath/cover.jpg.part"), File("$itemFolderPath/cover.jpg"), podcastTitle,
                      "/api/items/${libraryItem.id}/cover", localFolder, null, null, null))
    }

    DownloadServiceHost.enqueue(context, downloadItem, callback)
  }

  private fun getFilenameFromRelPath(relPath: String): String {
    val cleaned = cleanStringForFileSystem(relPath.replace("\\", "_").replace("/", "_"))
    return if (cleaned.startsWith("_")) cleaned.substring(1) else cleaned
  }

  private fun cleanStringForFileSystem(str: String): String {
    var newTitle = str.replace(":", " -")
    listOf("?", "\"", "*", "|", "/", "\\", "<", ">").forEach { newTitle = newTitle.replace(it, "") }
    return newTitle
  }
}
