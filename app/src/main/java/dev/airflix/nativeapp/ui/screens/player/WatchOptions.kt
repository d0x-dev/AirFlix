package dev.airflix.nativeapp.ui.screens

import android.content.Intent
import android.os.SystemClock
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import android.view.WindowManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.media3.common.*
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.DefaultTrackNameProvider
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.common.images.WebImage
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.Source
import kotlinx.coroutines.delay

internal enum class WatchMenu(val title: String) {
    SETTINGS("Player settings"),
    SOURCES("Stream source"),
    QUALITY("Video quality"),
    CAPTIONS("Captions"),
    AUDIO("Audio track"),
    SPEED("Playback speed"),
    RESIZE("Video size"),
    SLEEP("Sleep timer"),
    QUEUE("Up next"),
}

@Composable
private fun Option(
    label: String,
    selected: Boolean = false,
    hasSubmenu: Boolean = false,
    @DrawableRes icon: Int? = null,
    palette: SynopsisPalette? = null,
    click: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()

    // Bouncy elastic spring on tap matching iTune micro-interactions
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.955f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow,
        ),
        label = "optionScale",
    )

    val optionBg = when {
        selected -> Color.White.copy(alpha = 0.14f)
        isPressed -> Color.White.copy(alpha = 0.08f)
        else -> null
    }

    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 2.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(14.dp))
            .then(
                if (optionBg != null) {
                    Modifier
                        .background(optionBg)
                        .then(
                            if (selected) {
                                Modifier.border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(14.dp))
                            } else Modifier
                        )
                } else Modifier
            )
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(bounded = true),
                onClick = click,
            )
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        if (icon != null) {
            Icon(
                painter = painterResource(icon),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = if (selected) Color.White else Color.White.copy(alpha = 0.78f),
            )
        }
        Text(
            text = label,
            modifier = Modifier.weight(1f),
            color = if (selected) Color.White else Color.White.copy(alpha = 0.90f),
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
        if (selected) {
            Icon(
                painter = painterResource(R.drawable.ic_check_simple),
                contentDescription = "Selected",
                modifier = Modifier.size(18.dp),
                tint = Color.White,
            )
        } else if (hasSubmenu) {
            Icon(
                painter = painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = Color.White.copy(alpha = 0.38f),
            )
        }
    }
}

/**
 * Apple-style Liquid Glass Popover Dialog with Water Drop Pop Animation
 * Uses matching dynamic liquid glass / morph-blur styling from nav bar and side panel
 */
@Composable
internal fun AppleGlassDialog(
    title: String,
    palette: SynopsisPalette? = null,
    onClose: () -> Unit,
    onBack: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var visible by remember { mutableStateOf(false) }

    fun closeWithAnimation() {
        visible = false
    }

    LaunchedEffect(Unit) {
        visible = true
    }

    LaunchedEffect(visible) {
        if (!visible) {
            delay(160)
            onClose()
        }
    }

    Dialog(
        onDismissRequest = { closeWithAnimation() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true,
        ),
    ) {
        val dialogWindow = (LocalView.current.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.setDimAmount(0f)
            dialogWindow?.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { closeWithAnimation() },
                ),
            contentAlignment = Alignment.Center,
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(
                    initialScale = 0.45f,
                    animationSpec = spring(
                        dampingRatio = 0.62f,
                        stiffness = 420f,
                    ),
                ) + fadeIn(tween(180)),
                exit = scaleOut(
                    targetScale = 0.65f,
                    animationSpec = tween(150),
                ) + fadeOut(tween(140)),
            ) {
                val cardShape = RoundedCornerShape(26.dp)
                Column(
                    modifier = Modifier
                        .widthIn(max = 380.dp)
                        .fillMaxWidth(0.90f)
                        .heightIn(max = 520.dp)
                        .padding(vertical = 24.dp)
                        .shadow(
                            elevation = 28.dp,
                            shape = cardShape,
                            ambientColor = Color.Black,
                            spotColor = Color.Black,
                        )
                        .clip(cardShape)
                        // Pure black color of popup - no gradient or ambient background
                        .background(Color.Black)
                        // Crisp subtle edge border
                        .border(
                            0.6.dp,
                            Color.White.copy(alpha = 0.16f),
                            cardShape,
                        )
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {},
                        ),
                ) {
                    // Apple-style Header
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 18.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onBack != null) {
                            val backSource = remember { MutableInteractionSource() }
                            val backPressed by backSource.collectIsPressedAsState()
                            val backScale by animateFloatAsState(
                                if (backPressed) 0.90f else 1f,
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMediumLow,
                                ),
                                label = "backScale",
                            )
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .graphicsLayer { scaleX = backScale; scaleY = backScale }
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                    .clickable(
                                        interactionSource = backSource,
                                        indication = ripple(bounded = false, radius = 16.dp),
                                        onClick = onBack,
                                    ),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.provider_back),
                                    contentDescription = "Back",
                                    modifier = Modifier.size(16.dp),
                                    tint = Color.White,
                                )
                            }
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(
                            text = title,
                            modifier = Modifier.weight(1f),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val closeSource = remember { MutableInteractionSource() }
                        val closePressed by closeSource.collectIsPressedAsState()
                        val closeScale by animateFloatAsState(
                            if (closePressed) 0.90f else 1f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioMediumBouncy,
                                stiffness = Spring.StiffnessMediumLow,
                            ),
                            label = "closeScale",
                        )
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .graphicsLayer { scaleX = closeScale; scaleY = closeScale }
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.10f))
                                .border(0.5.dp, Color.White.copy(alpha = 0.18f), CircleShape)
                                .clickable(
                                    interactionSource = closeSource,
                                    indication = ripple(bounded = false, radius = 15.dp),
                                    onClick = { closeWithAnimation() },
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                painter = painterResource(R.drawable.provider_close),
                                contentDescription = "Close",
                                modifier = Modifier.size(14.dp),
                                tint = Color.White.copy(alpha = 0.85f),
                            )
                        }
                    }

                    HorizontalDivider(
                        color = Color.White.copy(alpha = 0.08f),
                        thickness = 0.5.dp,
                    )

                    // Scrollable Content
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(vertical = 8.dp),
                        content = content,
                    )
                }
            }
        }
    }
}

@Composable
private fun TrackOptions(
    player: Player?,
    type: Int,
    palette: SynopsisPalette? = null,
    close: () -> Unit,
) {
    var tracks by remember(player) { mutableStateOf(player?.currentTracks ?: Tracks.EMPTY) }
    DisposableEffect(player) {
        val listener =
            object : Player.Listener {
                override fun onTracksChanged(newTracks: Tracks) {
                    tracks = newTracks
                }
            }
        player?.addListener(listener)
        onDispose { player?.removeListener(listener) }
    }
    val resources = LocalContext.current.resources
    val names = remember(resources) { DefaultTrackNameProvider(resources) }
    val groups = tracks.groups.filter { it.type == type && it.isSupported }
    if (groups.isEmpty() || player == null) {
        Text(
            "This stream has no selectable tracks here.",
            Modifier.padding(22.dp),
            color = Color.LightGray,
        )
        return
    }
    val parameters = player.trackSelectionParameters
    fun apply(disabled: Boolean = false, override: TrackSelectionOverride? = null) {
        player.trackSelectionParameters =
            parameters
                .buildUpon()
                .clearOverridesOfType(type)
                .setTrackTypeDisabled(type, disabled)
                .apply { override?.let(::addOverride) }
                .build()
        close()
    }
    val disabled = type in parameters.disabledTrackTypes
    val trackIcon = when (type) {
        C.TRACK_TYPE_TEXT -> R.drawable.settings_captions
        C.TRACK_TYPE_AUDIO -> R.drawable.watch_headphones
        else -> R.drawable.ic_aspect_ratio
    }
    if (type == C.TRACK_TYPE_TEXT) {
        Option("Off", selected = disabled, icon = trackIcon, palette = palette) { apply(disabled = true) }
    }
    Option("Automatic", selected = !disabled && parameters.overrides.values.none { it.type == type }, icon = trackIcon, palette = palette) {
        apply()
    }
    groups.forEach { group ->
        for (index in 0 until group.length) {
            if (!group.isTrackSupported(index)) continue
            val format = group.getTrackFormat(index)
            val label =
                when {
                    type == C.TRACK_TYPE_VIDEO && format.height > 0 ->
                        "${format.height}p · ${names.getTrackName(format)}"
                    !format.label.isNullOrBlank() -> format.label!!
                    else -> names.getTrackName(format)
                }
            val override = parameters.overrides[group.mediaTrackGroup]
            Option(
                label = label,
                selected = !disabled && override?.trackIndices?.contains(index) == true,
                icon = trackIcon,
                palette = palette,
            ) {
                apply(override = TrackSelectionOverride(group.mediaTrackGroup, index))
            }
        }
    }
}

@Composable
internal fun WatchOptions(
    page: WatchMenu,
    player: Player?,
    source: Source,
    speed: Float,
    resize: Int,
    muted: Boolean,
    audioOnly: Boolean,
    repeat: Boolean,
    autoplay: Boolean,
    sleepUntil: Long,
    choices: List<StreamTarget>,
    current: StreamTarget?,
    select: (StreamTarget) -> Unit,
    open: (WatchMenu) -> Unit,
    close: () -> Unit,
    sourceChoice: (Source) -> Unit,
    setSpeed: (Float) -> Unit,
    setResize: (Int) -> Unit,
    toggleMute: () -> Unit,
    toggleAudioOnly: () -> Unit,
    toggleRepeat: () -> Unit,
    toggleAutoplay: () -> Unit,
    setSleep: (Int) -> Unit,
    palette: SynopsisPalette? = null,
) {
    val canGoBack = page != WatchMenu.SETTINGS && page != WatchMenu.QUEUE
    val onBack: (() -> Unit)? = if (canGoBack) { { open(WatchMenu.SETTINGS) } } else null

    AppleGlassDialog(
        title = page.title,
        palette = palette,
        onClose = close,
        onBack = onBack,
    ) {
        when (page) {
            WatchMenu.SETTINGS -> {
                Option(WatchMenu.SOURCES.title, hasSubmenu = true, icon = R.drawable.provider_sources, palette = palette) { open(WatchMenu.SOURCES) }
                Option(WatchMenu.RESIZE.title, hasSubmenu = true, icon = R.drawable.ic_aspect_ratio, palette = palette) { open(WatchMenu.RESIZE) }
                Option(WatchMenu.SLEEP.title, hasSubmenu = true, icon = R.drawable.ic_sleep_timer, palette = palette) { open(WatchMenu.SLEEP) }
                if (choices.isNotEmpty()) {
                    Option("Up next", hasSubmenu = true, icon = R.drawable.queue_music, palette = palette) { open(WatchMenu.QUEUE) }
                }
                Option(
                    label = "Mute",
                    selected = muted,
                    icon = if (muted) R.drawable.volume_off else R.drawable.volume_up,
                    palette = palette,
                    click = toggleMute,
                )
                Option(
                    label = "Repeat",
                    selected = repeat,
                    icon = R.drawable.replay,
                    palette = palette,
                    click = toggleRepeat,
                )
                Option(
                    label = "Play next automatically",
                    selected = autoplay,
                    icon = R.drawable.play,
                    palette = palette,
                    click = toggleAutoplay,
                )
            }
            WatchMenu.QUEUE ->
                choices.forEach { choice ->
                    Option(
                        label = listOf(choice.group, choice.title)
                            .distinct()
                            .filter(String::isNotBlank)
                            .joinToString(" · "),
                        selected = current?.link == choice.link,
                        icon = R.drawable.queue_music,
                        palette = palette,
                    ) {
                        close()
                        if (choice.link != current?.link) select(choice)
                    }
                }
            WatchMenu.SOURCES -> {
                if (source.url.isBlank())
                    Text(
                        "Waiting for a source…",
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        color = Color.LightGray,
                        fontSize = 14.sp,
                    )
                else
                    source.alternatives
                        .ifEmpty { listOf(source) }
                        .forEach { item ->
                            val selected =
                                item.url == source.url && item.headers == source.headers
                            Option(
                                label = item.label,
                                selected = selected,
                                icon = R.drawable.provider_sources,
                                palette = palette,
                            ) {
                                if (selected) close() else sourceChoice(item)
                            }
                        }
            }
            WatchMenu.QUALITY -> TrackOptions(player, C.TRACK_TYPE_VIDEO, palette, close)
            WatchMenu.AUDIO -> TrackOptions(player, C.TRACK_TYPE_AUDIO, palette, close)
            WatchMenu.CAPTIONS -> TrackOptions(player, C.TRACK_TYPE_TEXT, palette, close)
            WatchMenu.SPEED ->
                listOf(.25f, .5f, .75f, 1f, 1.25f, 1.5f, 1.75f, 2f, 2.5f, 3f).forEach { s ->
                    Option(
                        label = "${s}×",
                        selected = s == speed,
                        icon = R.drawable.flow_play,
                        palette = palette,
                    ) {
                        setSpeed(s)
                        close()
                    }
                }
            WatchMenu.RESIZE ->
                listOf(
                    "Fit" to AspectRatioFrameLayout.RESIZE_MODE_FIT,
                    "Zoom" to AspectRatioFrameLayout.RESIZE_MODE_ZOOM,
                    "Stretch" to AspectRatioFrameLayout.RESIZE_MODE_FILL,
                ).forEach { (title, mode) ->
                    Option(
                        label = title,
                        selected = mode == resize,
                        icon = R.drawable.ic_aspect_ratio,
                        palette = palette,
                    ) {
                        setResize(mode)
                        close()
                    }
                }
            WatchMenu.SLEEP -> {
                if (sleepUntil > 0)
                    Text(
                        "Pauses in ${(sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 60000 + 1} min",
                        Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 13.sp,
                    )
                listOf(0, 5, 15, 30, 45, 60, 90).forEach { minutes ->
                    Option(
                        label = if (minutes == 0) "Off" else "$minutes min",
                        selected = if (minutes == 0) sleepUntil == 0L else (sleepUntil > 0L && (sleepUntil - SystemClock.elapsedRealtime()).coerceAtLeast(0) / 60000 + 1 in (minutes - 4)..minutes),
                        icon = R.drawable.ic_sleep_timer,
                        palette = palette,
                    ) {
                        setSleep(minutes)
                        close()
                    }
                }
            }
        }
    }
}

@Composable
internal fun WatchCastSheet(
    title: String,
    sourceUrl: String,
    artUrl: String,
    positionMs: Long,
    onClose: () -> Unit,
    palette: SynopsisPalette? = null,
) {
    val context = LocalContext.current
    val router = remember(context) { runCatching { MediaRouter.getInstance(context) }.getOrNull() }
    val castContext = remember(context) { runCatching { CastContext.getSharedInstance(context) }.getOrNull() }
    val selector = remember(castContext) {
        runCatching { castContext?.mergedSelector }.getOrNull()
            ?: MediaRouteSelector.Builder()
                .addControlCategory(MediaControlIntent.CATEGORY_REMOTE_PLAYBACK)
                .build()
    }
    var routes by remember { mutableStateOf(emptyList<MediaRouter.RouteInfo>()) }

    DisposableEffect(router, selector) {
        if (router == null) return@DisposableEffect onDispose {}
        fun updateRoutes() {
            routes = router.routes.filter {
                !it.isDefault && it.matchesSelector(selector)
            }
        }
        val cb = object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = updateRoutes()
            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = updateRoutes()
            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = updateRoutes()
        }
        router.addCallback(selector, cb, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
        updateRoutes()
        onDispose { router.removeCallback(cb) }
    }

    AppleGlassDialog(
        title = "Cast to device",
        palette = palette,
        onClose = onClose,
    ) {
        if (routes.isEmpty()) {
            Text(
                "Searching for nearby Cast devices…",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                color = Color.LightGray,
                fontSize = 14.sp,
            )
        } else {
            routes.forEach { route ->
                val connected = router?.selectedRoute?.id == route.id
                Option(
                    label = route.name + if (connected) " (Connected)" else "",
                    selected = connected,
                    icon = R.drawable.ic_cast,
                    palette = palette,
                ) {
                    runCatching {
                        router?.selectRoute(route)
                        val session = castContext?.sessionManager?.currentCastSession
                        if (session != null && sourceUrl.isNotBlank()) {
                            val meta = MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                                putString(MediaMetadata.KEY_TITLE, title)
                                if (artUrl.startsWith("http")) {
                                    addImage(WebImage(android.net.Uri.parse(artUrl)))
                                }
                            }
                            val mediaInfo = MediaInfo.Builder(sourceUrl)
                                .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                                .setMetadata(meta)
                                .build()
                            val req = MediaLoadRequestData.Builder()
                                .setMediaInfo(mediaInfo)
                                .setAutoplay(true)
                                .setCurrentTime(positionMs)
                                .build()
                            session.remoteMediaClient?.load(req)
                        }
                    }
                    onClose()
                }
            }
        }
        Option("System Cast / Wireless Display", icon = R.drawable.ic_cast, palette = palette) {
            onClose()
            runCatching {
                context.startActivity(Intent(Settings.ACTION_CAST_SETTINGS))
            }.onFailure {
                Toast.makeText(context, "Cast settings unavailable", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
