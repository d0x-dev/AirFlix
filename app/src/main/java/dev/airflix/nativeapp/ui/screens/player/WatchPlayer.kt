package dev.airflix.nativeapp.ui.screens

import android.app.PictureInPictureParams
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.WindowManager
import android.util.Rational
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.PictureInPictureModeChangedInfo
import androidx.core.util.Consumer
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.ui.AspectRatioFrameLayout
import dev.airflix.nativeapp.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

private const val SOURCE_STALL_TIMEOUT_MS = 30_000L

// Render on the activity window so video, system bars and PiP share one surface.
private typealias PlayerLayer = @Composable () -> Unit

private val LocalPlayerLayer =
    staticCompositionLocalOf<MutableState<PlayerLayer?>> { error("Missing player host") }

internal val LocalProviderWatch =
    staticCompositionLocalOf<(ProviderWatchRequest) -> Unit> { error("Missing player host") }

@Composable
internal fun WatchPlayerHost(content: @Composable () -> Unit) {
    val overlay = remember { mutableStateOf<PlayerLayer?>(null) }
    var request by remember { mutableStateOf<ProviderWatchRequest?>(null) }
    CompositionLocalProvider(
        LocalPlayerLayer provides overlay,
        LocalProviderWatch provides { request = it },
    ) {
        Box(Modifier.fillMaxSize()) {
            content()
            overlay.value?.invoke()
            request?.let { active ->
                key(active) { ProviderWatchScreen(active) { request = null } }
            }
        }
    }
}

internal val Source.isTorrent: Boolean
    get() =
        Uri.parse(url).let {
            it.scheme.equals("magnet", true) || it.path.orEmpty().endsWith(".torrent", true)
        }

@Composable
internal fun NativePlayerDialog(
    source: Source,
    onClose: () -> Unit,
    onSourceChange: (Source) -> Unit = {},
    streamStatus: String = "",
    resolving: Boolean = false,
    onRetry: (() -> Unit)? = null,
    title: String = source.mediaTitle,
    providerName: String = "",
    art: String = "",
    synopsis: String = "",
    isSaved: Boolean = false,
    onSave: (() -> Unit)? = null,
    choices: List<StreamTarget> = emptyList(),
    current: StreamTarget? = null,
    onSelect: (StreamTarget) -> Unit = {},
    loadRelated: (suspend () -> List<ProviderContentRef>)? = null,
    onRelated: (ProviderContentRef) -> Unit = {},
) {
    val layer = LocalPlayerLayer.current
    val content: PlayerLayer = {
        WatchScreen(
            source,
            onClose,
            onSourceChange,
            streamStatus,
            resolving,
            onRetry,
            title,
            providerName,
            art,
            synopsis,
            isSaved,
            onSave,
            choices,
            current,
            onSelect,
            loadRelated,
            onRelated,
            resumeMedia = if (Uri.parse(source.url).scheme in setOf("file", "content")) {
                dev.airflix.nativeapp.ResumeMedia.Local(title, art, source.url)
            } else null,
        )
    }
    val latest = rememberUpdatedState(content)
    DisposableEffect(layer) {
        val draw: PlayerLayer = { latest.value() }
        layer.value = draw
        onDispose { if (layer.value === draw) layer.value = null }
    }
}

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun WatchScreen(
    source: Source,
    close: () -> Unit,
    changeSource: (Source) -> Unit,
    status: String,
    resolving: Boolean,
    retryExtraction: (() -> Unit)?,
    title: String,
    provider: String,
    art: String,
    synopsis: String,
    saved: Boolean,
    onSave: (() -> Unit)?,
    choices: List<StreamTarget>,
    current: StreamTarget?,
    select: (StreamTarget) -> Unit,
    loadRelated: (suspend () -> List<ProviderContentRef>)?,
    onRelated: (ProviderContentRef) -> Unit,
    resumeMedia: dev.airflix.nativeapp.ResumeMedia? = null,
) {
    val activity = LocalActivity.current as ComponentActivity
    val window = activity.window
    val view = LocalView.current
    val prefs = remember { activity.getSharedPreferences("player-preferences", 0) }
    val progress = remember { PlaybackProgress(activity) }
    var fullscreen by remember { mutableStateOf(false) }
    var pip by remember {
        mutableStateOf(Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode)
    }
    val motionScope = rememberCoroutineScope()
    val motion = remember { WatchMotion(motionScope) }
    val portraitStage = motion.settled == -1
    var tucked by remember { mutableIntStateOf(0) }
    var ambient by remember(source.resumeKey) { mutableStateOf<ImageBitmap?>(null) }
    val mini = motion.settled == 1
    var speed by remember { mutableFloatStateOf(prefs.getFloat("defaultSpeed", 1f)) }
    var resize by remember {
        mutableIntStateOf(prefs.getInt("resizeMode", AspectRatioFrameLayout.RESIZE_MODE_FIT))
    }
    var muted by remember { mutableStateOf(false) }
    var audioOnly by remember { mutableStateOf(false) }
    var repeat by remember { mutableStateOf(false) }
    var autoplay by remember { mutableStateOf(prefs.getBoolean("autoNext", true)) }
    var sleepUntil by remember { mutableLongStateOf(0L) }
    var menu by remember(source.resumeKey) { mutableStateOf<WatchMenu?>(null) }
    var showCastSheet by remember(source.resumeKey) { mutableStateOf(false) }
    var controlsLocked by remember(source.resumeKey, fullscreen) { mutableStateOf(false) }
    var engine by remember { mutableStateOf<Player?>(null) }
    var attempt by remember(source.resumeKey) { mutableIntStateOf(0) }
    var pendingSeek by
        remember(source.resumeKey) {
            mutableLongStateOf(progress.get(source.resumeKey)?.positionMs ?: 0L)
        }
    var boost by remember { mutableStateOf(false) }
    var buffering by remember(source, attempt) { mutableStateOf(true) }
    var failure by remember(source, attempt) { mutableStateOf("") }
    val tried =
        remember(source.resumeKey, attempt) { mutableSetOf<Pair<String, Map<String, String>>>() }
    var prepared by
        remember(source, attempt) { mutableStateOf(if (source.isTorrent) null else source) }
    val currentIndex = choices.indexOfFirst { it.link == current?.link }
    val next = if (currentIndex >= 0) choices.getOrNull(currentIndex + 1) else null
    val previous = choices.getOrNull(currentIndex - 1)
    fun switchTo(other: Source) {
        engine?.currentPosition?.takeIf { it > 0 }?.let { pendingSeek = it }
        menu = null
        changeSource(
            other.copy(
                resumeKey = source.resumeKey,
                mediaTitle = source.mediaTitle,
                alternatives = source.alternatives,
            )
        )
    }
    fun failed(message: String) {
        if (!tried.add(source.url to source.headers)) return
        val fallback = source.alternatives.firstOrNull { (it.url to it.headers) !in tried }
        android.util.Log.i(
            "AirFlixPlayback",
            "Source failed, tried ${tried.size} of ${source.alternatives.size}; fallback available: ${fallback != null}",
        )
        if (fallback != null) switchTo(fallback)
        else {
            engine?.pause()
            failure = message
            buffering = false
        }
    }
    val failLatest by rememberUpdatedState<(String) -> Unit> { message -> failed(message) }
    LaunchedEffect(source, attempt) {
        if (!source.isTorrent) return@LaunchedEffect
        val torrents = NativeTorrentManager(activity)
        try {
            val stream = torrents.open(source.url, source.mediaTitle, metadataTimeoutSeconds = SOURCE_STALL_TIMEOUT_MS / 1000)
            try {
                prepared = source.copy(url = stream.url, torrentHash = stream.infoHash)
                awaitCancellation()
            } finally {
                withContext(NonCancellable) { torrents.remove(stream.infoHash) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failLatest(e.localizedMessage ?: "Torrent unavailable")
        }
    }
    val nextAtEnd by rememberUpdatedState<() -> Unit> { if (autoplay && next != null) select(next) }
    DisposableEffect(engine) {
        val listener =
            object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    if (state == Player.STATE_ENDED) nextAtEnd()
                }
            }
        engine?.addListener(listener)
        val attached = engine
        onDispose { attached?.removeListener(listener) }
    }
    LaunchedEffect(engine, muted, audioOnly, repeat) {
        engine?.apply {
            volume = if (muted) 0f else 1f
            repeatMode = if (repeat) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            trackSelectionParameters =
                trackSelectionParameters
                    .buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, audioOnly)
                    .build()
        }
    }
    DisposableEffect(activity, engine) {
        val attached = engine
        val observer = LifecycleEventObserver { _, event ->
            if (
                event == Lifecycle.Event.ON_STOP &&
                    !(Build.VERSION.SDK_INT >= 26 && activity.isInPictureInPictureMode)
            ) {
                attached?.pause()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(sleepUntil) {
        if (sleepUntil > 0) {
            delay((sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            engine?.pause()
            sleepUntil = 0
        }
    }
    DisposableEffect(activity) {
        val listener =
            Consumer<PictureInPictureModeChangedInfo> { pip = it.isInPictureInPictureMode }
        activity.addOnPictureInPictureModeChangedListener(listener)
        onDispose { activity.removeOnPictureInPictureModeChangedListener(listener) }
    }
    if (fullscreen || portraitStage) {
        DisposableEffect(activity, view, fullscreen, portraitStage) {
            activity.requestedOrientation = if (fullscreen) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val bars = WindowCompat.getInsetsController(window, view)
            val previousBehavior = bars.systemBarsBehavior
            val previousCutoutMode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) window.attributes.layoutInDisplayCutoutMode else 0
            bars.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            bars.hide(WindowInsetsCompat.Type.systemBars())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            window.statusBarColor = android.graphics.Color.TRANSPARENT
            window.navigationBarColor = android.graphics.Color.TRANSPARENT
            onDispose {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                bars.systemBarsBehavior = previousBehavior
                bars.show(WindowInsetsCompat.Type.systemBars())
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    window.attributes = window.attributes.apply {
                        layoutInDisplayCutoutMode = previousCutoutMode
                    }
                }
            }
        }
    }
    var playing by remember { mutableStateOf(false) }
    DisposableEffect(playing, view) {
        val old = view.keepScreenOn
        if (playing && prefs.getBoolean("keepScreenOn", true)) view.keepScreenOn = true
        onDispose { view.keepScreenOn = old }
    }
    val stageOnly = fullscreen || portraitStage || pip
    val miniMode = (mini || motion.position > 0.5f) && !stageOnly
    fun back() {
        when {
            menu != null -> menu = null
            fullscreen -> fullscreen = false
            portraitStage -> motion.settle(0)
            !miniMode -> motion.settle(1)
            else -> close()
        }
    }
    BackHandler(!pip && !miniMode) { back() }
    var related by remember(title, provider) { mutableStateOf(emptyList<ProviderContentRef>()) }
    var loadingRelated by remember { mutableStateOf(false) }
    val loader by rememberUpdatedState(loadRelated)
    LaunchedEffect(title, provider, loadRelated != null, source.url.isNotBlank(), resolving) {
        val fetch = loader ?: return@LaunchedEffect
        if (resolving || source.url.isBlank() || related.isNotEmpty()) return@LaunchedEffect
        loadingRelated = true
        try {
            related = fetch()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            related = emptyList()
        } finally {
            loadingRelated = false
        }
    }
    var ratio by remember(source.resumeKey) { mutableFloatStateOf(16f / 9f) }
    var time by remember(source.resumeKey) { mutableLongStateOf(0) }
    var length by remember(source.resumeKey) { mutableLongStateOf(0) }
    var buffered by remember(source.resumeKey) { mutableLongStateOf(0) }
    LaunchedEffect(engine, source.resumeKey, resumeMedia) {
        val active = engine ?: return@LaunchedEffect
        var lastSave = SystemClock.elapsedRealtime()
        var lastAdvance = lastSave
        var lastPosition = active.currentPosition
        while (true) {
            time = active.currentPosition.coerceAtLeast(0)
            val now = SystemClock.elapsedRealtime()
            val waitingForPlayback = active.playWhenReady &&
                active.playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE &&
                (active.playbackState == Player.STATE_BUFFERING || active.playbackState == Player.STATE_READY)
            if (!waitingForPlayback || time != lastPosition) {
                lastAdvance = now
            } else if (now - lastAdvance >= SOURCE_STALL_TIMEOUT_MS) {
                failLatest("No playback progress for ${SOURCE_STALL_TIMEOUT_MS / 1000} seconds.")
                return@LaunchedEffect
            }
            lastPosition = time
            length = active.duration.coerceAtLeast(0)
            buffered = active.bufferedPosition.coerceAtLeast(0)
            val size = active.videoSize
            if (size.height > 0)
                ratio = (size.width * size.pixelWidthHeightRatio / size.height).coerceIn(.8f, 2.4f)
            if (SystemClock.elapsedRealtime() - lastSave >= 5000) {
                if (length > 0) progress.save(source.resumeKey, time, length, resumeMedia)
                lastSave = SystemClock.elapsedRealtime()
            }
            delay(250)
        }
    }
    var downloadMenu by remember(source.resumeKey) { mutableStateOf(false) }
    var transferId by androidx.compose.runtime.saveable.rememberSaveable(source.resumeKey) { mutableStateOf<String?>(null) }
    val downloads = remember(activity) { NativeDownloadRepository(activity) }
    val records by remember(downloads) { downloads.observe() }.collectAsState(initial = emptyList())
    val downloadSources = remember(source) {
        (listOf(source) + source.alternatives).distinctBy { it.originalUrl to it.headers }
            .filter { Uri.parse(it.originalUrl).scheme in listOf("http", "https", "magnet") }
    }
    val transfer = records.firstOrNull { it.id == transferId } ?: records.firstOrNull { row ->
        downloadSources.any { it.originalUrl == row.url && it.headers == row.headers }
    }
    if (downloadMenu) {
        val downloadTitle = listOfNotNull(title, current?.title).distinct().joinToString(" · ")
        DownloadSourceDialog(downloadTitle, "Download ${current?.title ?: title}", downloadSources,
            close = { downloadMenu = false }, onQueued = { transferId = it.id }, artwork = art)
    }
    val canPip =
        Build.VERSION.SDK_INT >= 26 &&
            activity.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    val message = failure.ifBlank { if (!resolving && source.url.isBlank()) status else "" }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val miniTransition = motion.position.coerceAtLeast(0f)
        val portrait = (-motion.position).coerceAtLeast(0f)
        val top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
        val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val tileHeight = minOf(184.dp, maxWidth - 32.dp) * 9f / 16f
        val density = LocalDensity.current
        var headerHeight by remember { mutableIntStateOf(0) }
        val available = maxHeight

        // 16:9 YouTube default video area; calculated WITHOUT status bar so video never enters status bar in normal mode
        val defaultVideoHeight = maxWidth * (9f / 16f)
        val naturalVideoHeight = maxWidth / ratio
        val videoAreaHeight = maxOf(defaultVideoHeight, naturalVideoHeight).coerceAtMost(maxHeight * .60f)
        val normalStageHeight = top + videoAreaHeight

        val stageBorder = with(density) { normalStageHeight.toPx() }
        val dragHandleBorder = stageBorder + with(density) { 180.dp.toPx() }
        val rootWidth = constraints.maxWidth
        val touch = if (miniMode || fullscreen || pip || controlsLocked) Modifier else Modifier.followWatchDrag(motion,
            hit = { point ->
                when {
                    portraitStage -> WatchDrag.ExitPortrait
                    point.y < stageBorder -> WatchDrag.Video
                    point.y < dragHandleBorder -> WatchDrag.Title
                    else -> null
                }
            },
            travel = { kind ->
                with(density) {
                    when (kind) {
                        WatchDrag.Video -> (available - bottom - 68.dp - tileHeight).toPx()
                        WatchDrag.Title, WatchDrag.ExitPortrait -> 260.dp.toPx()
                    }
                }
            },
            landscape = { fullscreen = true },
        )
        val floating = floatingWatchTile(miniMode, miniTransition, portrait, tucked) { tucked = it }
        val pictureHeight = lerp(lerp(normalStageHeight, available, portrait), tileHeight, miniTransition)
        Box(Modifier.fillMaxSize().then(touch)) {
        Surface(
            modifier = if (fullscreen || pip || portraitStage) Modifier.fillMaxSize() else floating,
            color = Color.Black,
            shape = RoundedCornerShape(16.dp * miniTransition),
            shadowElevation = if (miniMode) 12.dp else 0.dp,
        ) {
            Column {
                Box(
                    (if (fullscreen || pip || portraitStage || miniMode && tucked != 0) Modifier.fillMaxSize()
                     else Modifier.fillMaxWidth().height(pictureHeight))
                        .watchAmbient(ambient, panel = false),
                    contentAlignment = Alignment.Center,
                ) {
                    val isNormalMode = !fullscreen && !pip && !miniMode && portrait == 0f
                    val videoContainerModifier = when {
                        fullscreen || pip || miniMode || portraitStage || portrait > 0f -> Modifier.fillMaxSize()
                        isNormalMode -> Modifier.fillMaxWidth().height(videoAreaHeight).align(Alignment.BottomCenter)
                        else -> Modifier.fillMaxSize()
                    }
                    Box(
                        modifier = videoContainerModifier,
                        contentAlignment = Alignment.Center,
                    ) {
                        val media = prepared
                    if (media != null && media.url.isNotBlank())
                        key(source.resumeKey, media.url, media.headers, attempt) {
                            NativeStreamPlayer(
                                url = media.url,
                                headers = media.headers,
                                subtitles = media.subtitles,
                                streamType = media.type,
                                playbackSpeed = if (boost) 2f else speed,
                                resizeMode = resize,
                                subtitleFontSizeSp = prefs.getFloat("captionSize", 16f),
                                subtitleOpacity = prefs.getFloat("captionOpacity", 1f),
                                subtitleBottomPadding =
                                    (prefs.getFloat("captionBottomPadding", 10f) / 240f).coerceIn(
                                        0f,
                                        .2f,
                                    ),
                                startPositionMs = pendingSeek,
                                showController = false,
                                modifier = if (resize == AspectRatioFrameLayout.RESIZE_MODE_FIT) Modifier.aspectRatio(ratio) else Modifier.fillMaxSize(),
                                onReleasePosition = { pos, dur ->
                                    if (dur > 0) progress.save(media.resumeKey, pos, dur, resumeMedia)
                                },
                                onAmbientFrame = if (!miniMode && !pip && !audioOnly) { frame -> ambient = frame } else null,
                                onPlayerReady = { engine = it },
                                onLoadingChanged = { buffering = it },
                                onPlayingChanged = { playing = it },
                                onError = { failed(it) },
                            )
                        }
                    if (!pip) {
                        if (miniMode) {
                            if (tucked == 0) {
                                MiniWatchControls(engine, playing, time, length, { motion.settle(0) }, close)
                            } else {
                                Box(Modifier.fillMaxSize().background(Color(0xff191b20))
                                    .clickable(onClickLabel = "Restore mini player") { tucked = 0 },
                                    contentAlignment = Alignment.Center) {
                                    Text(if (tucked < 0) "›" else "‹", color = Color.White, fontSize = 26.sp)
                                }
                            }
                        } else {
                            val watchSubtitle = remember(source.url, provider, current?.title, title) {
                                when {
                                    Uri.parse(source.url).scheme in setOf("file", "content") -> "Local File"
                                    provider.isNotBlank() && current?.title?.isNotBlank() == true && current.title != title ->
                                        "$provider · ${current.title}"
                                    provider.isNotBlank() -> provider
                                    current?.title?.isNotBlank() == true && current.title != title -> current.title
                                    else -> "AirFlix"
                                }
                            }
                            VideoOverlay(
                                player = engine,
                                playing = playing,
                                buffering = buffering && message.isEmpty(),
                                fullscreen = fullscreen || portraitStage,
                                speed = speed,
                                resize = resize,
                                position = time,
                                duration = length,
                                buffered = buffered,
                                boost = boost,
                                menuOpen = menu != null || showCastSheet,
                                error = message,
                                status = if (resolving) status
                                else if (source.isTorrent && prepared == null) "Preparing torrent…"
                                else "",
                                canPip = canPip && !audioOnly && engine != null,
                                title = title,
                                subtitle = watchSubtitle,
                                hasQueue = choices.size > 1,
                                audioOnly = audioOnly,
                                onAudioOnly = { audioOnly = !audioOnly },
                                onBoost = { boost = it },
                                onMenu = { menu = it },
                                onPrevious = previous?.let { { select(it) } },
                                onNext = next?.let { { select(it) } },
                                onClose = ::back,
                                onFullscreen = { if (portraitStage) motion.settle(0) else fullscreen = !fullscreen },
                                portraitFullscreen = portraitStage,
                                onZoom = { zoom ->
                                    resize =
                                        if (zoom) AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        else AspectRatioFrameLayout.RESIZE_MODE_FIT
                                },
                                onCycleResize = {
                                    val nextMode = when (resize) {
                                        AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                                        AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                                        else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                                    }
                                    resize = nextMode
                                    prefs.edit().putInt("resizeMode", nextMode).apply()
                                },
                                onCast = { showCastSheet = true },
                                onLockChanged = { controlsLocked = it },
                                onPip = {
                                    if (Build.VERSION.SDK_INT >= 26) {
                                        val params =
                                            PictureInPictureParams.Builder()
                                                .setAspectRatio(
                                                    Rational(
                                                        (ratio.coerceIn(.42f, 2.38f) * 100).toInt(),
                                                        100,
                                                    )
                                                )
                                                .build()
                                        if (!activity.enterPictureInPictureMode(params))
                                            Toast.makeText(
                                                    activity,
                                                    "Picture-in-picture unavailable",
                                                    Toast.LENGTH_SHORT,
                                                )
                                                .show()
                                    }
                                },
                                onRetry = {
                                    tried.clear()
                                    failure = ""
                                    if (retryExtraction != null) retryExtraction() else attempt++
                                },
                            )
                        }
                    }
                    }
                }
                if (!fullscreen && !pip && miniTransition < 1f && portrait < 1f)
                    Box(Modifier.navigationBarsPadding().graphicsLayer { alpha = (1f - miniTransition * 2f).coerceIn(0f, 1f) }) {
                    WatchDetailsPanel(
                        title, provider, synopsis, art, choices, current, related, saved, loadingRelated, ambient, length,
                        onSave = onSave,
                        onDownload = if (downloadSources.isEmpty()) null else { { downloadMenu = true } },
                        downloadStatus = transfer?.statusText,
                        share = { shareWatchTitle(activity, title) },
                        onSelect = select, onRelated = onRelated,
                        onHeaderHeight = { headerHeight = it },
                        openQueue = { menu = WatchMenu.QUEUE },
                    )
                    }
            }
        }
        }
    }
    val palette = rememberSynopsisPalette(art, MaterialTheme.colorScheme.background)
    menu?.let { page ->
        WatchOptions(
            page,
            engine,
            source,
            speed,
            resize,
            muted,
            audioOnly,
            repeat,
            autoplay,
            sleepUntil,
            choices,
            current,
            select,
            open = { menu = it },
            close = { menu = null },
            sourceChoice = {
                tried.clear()
                switchTo(it)
            },
            setSpeed = {
                speed = it
                prefs.edit().putFloat("defaultSpeed", it).apply()
            },
            setResize = {
                resize = it
                prefs.edit().putInt("resizeMode", it).apply()
            },
            toggleMute = { muted = !muted },
            toggleAudioOnly = { audioOnly = !audioOnly },
            toggleRepeat = { repeat = !repeat },
            toggleAutoplay = {
                autoplay = !autoplay
                prefs.edit().putBoolean("autoNext", autoplay).apply()
            },
            setSleep = {
                sleepUntil = if (it == 0) 0 else SystemClock.elapsedRealtime() + it * 60_000L
            },
            palette = palette,
        )
    }
    if (showCastSheet) {
        WatchCastSheet(
            title = title,
            sourceUrl = prepared?.url ?: source.url,
            artUrl = art,
            positionMs = time,
            onClose = { showCastSheet = false },
            palette = palette,
        )
    }
}

