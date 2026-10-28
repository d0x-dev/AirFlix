package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.PixelCopy
import android.view.TextureView
import android.view.LayoutInflater
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.airflix.nativeapp.R
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.PlaybackParameters
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView

/** Native stream playback with provider-supplied request headers. */
@Composable
internal fun NativeStreamPlayer(
    url: String,
    headers: Map<String, String> = emptyMap(),
    subtitles: List<dev.airflix.nativeapp.SourceSubtitle> = emptyList(),
    streamType: String = "",
    externalPlayer: Player? = null,
    startPositionMs: Long = 0,
    onReleasePosition: (Long, Long) -> Unit = { _, _ -> },
    playbackSpeed: Float = 1f,
    resizeMode: Int = AspectRatioFrameLayout.RESIZE_MODE_FIT,
    subtitleFontSizeSp: Float = 20f,
    subtitleOpacity: Float = 1f,
    subtitleBottomPadding: Float = 0.05f,
    showController: Boolean = true,
    modifier: Modifier = Modifier,
    onPlayerReady: (Player?) -> Unit = {},
    onLoadingChanged: (Boolean) -> Unit = {},
    onPlayingChanged: (Boolean) -> Unit = {},
    onError: (String) -> Unit = {},
    onAmbientFrame: ((ImageBitmap) -> Unit)? = null,
) {
    val context = LocalContext.current
    val savePosition = rememberUpdatedState(onReleasePosition)
    val currentOnLoadingChanged = rememberUpdatedState(onLoadingChanged)
    val currentOnPlayingChanged = rememberUpdatedState(onPlayingChanged)
    val currentOnError = rememberUpdatedState(onError)
    val currentOnPlayerReady = rememberUpdatedState(onPlayerReady)
    val normalizedHeaders = remember(headers) { headers.toMap() }
    val subtitleTracks = remember(subtitles) { subtitles.toList() }
    val requestedResizeMode = resizeMode

    val player = remember(context, url, normalizedHeaders, subtitleTracks, streamType, externalPlayer) {
        if (externalPlayer != null) return@remember externalPlayer
        val httpDataSourceFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(normalizedHeaders)
        val mediaSourceFactory = androidx.media3.exoplayer.source.DefaultMediaSourceFactory(
            DefaultDataSource.Factory(context, httpDataSourceFactory),
        )
        val renderersFactory = DefaultRenderersFactory(context)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
        ExoPlayer.Builder(context, renderersFactory)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
            .apply {
                val uri = Uri.parse(url)
                val mediaItemBuilder = MediaItem.Builder()
                    .setUri(uri)
                    .apply {
                        if (streamType.equals("m3u8", ignoreCase = true) ||
                            streamType.equals("hls", ignoreCase = true) ||
                            uri.lastPathSegment.orEmpty().substringBefore('?').endsWith(".m3u8", ignoreCase = true)) {
                            setMimeType(MimeTypes.APPLICATION_M3U8)
                        } else if (streamType.equals("dash", true) || streamType.equals("mpd", true)) {
                            setMimeType(MimeTypes.APPLICATION_MPD)
                        }
                    }
                if (subtitleTracks.isNotEmpty()) {
                    mediaItemBuilder.setSubtitleConfigurations(subtitleTracks.map { track ->
                        MediaItem.SubtitleConfiguration.Builder(Uri.parse(track.url))
                            .setMimeType(track.mimeType.ifBlank { MimeTypes.TEXT_VTT })
                            .setLanguage(track.language)
                            .setLabel(track.title)
                            .build()
                    })
                }
                val mediaItem = mediaItemBuilder.build()
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(C.USAGE_MEDIA)
                        .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                        .build(),
                    true,
                )
                setHandleAudioBecomingNoisy(true)
                volume = 1f
                setMediaItem(mediaItem, startPositionMs)
                playWhenReady = true
                prepare()
            }
    }

    DisposableEffect(player, externalPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                currentOnLoadingChanged.value(playbackState == Player.STATE_BUFFERING)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                currentOnPlayingChanged.value(isPlaying)
            }

            override fun onPlayerError(error: PlaybackException) {
                currentOnLoadingChanged.value(false)
                currentOnError.value(error.localizedMessage ?: "Stream playback failed")
            }
        }
        player.addListener(listener)
        currentOnLoadingChanged.value(player.playbackState == Player.STATE_BUFFERING)
        currentOnPlayingChanged.value(player.isPlaying)
        currentOnPlayerReady.value(player)
        onDispose {
            player.removeListener(listener)
            savePosition.value(player.currentPosition, player.duration)
            currentOnPlayerReady.value(null)
            if (externalPlayer == null) (player as? ExoPlayer)?.release()
        }
    }

    androidx.compose.runtime.LaunchedEffect(player, playbackSpeed) {
        player.setPlaybackParameters(PlaybackParameters(playbackSpeed))
    }

    var videoView by remember { mutableStateOf<TextureView?>(null) }
    val ambientCallback by rememberUpdatedState(onAmbientFrame)
    LaunchedEffect(videoView, player, onAmbientFrame != null) {
        val texture = videoView ?: return@LaunchedEffect
        if (ambientCallback == null) return@LaunchedEffect
        var lastFrameTime: Long? = null
        while (true) {
            // A paused seek updates the playback position before the new frame reaches the texture.
            val frameTime = texture.surfaceTexture?.timestamp
            if (frameTime != null && frameTime != lastFrameTime && player.videoSize.width > 0) {
                texture.getBitmap(12, 7)?.let { frame ->
                    ambientCallback?.invoke(frame.asImageBitmap())
                    lastFrameTime = frameTime
                }
            }
            delay(220)
        }
    }

    AndroidView(
        modifier = modifier,
        factory = { viewContext ->
            (LayoutInflater.from(viewContext).inflate(R.layout.watch_video_surface, null) as PlayerView).apply {
                videoView = videoSurfaceView as? TextureView
                this.player = player
                this.resizeMode = requestedResizeMode
                applySubtitleStyle(subtitleFontSizeSp, subtitleOpacity, subtitleBottomPadding)
                useController = showController
            }
        },
        update = {
            it.player = player
            it.resizeMode = requestedResizeMode
            it.useController = showController
            it.applySubtitleStyle(subtitleFontSizeSp, subtitleOpacity, subtitleBottomPadding)
        },
        onRelease = { it.player = null },
    )
}

private fun PlayerView.applySubtitleStyle(sizeSp: Float, opacity: Float, bottomPadding: Float) {
    subtitleView?.apply {
        setApplyEmbeddedStyles(false)
        setFixedTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sizeSp)
        setBottomPaddingFraction(bottomPadding.coerceIn(0f, 0.2f))
        val alpha = (opacity.coerceIn(0f, 1f) * 255).toInt()
        setStyle(
            androidx.media3.ui.CaptionStyleCompat(
                android.graphics.Color.argb(alpha, 255, 255, 255),
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE,
                android.graphics.Color.BLACK,
                null,
            ),
        )
    }
}
