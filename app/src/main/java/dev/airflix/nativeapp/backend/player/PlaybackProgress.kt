package dev.airflix.nativeapp

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.conflate
import org.json.JSONObject

internal data class SavedPlaybackProgress(
    val positionMs: Long,
    val durationMs: Long,
    val updatedAt: Long,
    val completed: Boolean,
)

internal sealed interface ResumeMedia {
    val title: String
    val artwork: String

    data class Provider(
        val item: ProviderContentRef,
        val episodeTitle: String,
        val link: String,
        val type: String,
        val group: String,
        val directType: String?,
    ) : ResumeMedia {
        override val title get() = item.title
        override val artwork get() = item.image
    }

    data class Local(override val title: String, override val artwork: String, val uri: String) : ResumeMedia
}

internal data class ContinueWatchingEntry(
    val resumeKey: String,
    val media: ResumeMedia,
    val progress: SavedPlaybackProgress,
)

internal data class ContinueWatchingState(val enabled: Boolean, val items: List<ContinueWatchingEntry>)

/** Persistent resume position for an episode or movie identity. */
internal class PlaybackProgress(context: Context) {
    private val preferences = context.applicationContext.getSharedPreferences("playback-progress", Context.MODE_PRIVATE)
    private val enabled get() = preferences.getBoolean(ENABLED_KEY, true)

    fun get(resumeKey: String): SavedPlaybackProgress? = synchronized(lock) {
        if (enabled) savedRecord(resumeKey)?.progress() else null
    }

    fun save(resumeKey: String, positionMs: Long, durationMs: Long, media: ResumeMedia? = null) = synchronized(lock) {
        if (!enabled || resumeKey.isBlank() || positionMs <= 0 || durationMs <= 0) return@synchronized
        val position = positionMs.coerceAtLeast(0)
        val duration = durationMs.coerceAtLeast(0)
        if (position >= duration - minOf(10_000L, duration / 10)) {
            preferences.edit().remove(resumeKey).apply()
        } else {
            val previous = savedRecord(resumeKey)
            val identity = media?.toJson() ?: previous?.optJSONObject("media")
            if (previous != null && previous.optLong("positionMs") == position &&
                previous.optLong("durationMs") == duration &&
                previous.optJSONObject("media")?.toString() == identity?.toString()) return@synchronized
            preferences.edit().putString(
                resumeKey,
                JSONObject()
                    .put("positionMs", position)
                    .put("durationMs", duration)
                    .put("updatedAt", System.currentTimeMillis())
                    .put("completed", false)
                    .put("media", identity)
                    .toString(),
            ).apply()
        }
    }

    fun remove(resumeKey: String) = synchronized(lock) {
        preferences.edit().remove(resumeKey).apply()
    }

    fun setEnabled(show: Boolean) = synchronized(lock) {
        val edit = preferences.edit()
        if (!show) edit.clear()
        edit.putBoolean(ENABLED_KEY, show).apply()
    }

    fun snapshot(): ContinueWatchingState = synchronized(lock) {
        if (!enabled) return@synchronized ContinueWatchingState(false, emptyList())
        val items = preferences.all.mapNotNull { (key, value) ->
            val record = (value as? String)?.let { runCatching { JSONObject(it) }.getOrNull() } ?: return@mapNotNull null
            val media = record.optJSONObject("media")?.resumeMedia() ?: return@mapNotNull null
            val progress = record.progress()
            if (progress.completed || progress.positionMs < 1000L) return@mapNotNull null
            ContinueWatchingEntry(key, media, progress)
        }.sortedByDescending { it.progress.updatedAt }.take(30)
        ContinueWatchingState(true, items)
    }

    fun observe() = callbackFlow {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> trySend(snapshot()) }
        preferences.registerOnSharedPreferenceChangeListener(listener)
        trySend(snapshot())
        awaitClose { preferences.unregisterOnSharedPreferenceChangeListener(listener) }
    }.conflate()

    private fun savedRecord(key: String) =
        preferences.getString(key, null)?.let { runCatching { JSONObject(it) }.getOrNull() }

    private companion object {
        private val lock = Any()
        private const val ENABLED_KEY = "__show_continue_watching"
    }
}

private fun JSONObject.progress() = SavedPlaybackProgress(
    positionMs = optLong("positionMs").coerceAtLeast(0),
    durationMs = optLong("durationMs").coerceAtLeast(0),
    updatedAt = optLong("updatedAt").coerceAtLeast(0),
    completed = optBoolean("completed"),
)

private fun ResumeMedia.toJson(): JSONObject = when (this) {
    is ResumeMedia.Local -> JSONObject().put("title", title).put("artwork", artwork).put("uri", uri)
    is ResumeMedia.Provider -> JSONObject()
        .put("item", ProviderContentRef(item.provider, mapOf("title" to title, "image" to artwork, "link" to item.link)).toJson())
        .put("episodeTitle", episodeTitle)
        .put("link", link)
        .put("type", type)
        .put("group", group)
        .put("directType", directType)
}

private fun JSONObject.resumeMedia(): ResumeMedia? {
    val providerItem = optJSONObject("item")?.toContentRef()
    if (providerItem != null) {
        val link = optString("link").takeIf(String::isNotBlank) ?: return null
        return ResumeMedia.Provider(
            providerItem, optString("episodeTitle").ifBlank { providerItem.title },
            link, optString("type"), optString("group"),
            if (isNull("directType")) null else optString("directType"),
        )
    }
    val uri = optString("uri").takeIf(String::isNotBlank) ?: return null
    return ResumeMedia.Local(optString("title"), optString("artwork"), uri)
}
