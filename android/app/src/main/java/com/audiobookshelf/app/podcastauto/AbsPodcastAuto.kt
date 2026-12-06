package com.audiobookshelf.app.podcastauto

import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin

/** Web view bridge for the per-podcast auto-download / notify toggles (fork feature). */
@CapacitorPlugin(name = "AbsPodcastAuto")
class AbsPodcastAuto : Plugin() {

  override fun load() {
    // Make sure the periodic check survives app updates and reinstalls of the schedule
    PodcastAutoWorker.schedule(context)
  }

  @PluginMethod
  fun getSetting(call: PluginCall) {
    val libraryItemId = call.getString("libraryItemId") ?: return call.reject("libraryItemId required")
    val setting = PodcastAutoStore.get(context, libraryItemId)
    call.resolve(JSObject()
            .put("autoDownload", setting?.autoDownload ?: false)
            .put("notify", setting?.notify ?: false))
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
    PodcastAutoWorker.schedule(context)
    call.resolve(JSObject().put("autoDownload", setting.autoDownload).put("notify", setting.notify))
  }

  @PluginMethod
  fun checkNow(call: PluginCall) {
    PodcastAutoWorker.checkNow(context)
    call.resolve()
  }
}
