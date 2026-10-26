package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.ContinueWatchingEntry
import dev.airflix.nativeapp.PlaybackProgress
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.NativeProviderRepository
import dev.airflix.nativeapp.ProviderRuntime
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.ProviderWatchlistStore
import dev.airflix.nativeapp.ResumeMedia
import dev.airflix.nativeapp.Source
import dev.airflix.nativeapp.fetchPopular
import java.io.File
import dev.airflix.nativeapp.ui.screens.iptv.IptvScreen

internal val accent = Color.White
internal val ink = AirFlixBlack
private enum class Tab { Home, TV, Search, Downloads, Watchlist, Settings }

@Composable
fun AirFlixApp() {
    val prefs = androidx.compose.ui.platform.LocalContext.current.getSharedPreferences("style", 0)
    val context = androidx.compose.ui.platform.LocalContext.current
    val appUpdates = remember(context) { AppUpdateState(context) }
    val providerRepository = remember(context) { NativeProviderRepository(context) }
    val providerRuntime = remember(context) { ProviderRuntime() }
    val providerManager = remember(context) { NativeProviderManager(context, providerRepository, providerRuntime) }
    val playbackProgress = remember(context) { PlaybackProgress(context) }
    val watchHistory by remember(playbackProgress) { playbackProgress.observe() }
        .collectAsState(initial = remember(playbackProgress) { playbackProgress.snapshot() })
    var resumeLocal by remember { mutableStateOf<ContinueWatchingEntry?>(null) }
    var resumeError by remember { mutableStateOf<String?>(null) }
    val watchlistStore = remember(context) { ProviderWatchlistStore(context) }
    var providerWatchlist by remember(watchlistStore) { mutableStateOf(watchlistStore.all()) }
    var providersReady by remember { mutableStateOf(false) }
    var providerLoadError by remember { mutableStateOf<String?>(null) }
    var providerInitAttempt by remember { mutableIntStateOf(0) }
    var selectedProviderContent by remember { mutableStateOf<ProviderContentRef?>(null) }
    var storyVisible by remember { mutableStateOf(false) }
    var providerRefresh by remember { mutableIntStateOf(0) }
    var activeProviderValue by rememberSaveable { mutableStateOf(prefs.getString("activeProvider", "airflix") ?: "airflix") }
    var drawerOpen by rememberSaveable { mutableStateOf(false) }
    var hideDownloads by remember { mutableStateOf(prefs.getBoolean("hideDownloadsTab", true)) }
    var providerManagerPage by rememberSaveable { mutableStateOf(false) }
    var labels by remember { mutableStateOf(prefs.getBoolean("labels", true)) }
    var amoled by remember { mutableStateOf(prefs.getBoolean("amoled", false)) }
    var useLinotee by remember { mutableStateOf(prefs.getBoolean("useLinoteeFont", false)) }
    var dynamicHomeScreen by remember { mutableStateOf(prefs.getBoolean("dynamicHomeScreen", true)) }
    var splashScreenEnabled by remember { mutableStateOf(prefs.getBoolean("splashScreenEnabled", true)) }
    var showSplash by rememberSaveable { mutableStateOf(splashScreenEnabled) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, _ ->
            hideDownloads = p.getBoolean("hideDownloadsTab", true)
            useLinotee = p.getBoolean("useLinoteeFont", false)
            labels = p.getBoolean("labels", true)
            amoled = p.getBoolean("amoled", false)
            dynamicHomeScreen = p.getBoolean("dynamicHomeScreen", true)
            splashScreenEnabled = p.getBoolean("splashScreenEnabled", true)
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val screenStateHolder = rememberSaveableStateHolder()
    var selected by remember { mutableStateOf<Movie?>(null) }
    var movies by remember { mutableStateOf(emptyList<Movie>()) }
    val libraryPreferences = remember(context) { context.getSharedPreferences("native-watchlist", 0) }
    var saved by remember(libraryPreferences) {
        mutableStateOf(runCatching {
            org.json.JSONArray(libraryPreferences.getString("items", "[]"))
        }.getOrDefault(org.json.JSONArray()).let { stored ->
            (0 until stored.length()).mapNotNull { stored.optString(it).takeIf(String::isNotBlank) }.toSet()
        })
    }
    var query by rememberSaveable { mutableStateOf("") }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var collection by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedGenre by rememberSaveable { mutableStateOf<Map<String, String>?>(null) }
    val toggleProviderWatchlist: (ProviderContentRef) -> Unit = { item ->
        providerWatchlist = watchlistStore.toggle(item)
    }
    DisposableEffect(providerRuntime) {
        onDispose { providerRuntime.destroy() }
    }
    LaunchedEffect(appUpdates) {
        if (appUpdates.checkOnStartup) appUpdates.check(manual = false)
    }
    LaunchedEffect(providerManager, providerInitAttempt) {
        providerLoadError = null
        try {
            providerManager.initialize()
            providersReady = true
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            providerLoadError = failure.localizedMessage ?: "Provider system unavailable"
        }
    }
    LaunchedEffect(providersReady, providerRefresh) {
        if (providersReady) {
            val available = providerRepository.installedProviders()
            if (available.none { it.value == activeProviderValue }) {
                activeProviderValue = available.firstOrNull { it.value == "airflix" }?.value
                    ?: available.firstOrNull()?.value.orEmpty()
                prefs.edit().putString("activeProvider", activeProviderValue).apply()
            }
        }
    }
    LaunchedEffect(refresh) {
        loading = true
        error = null
        try {
            movies = fetchPopular()
            if (movies.isEmpty()) error = "No titles found"
        } catch (failure: java.io.IOException) {
            error = failure.localizedMessage ?: "Catalog unavailable"
        } catch (failure: Exception) {
            if (failure is kotlinx.coroutines.CancellationException) throw failure
            error = failure.localizedMessage ?: "Catalog unavailable"
        } finally {
            loading = false
        }
    }
    val back = { when {
        drawerOpen -> drawerOpen = false
        selectedProviderContent != null -> selectedProviderContent = null
        selected != null -> selected = null
        collection != null -> collection = null
        selectedGenre != null -> selectedGenre = null
        else -> tab = Tab.Home
    } }
    BackHandler(drawerOpen || selectedProviderContent != null || selected != null || collection != null || selectedGenre != null || tab != Tab.Home) { back() }
    AirFlixTheme(amoled, useLinotee) {
        Box(Modifier.fillMaxSize()) {
        if (!showSplash) AppUpdatePrompt(appUpdates)
        WatchPlayerHost {
        val openProviderPlayback = LocalProviderWatch.current
        val continueWatching: (@Composable () -> Unit)? = if (watchHistory.items.isEmpty()) null else {
            {
                ContinueWatchingShelf(
                    watchHistory.items,
                    onResume = { entry ->
                        when (val media = entry.media) {
                            is ResumeMedia.Provider -> {
                                val provider = providerRepository.installedProviders().firstOrNull {
                                    it.value == media.item.provider.value && it.source.author == media.item.provider.source.author && !it.disabled
                                }
                                if (provider == null) {
                                    resumeError = "Enable ${media.item.provider.displayName.ifBlank { media.item.provider.value }} in Provider Manager to resume this title."
                                } else {
                                    val item = media.item.copy(provider = provider)
                                    val directMedia = media.directType?.let { Source(media.episodeTitle, media.link, type = it) }
                                    val target = StreamTarget(media.episodeTitle, media.link, media.type, media.group, directMedia = directMedia)
                                    openProviderPlayback(
                                        ProviderWatchRequest(
                                            item, target, providerManager, emptyList(), emptyMap(), media.type, "",
                                            saved = providerWatchlist.any { it.provider.value == provider.value && it.link == item.link },
                                            save = { toggleProviderWatchlist(item) },
                                            related = { selectedProviderContent = it },
                                            restoreDetails = true,
                                        ),
                                    )
                                }
                            }
                            is ResumeMedia.Local -> {
                                val uri = Uri.parse(media.uri)
                                if (uri.scheme == "file" && uri.path?.let { File(it).isFile } != true) {
                                    resumeError = "The video file may have been moved or deleted."
                                } else {
                                    resumeLocal = entry
                                }
                            }
                        }
                    },
                    onRemove = { playbackProgress.remove(it.resumeKey) },
                )
            }
        }
        val localEntry = resumeLocal
        val localMedia = localEntry?.media as? ResumeMedia.Local
        if (localEntry != null && localMedia != null) {
            NativePlayerDialog(
                Source(localMedia.title, localMedia.uri, resumeKey = localEntry.resumeKey),
                onClose = { resumeLocal = null }, art = localMedia.artwork,
            )
        }
        resumeError?.let { message ->
            AirFlixAlert(
                onDismissRequest = { resumeError = null },
                title = { Text("Couldn’t resume playback") },
                text = { Text(message) },
                confirmButton = { TextButton(onClick = { resumeError = null }) { Text("Close") } },
            )
        }
        val searchKeyboardVisible = tab == Tab.Search && WindowInsets.ime.getBottom(LocalDensity.current) > 0
        val contentLayer = rememberGraphicsLayer()
        val drawerBackdropLayer = rememberGraphicsLayer()
        val supportsBlur = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        var contentOrigin by remember { mutableStateOf(Offset.Zero) }
        var drawerBackdropOrigin by remember { mutableStateOf(Offset.Zero) }

        var heroArtwork by remember { mutableStateOf("") }
        val fallbackHeroArtwork = remember(movies) {
            movies.firstOrNull()?.let { it.backdrop.ifBlank { it.poster } }.orEmpty()
        }
        val effectiveArtwork = heroArtwork.ifBlank { fallbackHeroArtwork }
        val homePalette = if (dynamicHomeScreen) {
            rememberSynopsisPalette(effectiveArtwork, MaterialTheme.colorScheme.background)
        } else null

        val recordScaffold = if (supportsBlur && dynamicHomeScreen) Modifier
            .onGloballyPositioned { drawerBackdropOrigin = it.positionInRoot() }
            .drawWithContent {
                drawerBackdropLayer.record { this@drawWithContent.drawContent() }
                drawLayer(drawerBackdropLayer)
            } else Modifier

        Scaffold(
            modifier = recordScaffold,
            containerColor = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            bottomBar = {
                if (selected == null && selectedProviderContent == null && !searchKeyboardVisible) AirFlixNavigationBar(
                    selected = tab.name,
                    labels = labels,
                    hideDownloads = hideDownloads,
                    dynamicHomeScreen = dynamicHomeScreen,
                    backdrop = contentLayer.takeIf { supportsBlur && dynamicHomeScreen },
                    origin = contentOrigin,
                    palette = homePalette,
                    onSelect = { destination ->
                        selectedGenre = null
                        collection = null
                        providerManagerPage = false
                        tab = Tab.valueOf(destination)
                    },
                )
            },
        ) { padding ->
            val recordContent = if (supportsBlur && dynamicHomeScreen) Modifier
                .onGloballyPositioned { contentOrigin = it.positionInRoot() }
                .drawWithContent {
                    contentLayer.record { this@drawWithContent.drawContent() }
                    drawLayer(contentLayer)
                } else Modifier

            Box(
                Modifier
                    .fillMaxSize()
                    .padding(bottom = if (dynamicHomeScreen) 0.dp else padding.calculateBottomPadding())
                    .then(recordContent)
            ) {
            val movie = selected
            when {
                selectedProviderContent != null -> ProviderContentScreen(
                    item = selectedProviderContent!!,
                    manager = providerManager,
                    isSaved = providerWatchlist.any { it.provider.value == selectedProviderContent!!.provider.value && it.link == selectedProviderContent!!.link },
                    onToggleSaved = { toggleProviderWatchlist(selectedProviderContent!!) },
                    onBack = { selectedProviderContent = null },
                    onRelated = { selectedProviderContent = it },
                    onStoryVisibilityChanged = { storyVisible = it },
                )
                movie != null -> MovieDetails(
                    movie = movie,
                    onBack = back,
                    isSaved = movie.id in saved,
                    onSave = {
                        saved = if (movie.id in saved) saved - movie.id else saved + movie.id
                        val savedIds = org.json.JSONArray().apply { saved.forEach(::put) }
                        libraryPreferences.edit().putString("items", savedIds.toString()).apply()
                    },
                    manager = providerManager,
                    onProviderSelect = { selectedProviderContent = it },
                    onStoryVisibilityChanged = { storyVisible = it },
                )
                collection != null -> Column(Modifier.statusBarsPadding()) {
                    PageHeader(collection.orEmpty(), back)
                    MovieGrid(if (collection == "Discover") movies.reversed() else movies) { selected = it }
                }
                selectedGenre != null -> {
                    val genre = selectedGenre!!
                    screenStateHolder.SaveableStateProvider("provider-catalog-${genre["provider"]}:${genre["filter"]}") {
                        ProviderGenreScreen(providerManager, genre, onBack = back, onSelect = { selectedProviderContent = it })
                    }
                }
                tab == Tab.TV -> IptvScreen()
                tab == Tab.Downloads -> NativeDownloadsScreen()
                tab == Tab.Settings -> NativeSettings(
                    providerManager,
                    appUpdates,
                    showContinueWatching = watchHistory.enabled,
                    setContinueWatching = playbackProgress::setEnabled,
                    refresh = { refresh++; providerRefresh++; tab = Tab.Home },
                    openProviderManager = providerManagerPage,
                )
                tab == Tab.Watchlist -> WatchlistScreen(movies.filter { it.id in saved }, providerWatchlist,
                    onMovie = { selected = it }, onProvider = { selectedProviderContent = it })
                tab == Tab.Search -> screenStateHolder.SaveableStateProvider("title-search") {
                    SearchScreen(
                        query = query,
                        onQuery = { query = it },
                        manager = providerManager,
                        popularMovies = movies,
                        onSelectMovie = { selected = it },
                        onProviderSelect = { selectedProviderContent = it },
                        onOpenSettings = {
                            providerManagerPage = false
                            tab = Tab.Settings
                        },
                    )
                }
                providersReady -> screenStateHolder.SaveableStateProvider("provider-home-$activeProviderValue") {
                    ProviderHomeScreen(
                        providerManager,
                        providerRepository.installedProviders().firstOrNull { it.value == activeProviderValue },
                        providerRefresh,
                        onSelect = { selectedProviderContent = it },
                        onSelectGenre = { collection = null; selectedGenre = it },
                        onOpenSettings = { tab = Tab.Settings },
                        continueWatching = continueWatching,
                        dynamicHomeScreen = dynamicHomeScreen,
                        onHeroArtwork = { heroArtwork = it },
                    )
                }
                providerLoadError == null || (loading && movies.isEmpty()) -> ProviderHomeLoadingSkeleton()
                movies.isNotEmpty() -> HomeScreen(
                    movies,
                    onSelect = { selected = it },
                    onCollection = { collection = it },
                    continueWatching = continueWatching,
                    dynamicHomeScreen = dynamicHomeScreen,
                    onHeroArtwork = { heroArtwork = it },
                )
                else -> Column(Modifier.align(Alignment.Center).padding(24.dp)) {
                    Text(providerLoadError ?: error.orEmpty())
                    Button(onClick = {
                        providerInitAttempt++
                        refresh++
                    }) { Text("Retry providers") }
                }
            }
            if (tab == Tab.Home && selected == null && selectedProviderContent == null &&
                selectedGenre == null && collection == null) {
                HomeActions({ drawerOpen = true }, { tab = Tab.Search })
            }
            if (storyVisible) {
                Box(
                    Modifier.align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(WindowInsets.statusBars.asPaddingValues().calculateTopPadding())
                        .background(Color.Black),
                )
            }
            androidx.compose.ui.viewinterop.AndroidView(
                factory = { providerRuntime.createWebView(it) },
                modifier = Modifier.size(1.dp).alpha(0f),
                update = {},
            )
            if (!showSplash) ProviderChallengeDialog(providerRuntime)
        } }
        ProviderDrawerPanel(
            visible = drawerOpen,
            providers = providerRepository.installedProviders(),
            selectedProvider = activeProviderValue,
            dynamicHomeScreen = dynamicHomeScreen,
            amoled = amoled,
            backdrop = drawerBackdropLayer.takeIf { supportsBlur && dynamicHomeScreen },
            origin = drawerBackdropOrigin,
            palette = homePalette,
            onClose = { drawerOpen = false },
            onSelectProvider = { provider ->
                activeProviderValue = provider.value
                prefs.edit().putString("activeProvider", provider.value).apply()
                drawerOpen = false
                providerRefresh++
            },
            onSelectTv = { drawerOpen = false; tab = Tab.TV },
            onSelectDownloads = { drawerOpen = false; tab = Tab.Downloads },
            onSelectSettings = { drawerOpen = false; providerManagerPage = false; tab = Tab.Settings },
            onManageProviders = { drawerOpen = false; tab = Tab.Settings; providerManagerPage = true },
        )
    }
    if (showSplash) {
        AirFlixSplashScreen(
            onSplashFinished = { showSplash = false },
            modifier = Modifier.fillMaxSize(),
        )
    }
    }
    }
}
