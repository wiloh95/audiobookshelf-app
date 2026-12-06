package com.audiobookshelf.app.podcastauto

import com.audiobookshelf.app.plugins.AbsLogger
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin

/** Web view bridge for the per-podcast auto-download / notify toggles (fork feature). */
@CapacitorPlugin(name = "AbsPodcastAuto")
class AbsPodcastAuto : Plugin() {
  private val TAG = "AbsPodcastAuto"

  override fun load() {
    // Make sure the periodic check is scheduled after app updates
    try {
      PodcastAutoWorker.schedule(context)
    } catch (e: Exception) {
      AbsLogger.error(TAG, "Could not schedule the podcast check: ${e.message}")
    }
  }

  private fun toJs(setting: PodcastAutoSetting?): JSObject =
          JSObject()
                  .put("autoDownload", setting?.autoDownload ?: false)
                  .put("notify", setting?.notify ?: false)
                  .put("lastCheckAt", setting?.lastCheckAt ?: 0L)
                  .put("lastResult", setting?.lastResult ?: "")

  @PluginMethod
  fun getSetting(call: PluginCall) {
    val libraryItemId = call.getString("libraryItemId") ?: return call.reject("libraryItemId required")
    call.resolve(toJs(PodcastAutoStore.get(context, libraryItemId)))
  }

  @PluginMethod
  fun setSetting(call: PluginCall) {
    val libraryItemId = call.getString("libraryItemId") ?: return call.reject("libraryItemId required")
    val setting = PodcastAutoStore.update(
            context,
            libraryItemId,
            call.getString("title") ?: "",
            call.getBoolean("autoDownload") ?: false,
            call.getBoolean("notify") ?: false)
    AbsLogger.info(TAG, "Podcast ${setting.title}: auto-download=${setting.autoDownload}, notify=${setting.notify}")
    try {
      PodcastAutoWorker.schedule(context)
      // Run a check straight away so the status line shows that it works
      if (setting.isActive) PodcastAutoWorker.checkNow(context)
    } catch (e: Exception) {
      AbsLogger.error(TAG, "Could not schedule the podcast check: ${e.message}")
      return call.reject("Could not schedule the background check: ${e.message}")
    }
    call.resolve(toJs(setting))
  }

  @PluginMethod
  fun checkNow(call: PluginCall) {
    PodcastAutoWorker.checkNow(context)
    call.resolve()
  }
}
