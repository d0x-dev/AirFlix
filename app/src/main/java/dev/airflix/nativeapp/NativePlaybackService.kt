package dev.airflix.nativeapp

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.app.TaskStackBuilder
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import org.json.JSONArray
import org.json.JSONObject

/** Owns the player and media session so playback continues outside the UI. */
class NativePlaybackService : MediaSessionService() {
    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    override fun onCreate() {
        super.onCreate()
        player = ExoPlayer.Builder(this).build()
        val sessionActivity = TaskStackBuilder.create(this)
            .addNextIntentWithParentStack(Intent(this, MainActivity::class.java))
            .getPendingIntent(0, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        mediaSession = MediaSession.Builder(this, player!!)
            .setSessionActivity(sessionActivity!!)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            player?.stop()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_PLAY) {
            player?.let { activePlayer ->
                val mediaItem = buildMediaItem(intent)
                val currentUrl = activePlayer.currentMediaItem?.localConfiguration?.uri?.toString()
                if (currentUrl != intent.getStringExtra(EXTRA_URL)) {
                    val headers = runCatching {
                        JSONObject(intent.getStringExtra(EXTRA_HEADERS).orEmpty()).let { json ->
                            buildMap { json.keys().forEach { key -> put(key, json.optString(key)) } }
                        }
                    }.getOrDefault(emptyMap())
                    val httpFactory = DefaultHttpDataSource.Factory()
                        .setUserAgent(MOBILE_USER_AGENT)
                        .setAllowCrossProtocolRedirects(true)
                        .setDefaultRequestProperties(headers)
                    val dataSourceFactory = DefaultDataSource.Factory(this, httpFactory)
                    val mediaSource = DefaultMediaSourceFactory(dataSourceFactory).createMediaSource(mediaItem)
                    activePlayer.setMediaSource(mediaSource)
                    activePlayer.prepare()
                    val resume = intent.getLongExtra(EXTRA_POSITION_MS, 0L).coerceAtLeast(0)
                    if (resume > 0) activePlayer.seekTo(resume)
                }
                activePlayer.playWhenReady = true
                activePlayer.play()
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = mediaSession

    override fun onTaskRemoved(rootIntent: Intent?) {
        val activePlayer = player
        if (activePlayer == null || !activePlayer.isPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        player?.release()
        mediaSession?.release()
        mediaSession = null
        player = null
        super.onDestroy()
    }

    private fun buildMediaItem(intent: Intent): MediaItem {
        val url = intent.getStringExtra(EXTRA_URL).orEmpty()
        val type = intent.getStringExtra(EXTRA_TYPE).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty()
        val subtitles = parseSubtitles(intent.getStringExtra(EXTRA_SUBTITLES).orEmpty())
        val builder = MediaItem.Builder()
            .setUri(url)
            .setMediaId(intent.getStringExtra(EXTRA_RESUME_KEY).orEmpty())
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setDisplayTitle(title)
                    .build(),
            )
        val uri = Uri.parse(url)
        if (type.equals("hls", true) || type.equals("m3u8", true) || uri.lastPathSegment.orEmpty().substringBefore('?').endsWith(".m3u8", true)) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        if (subtitles.isNotEmpty()) builder.setSubtitleConfigurations(subtitles)
        return builder.build()
    }

    private fun parseSubtitles(encoded: String): List<MediaItem.SubtitleConfiguration> {
        if (encoded.isBlank()) return emptyList()
        val rows = runCatching { JSONArray(encoded) }.getOrNull() ?: return emptyList()
        return (0 until rows.length()).mapNotNull { index ->
            val item = rows.optJSONObject(index) ?: return@mapNotNull null
            val uri = item.optString("url")
            if (uri.isBlank()) return@mapNotNull null
            MediaItem.SubtitleConfiguration.Builder(Uri.parse(uri))
                .setMimeType(item.optString("mimeType").ifBlank { MimeTypes.TEXT_VTT })
                .setLanguage(item.optString("language"))
                .setLabel(item.optString("title"))
                .build()
        }
    }

    companion object {
        const val ACTION_PLAY = "dev.airflix.nativeapp.action.PLAY"
        const val ACTION_STOP = "dev.airflix.nativeapp.action.STOP"
        const val EXTRA_URL = "player.url"
        const val EXTRA_TITLE = "player.title"
        const val EXTRA_RESUME_KEY = "player.resumeKey"
        const val EXTRA_TYPE = "player.type"
        const val EXTRA_HEADERS = "player.headers"
        const val EXTRA_SUBTITLES = "player.subtitles"
        const val EXTRA_POSITION_MS = "player.positionMs"
        private const val MOBILE_USER_AGENT = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36"

        internal fun play(context: Context, source: Source, positionMs: Long = 0L) {
            val intent = Intent(context, NativePlaybackService::class.java)
                .setAction(ACTION_PLAY)
                .putExtra(EXTRA_URL, source.url)
                .putExtra(EXTRA_TITLE, source.mediaTitle.ifBlank { source.label })
                .putExtra(EXTRA_RESUME_KEY, source.resumeKey)
                .putExtra(EXTRA_TYPE, source.type)
                .putExtra(EXTRA_POSITION_MS, positionMs)
                .putExtra(EXTRA_HEADERS, JSONObject(source.headers).toString())
                .putExtra(EXTRA_SUBTITLES, JSONArray().apply {
                    source.subtitles.forEach { subtitle ->
                        put(
                            JSONObject()
                                .put("title", subtitle.title)
                                .put("language", subtitle.language)
                                .put("mimeType", subtitle.mimeType)
                                .put("url", subtitle.url),
                        )
                    }
                }.toString())
            androidx.core.content.ContextCompat.startForegroundService(context, intent)
        }

        fun stop(context: Context) {
            context.startService(Intent(context, NativePlaybackService::class.java).setAction(ACTION_STOP))
        }
    }
}
