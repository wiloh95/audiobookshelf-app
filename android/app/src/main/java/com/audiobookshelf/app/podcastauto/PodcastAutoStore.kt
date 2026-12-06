package com.audiobookshelf.app.podcastauto

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-podcast "auto-download to phone" and "notify on new episode" settings (fork feature).
 * Kept in SharedPreferences so the background worker can read them without the web view.
 */
data class PodcastAutoSetting(
        val libraryItemId: String,
        var title: String,
        var autoDownload: Boolean,
        var notify: Boolean,
        /** Only episodes published after this time count as new (no backlog downloads). */
        var enabledAt: Long,
        val notifiedEpisodeIds: MutableSet<String> = mutableSetOf(),
        val downloadedEpisodeIds: MutableSet<String> = mutableSetOf(),
        /** Shown under the toggles so it is visible that the background check runs. */
        var lastCheckAt: Long = 0L,
        var lastResult: String = ""
) {
  val isActive get() = autoDownload || notify

  fun toJson(): JSONObject =
          JSONObject()
                  .put("libraryItemId", libraryItemId)
                  .put("title", title)
                  .put("autoDownload", autoDownload)
                  .put("notify", notify)
                  .put("enabledAt", enabledAt)
                  .put("notifiedEpisodeIds", JSONArray(notifiedEpisodeIds.toList()))
                  .put("downloadedEpisodeIds", JSONArray(downloadedEpisodeIds.toList()))
                  .put("lastCheckAt", lastCheckAt)
                  .put("lastResult", lastResult)

  companion object {
    fun fromJson(json: JSONObject): PodcastAutoSetting {
      fun set(key: String): MutableSet<String> {
        val arr = json.optJSONArray(key) ?: return mutableSetOf()
        return (0 until arr.length()).map { arr.getString(it) }.toMutableSet()
      }
      return PodcastAutoSetting(
              json.getString("libraryItemId"),
              json.optString("title"),
              json.optBoolean("autoDownload"),
              json.optBoolean("notify"),
              json.optLong("enabledAt", System.currentTimeMillis()),
              set("notifiedEpisodeIds"),
              set("downloadedEpisodeIds"),
              json.optLong("lastCheckAt", 0L),
              json.optString("lastResult", ""))
    }
  }
}

object PodcastAutoStore {
  private const val PREFS = "podcast_auto"
  private const val KEY = "settings"
  // Keep the remembered episode ids from growing forever
  private const val MAX_REMEMBERED_IDS = 200

  @Synchronized
  fun getAll(context: Context): MutableMap<String, PodcastAutoSetting> {
    val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableMapOf()
    return try {
      val obj = JSONObject(raw)
      obj.keys().asSequence().associateWith { PodcastAutoSetting.fromJson(obj.getJSONObject(it)) }.toMutableMap()
    } catch (e: Exception) {
      mutableMapOf()
    }
  }

  fun get(context: Context, libraryItemId: String): PodcastAutoSetting? = getAll(context)[libraryItemId]

  @Synchronized
  fun saveAll(context: Context, settings: Map<String, PodcastAutoSetting>) {
    val obj = JSONObject()
    settings.values.filter { it.isActive }.forEach { setting ->
      trim(setting.notifiedEpisodeIds)
      trim(setting.downloadedEpisodeIds)
      obj.put(setting.libraryItemId, setting.toJson())
    }
    context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(KEY, obj.toString()).apply()
  }

  /** Turns the toggles on or off for one podcast. Returns the saved setting. */
  @Synchronized
  fun update(context: Context, libraryItemId: String, title: String, autoDownload: Boolean, notify: Boolean): PodcastAutoSetting {
    val all = getAll(context)
    val existing = all[libraryItemId]
    val setting = if (existing == null || !existing.isActive) {
      PodcastAutoSetting(libraryItemId, title, autoDownload, notify, System.currentTimeMillis())
    } else {
      existing.also {
        it.title = title
        it.autoDownload = autoDownload
        it.notify = notify
      }
    }
    all[libraryItemId] = setting
    saveAll(context, all)
    return setting
  }

  fun hasActive(context: Context) = getAll(context).values.any { it.isActive }

  private fun trim(ids: MutableSet<String>) {
    if (ids.size <= MAX_REMEMBERED_IDS) return
    val keep = ids.toList().takeLast(MAX_REMEMBERED_IDS)
    ids.clear()
    ids.addAll(keep)
  }
}
