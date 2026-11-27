package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.statusBarsPadding
import coil.compose.AsyncImage
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.ProviderExtension
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.ResumeMedia
import dev.airflix.nativeapp.Source
import dev.airflix.nativeapp.SourceSubtitle
import dev.airflix.nativeapp.toContentRef
import dev.airflix.nativeapp.toJson
import org.json.JSONArray
import org.json.JSONObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull

private data class ProviderHomeSection(
    val provider: ProviderExtension,
    val catalogs: List<ProviderHomeCatalog>,
    val hasGenres: Boolean,
)

private data class ProviderHomeCatalog(
    val title: String,
    val posts: List<ProviderContentRef>,
    val filter: String,
    val genres: List<Map<String, Any?>>,
    val error: String = "",
)

internal data class StreamTarget(
    val title: String, val link: String, val type: String,
    val group: String = "", val image: String = "", val description: String = "",
    val directMedia: Source? = null,
    val durationLabel: String = "",
)

private fun Map<String, Any?>.watchTarget(group: String, type: String, fallback: String): StreamTarget? {
    val address = text("link").ifBlank { text("sourceLink") }.ifBlank { text("url") }
    if (address.isBlank()) return null
    val uri = Uri.parse(address)
    val extension = uri.lastPathSegment.orEmpty().substringAfterLast('.', "").lowercase()
    val direct = uri.scheme.equals("magnet", true) || (uri.scheme in listOf("https", "http") &&
        (extension in setOf("m3u8", "mpd", "mp4", "m4v", "mkv", "webm", "torrent") ||
            text("type").lowercase() in setOf("hls", "m3u8", "dash", "mpd", "video/mp4")))
    return StreamTarget(text("title").ifBlank { text("name") }.ifBlank { fallback }, address,
        text("type").takeIf { it == "movie" || it == "series" } ?: type.ifBlank { "movie" },
        group, text("image"), text("description"),
        if (direct) asSource(0, address) else null,
        text("duration").takeIf { Regex("""(?:\d+:)?\d{1,3}:\d{2}""").matches(it) }.orEmpty())
}

@Composable
internal fun ProviderHomeScreen(
    manager: NativeProviderManager,
    activeProvider: ProviderExtension?,
    refresh: Int,
    onSelect: (ProviderContentRef) -> Unit,
    onSelectGenre: (Map<String, String>) -> Unit,
    onOpenSettings: () -> Unit,
    continueWatching: (@Composable () -> Unit)? = null,
    dynamicHomeScreen: Boolean = true,
    onHeroArtwork: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val enabledProvider = activeProvider?.takeUnless { it.disabled }
    var lastLoadedRefresh by rememberSaveable(enabledProvider) { mutableIntStateOf(-1) }
    val listState = rememberLazyListState()
    var section by remember(enabledProvider) {
        mutableStateOf(enabledProvider?.let { readProviderHomeCache(context, it) })
    }
    var loading by remember(enabledProvider, refresh) {
        mutableStateOf(enabledProvider != null && (lastLoadedRefresh != refresh || section == null))
    }
    var attempt by remember(enabledProvider) { mutableIntStateOf(0) }
    LaunchedEffect(manager, refresh, enabledProvider, attempt) {
        val provider = enabledProvider
        if (provider == null || (lastLoadedRefresh == refresh && section != null)) {
            loading = false
            return@LaunchedEffect
        }
        loading = true
        try {
            val previous = section
            val catalog = manager.getCatalog(provider)
            val pending = ProviderHomeSection(
                provider,
                catalog.map { item ->
                    val label = item["title"]?.toString()?.ifBlank { null } ?: "Movies"
                    val filter = item["filter"]?.toString().orEmpty()
                    val cachedPosts = previous?.catalogs?.firstOrNull { it.filter == filter }?.posts.orEmpty()
                    ProviderHomeCatalog(label, cachedPosts, filter, emptyList())
                },
                previous?.hasGenres ?: false,
            )
            section = pending
            val loadedCatalogs = pending.catalogs.map { row ->
                try {
                    val posts = manager.getPosts(provider, row.filter).map { ProviderContentRef(provider, it) }
                    row.copy(posts = posts)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    row.copy(error = failure.localizedMessage ?: "Provider is unavailable.")
                }
            }
            val hasGenres = try {
                manager.getGenres(provider).isNotEmpty()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                pending.hasGenres
            }
            val completed = pending.copy(catalogs = loadedCatalogs, hasGenres = hasGenres)
            section = completed
            saveProviderHomeCache(context, completed)
            lastLoadedRefresh = refresh
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            section = ProviderHomeSection(
                provider,
                listOf(ProviderHomeCatalog("Movies", emptyList(), "", emptyList(), failure.localizedMessage ?: "Provider is unavailable.")),
                false,
            )
        } finally {
            loading = false
        }
    }

    val featured = section?.catalogs?.firstNotNullOfOrNull { it.posts.firstOrNull() }
    var featuredMeta by remember(featured?.provider?.value, featured?.link) { mutableStateOf<Map<String, Any?>?>(null) }
    LaunchedEffect(featured?.provider?.value, featured?.link) {
        if (featured != null) {
            featuredMeta = runCatching { manager.getMeta(featured.provider, featured.link) }.getOrNull()
        }
    }
    val featureTitle = featuredMeta?.get("title")?.toString()?.takeUnless { it == "null" }
        ?.ifBlank { null } ?: featured?.title.orEmpty()
    val featureImage = listOf("background", "image", "poster")
        .firstNotNullOfOrNull { key -> featuredMeta?.get(key)?.toString()?.takeIf { it.startsWith("http") } }
        ?: featured?.image.orEmpty()
    LaunchedEffect(featureImage) {
        if (featureImage.isNotBlank()) onHeroArtwork?.invoke(featureImage)
    }
    val defaultBg = MaterialTheme.colorScheme.background
    val palette = if (dynamicHomeScreen) {
        rememberSynopsisPalette(featureImage, defaultBg)
    } else {
        remember(defaultBg) { SynopsisPalette(defaultBg, Color.White, 0.26f) }
    }
    Box(Modifier.fillMaxSize().background(if (dynamicHomeScreen) palette.wash else defaultBg)) {
        LazyColumn(state = listState, modifier = Modifier.springEdge().fillMaxSize(), contentPadding = PaddingValues(bottom = if (dynamicHomeScreen) 96.dp else 20.dp)) {
            if (featured != null) item(key = "home-cover") {
                ProviderHero(
                    image = featureImage,
                    title = featureTitle,
                    genres = featuredMeta.orEmpty().genreLabels(),
                    logo = featuredMeta?.text("logo") ?: featured.post.text("logo"),
                    imdbId = featuredMeta?.text("imdbId"),
                    palette = palette,
                    dynamicBg = dynamicHomeScreen,
                    onSelect = { onSelect(featured) },
                )
            }
            if (enabledProvider == null) item {
                Column(Modifier.fillMaxWidth().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("No providers installed", style = MaterialTheme.typography.titleLarge)
                    Text("Open Settings → Provider Manager to install providers.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (loading && featured == null) item(key = "home-cover") {
                if (section == null) ProviderHomeLoadingSkeleton() else HomeCoverSkeleton()
            }
            if (continueWatching != null) item(key = "continue-watching") { continueWatching() }
            items(listOfNotNull(section), key = { it.provider.value }) { section ->
                Column(Modifier.padding(top = 14.dp)) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (section.hasGenres) TextButton(
                            onClick = {
                                onSelectGenre(mapOf("provider" to section.provider.value, "title" to "Genres", "filter" to "__genres"))
                            },
                        ) { Text("Genres", color = if (dynamicHomeScreen) palette.accent else MaterialTheme.colorScheme.primary) }
                    }
                    section.catalogs.forEach { catalog ->
                        if (!loading && catalog.posts.isEmpty() && catalog.error.isBlank()) return@forEach
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 12.dp, top = 17.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val title = if (section.provider.value == "airflix" && catalog.title == "New") "Latest" else catalog.title
                            val openCatalog = {
                                onSelectGenre(mapOf("provider" to section.provider.value, "title" to title, "filter" to catalog.filter))
                            }
                            Text(
                                title,
                                Modifier.weight(1f).clickable(onClick = openCatalog).padding(vertical = 6.dp),
                                color = Color.White,
                                style = MaterialTheme.typography.titleLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            TextButton(onClick = openCatalog) {
                                Text("more", color = if (dynamicHomeScreen) palette.accent else Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (catalog.posts.isEmpty()) {
                        if (loading) HomePosterRowSkeleton()
                        else Row(
                            Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Couldn’t load this collection", Modifier.weight(1f), color = AirFlixMuted)
                            TextButton(onClick = {
                                lastLoadedRefresh = -1
                                attempt++
                            }) { Text("Retry") }
                        }
                    } else {
                        LazyRow(Modifier.springEdge(horizontal = true), contentPadding = PaddingValues(horizontal = 18.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            items(catalog.posts, key = { it.link }) { item ->
                                PosterCard(item.title, item.image) { onSelect(item) }
                            }
                        }
                    }
                }
            }
        }
    }
}
}

private fun readProviderHomeCache(
    context: android.content.Context,
    provider: ProviderExtension,
): ProviderHomeSection? = runCatching {
    val key = "${provider.source.author}:${provider.value}:${provider.version}"
    val raw = context.getSharedPreferences("provider-home-cache", 0).getString(key, null) ?: return null
    val json = JSONObject(raw)
    val catalogs = json.optJSONArray("catalogs") ?: JSONArray()
    val rows = (0 until catalogs.length()).mapNotNull { index ->
        val item = catalogs.optJSONObject(index) ?: return@mapNotNull null
        val posts = item.optJSONArray("posts") ?: JSONArray()
        val cachedPosts = (0 until posts.length()).mapNotNull { postIndex ->
            posts.optJSONObject(postIndex)?.toContentRef()?.copy(provider = provider)
        }
        ProviderHomeCatalog(
            title = item.optString("title", "Movies"),
            posts = cachedPosts,
            filter = item.optString("filter"),
            genres = emptyList(),
        )
    }
    ProviderHomeSection(provider, rows, json.optBoolean("hasGenres"))
}.getOrNull()

private fun saveProviderHomeCache(context: android.content.Context, section: ProviderHomeSection) {
    val key = "${section.provider.source.author}:${section.provider.value}:${section.provider.version}"
    val json = JSONObject().put("hasGenres", section.hasGenres).put("catalogs", JSONArray().apply {
        section.catalogs.forEach { catalog ->
            put(JSONObject()
                .put("title", catalog.title)
                .put("filter", catalog.filter)
                .put("posts", JSONArray().apply { catalog.posts.take(30).forEach { put(it.toJson()) } }))
        }
    })
    context.getSharedPreferences("provider-home-cache", 0).edit().putString(key, json.toString()).apply()
}

@Composable
internal fun ProviderSearchResults(
    query: String,
    manager: NativeProviderManager,
    providerValue: String? = null,
    onSelect: (ProviderContentRef) -> Unit,
    modifier: Modifier = Modifier,
) {
    val providers = manager.repository.installedProviders().filter { providerValue == null || it.value == providerValue }
    SearchMatches(query, manager, providers, includeCatalog = false, onProviderSelect = onSelect, modifier = modifier)

}

@Composable
internal fun ProviderContentScreen(
    item: ProviderContentRef,
    manager: NativeProviderManager,
    isSaved: Boolean,
    onToggleSaved: () -> Unit,
    onBack: () -> Unit,
    onRelated: (ProviderContentRef) -> Unit,
    onStoryVisibilityChanged: (Boolean) -> Unit = {},
) {
    var metadata by remember(item.provider.value, item.link) { mutableStateOf<Map<String, Any?>?>(null) }
    var error by remember(item.provider.value, item.link) { mutableStateOf("") }
    var episodesByLink by remember(item.provider.value, item.link) { mutableStateOf(emptyMap<String, List<Map<String, Any?>>>()) }
    var metadataRequest by remember(item) { mutableIntStateOf(0) }
    var downloadTarget by remember(item) { mutableStateOf<StreamTarget?>(null) }
    var storyOpen by remember(item) { mutableStateOf(false) }
    LaunchedEffect(storyOpen) { onStoryVisibilityChanged(storyOpen) }
    DisposableEffect(item) { onDispose { onStoryVisibilityChanged(false) } }
    val openPlayer = LocalProviderWatch.current
    val groups = metadata?.let { it.rows("linkList").ifEmpty { it.rows("links") } }.orEmpty()
    var selectedIndex by rememberSaveable(item.provider.value, item.link) { mutableIntStateOf(0) }
    val index = selectedIndex.takeIf { it in groups.indices } ?: 0
    val group = groups.getOrNull(index)
    val season = group?.seasonLink().orEmpty()
    var episodeRequest by remember(item, season) { mutableIntStateOf(0) }
    var episodeError by remember(item, season) { mutableStateOf("") }
    LaunchedEffect(item, season, episodeRequest) {
        if (season.isBlank() || season in episodesByLink) return@LaunchedEffect
        episodeError = ""
        try {
            val rows = manager.getEpisodes(item.provider, season)
            episodesByLink = episodesByLink + (season to rows)
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (failure: Exception) {
            episodeError = failure.localizedMessage ?: "Could not load episodes."
        }
    }
    val cards = remember(group, index, episodesByLink, metadata) {
        group?.playableTargets(index, metadata?.text("type").orEmpty(), episodesByLink).orEmpty()
    }
    val storyIdentity = remember(item, metadata) {
        val info = metadata.orEmpty()
        val post = item.post
        TmdbStoryIdentity(
            tmdbId = info.text("tmdbId").ifBlank { info.text("tmdb_id") }
                .ifBlank { post["tmdbId"]?.toString().orEmpty() }.ifBlank { post["tmdb_id"]?.toString().orEmpty() },
            imdbId = info.text("imdbId").ifBlank { info.text("imdb_id") }
                .ifBlank { post["imdbId"]?.toString().orEmpty() }.ifBlank { post["imdb_id"]?.toString().orEmpty() },
            type = info.text("type").ifBlank { post["type"]?.toString().orEmpty() },
        )
    }
    val artwork = item.image.ifBlank {
        metadata.orEmpty().text("poster").ifBlank { metadata.orEmpty().text("image") }
            .ifBlank { metadata.orEmpty().text("background") }
    }
    val playbackItem = if (artwork == item.image) item else item.copy(post = item.post + ("image" to artwork))
    val startPlayback: (StreamTarget) -> Unit = { target ->
        openPlayer(ProviderWatchRequest(playbackItem, target, manager, groups, episodesByLink,
            metadata?.text("type").orEmpty(), metadata?.text("synopsis").orEmpty(),
            isSaved, onToggleSaved, onRelated))
    }

    downloadTarget?.let { target ->
        EpisodeDownloadPicker(playbackItem, target, manager) { downloadTarget = null }
    }
    LaunchedEffect(item, metadataRequest) {
        error = ""
        try {
            metadata = manager.getMeta(item.provider, item.link)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (failure: Exception) {
            error = failure.localizedMessage ?: "Could not load title details."
        }
    }
    val providerName = item.provider.displayName.ifBlank { item.provider.value }
    val detailsFailure = if (error.contains("no seasons", ignoreCase = true)) {
        "$providerName didn’t return any seasons for this show."
    } else {
        "$providerName couldn’t load details for this title. Try again in a moment."
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (metadata == null) {
            if (error.isBlank()) {
                SynopsisSkeleton(onBack)
            } else {
                Column(Modifier.fillMaxSize().statusBarsPadding()) {
                    PageHeader(item.title.ifBlank { "Title details" }, onBack)
                    LibraryEmptyState(
                        R.drawable.provider_refresh, "Couldn’t load title details", detailsFailure, Modifier.fillMaxSize(),
                        action = { TextButton(onClick = { metadataRequest++ }) { Text("Retry") } },
                    )
                }
            }
        }
        if (metadata != null) {
            val info = metadata.orEmpty()
            val backdrop = listOf("background", "image", "poster").firstNotNullOfOrNull { key ->
                info.text(key).takeIf { it.startsWith("http") }
            } ?: item.image
            val details = listOf(item.provider.displayName, info.text("year")) + info.genreLabels() +
                listOfNotNull(info.text("rating").takeIf(String::isNotBlank)?.let { "$it Rating" })
            val firstCard = cards.firstOrNull()

            SynopsisPage(
                artwork = backdrop,
                title = info.text("title").ifBlank { item.title },
                onBack = onBack,
                fallbackArtwork = item.image,
                logo = info.text("logo").ifBlank { item.post.text("logo") },
                imdbId = info.text("imdbId").ifBlank { info.text("imdb_id") },
                details = details,
                onPlay = firstCard?.let { card -> { startPlayback(card) } },
                playLabel = "Watch ${info.text("title").ifBlank { item.title }}",
                secondaryAction = SynopsisAction(R.drawable.ic_explore, "Explore") { storyOpen = true },
                saved = isSaved,
                onSave = onToggleSaved,
                onRefresh = { metadataRequest++ },
                onExplore = { storyOpen = true },
            ) { palette ->
                item(key = "search-synopsis-content") {
                    if (error.isNotBlank()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(detailsFailure, Modifier.weight(1f), color = AirFlixMuted)
                            TextButton(onClick = { metadataRequest++ }) { Text("Retry") }
                        }
                    }
                    SynopsisExtendedDetails(
                        title = info.text("title").ifBlank { item.title },
                        imdbId = info.text("imdbId").ifBlank { info.text("imdb_id") },
                        type = info.text("type").ifBlank { item.post.text("type") }.ifBlank { "movie" },
                        year = info.text("year"),
                        overview = info.text("synopsis").ifBlank { info.text("description") },
                        palette = palette,
                        trailerUrl = info.text("trailerUrl").takeIf { it.startsWith("http") },
                        onTrailerPlay = { trailer ->
                            startPlayback(StreamTarget("Trailer", trailer, "movie", directMedia = Source("Trailer", trailer)))
                        },
                    )
                    Column(Modifier.padding(horizontal = 20.dp)) {
                        Text("Links", Modifier.padding(top = 18.dp, bottom = 8.dp), color = Color.White,
                            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (groups.isEmpty()) {
                            Text("$providerName has no playable links for this title.", Modifier.padding(vertical = 12.dp), color = AirFlixMuted)
                        } else {
                            LinkGroupSelector(groups.mapIndexed { i, row -> row.groupLabel(i) }, index, palette) { selectedIndex = it }
                        }
                    }
                }
                if (season.isNotBlank() && season !in episodesByLink) {
                    item(key = "search-synopsis-episodes-loading") {
                        if (episodeError.isBlank()) {
                            SynopsisEpisodeSkeleton()
                        } else {
                            LibraryEmptyState(
                                R.drawable.provider_refresh, "Couldn’t load episodes",
                                "$providerName couldn’t load episodes for this season.", Modifier.fillMaxWidth(),
                                action = { TextButton(onClick = { episodeRequest++ }) { Text("Retry episodes") } },
                            )
                        }
                    }
                } else if (group != null && cards.isEmpty()) {
                    item(key = "search-synopsis-no-cards") {
                        Text(
                            if (season.isNotBlank()) "No episodes available for this season." else "No playable links in this group.",
                            Modifier.padding(20.dp), color = AirFlixMuted,
                        )
                    }
                }
                items(cards, key = { it.link }) { card ->
                    SynopsisLinkCard(card, group?.text("quality").orEmpty(), download = { downloadTarget = card }) { startPlayback(card) }
                }
                item(key = "search-synopsis-cast") {
                    val cast = remember(metadata) { providerCast(metadata?.get("cast")) }
                    Column(Modifier.padding(horizontal = 20.dp)) { CastCards(cast) }
                }
            }
        }
        if (storyOpen) {
            val info = metadata.orEmpty()
            TmdbStoryDialog(
                storyIdentity,
                info.text("title").ifBlank { item.title },
                info.text("synopsis").ifBlank { info.text("description") },
                info.text("background").ifBlank { info.text("image") }.ifBlank { item.image },
            ) { storyOpen = false }
        }
    }
}

private fun Map<String, Any?>.genreLabels(): List<String> {
    for (field in listOf("genre", "genres", "tags")) {
        val values = when (val raw = this[field]) {
            is List<*> -> raw
            is String -> raw.split(",")
            else -> continue
        }
        val labels = values.mapNotNull { value ->
            val label = if (value is Map<*, *>) value["title"] ?: value["name"] else value
            label?.toString()?.trim()?.takeIf { it.isNotBlank() }
        }
        if (labels.isNotEmpty()) return labels.distinct().take(3)
    }
    return emptyList()
}

private fun Map<String, Any?>.groupLabel(index: Int) = text("title").ifBlank { "Link ${index + 1}" }

private fun Map<String, Any?>.seasonLink() = text("episodesLink").ifBlank { text("episodeLink") }

private fun Map<String, Any?>.playableTargets(
    index: Int, type: String, episodes: Map<String, List<Map<String, Any?>>>,
): List<StreamTarget> {
    val name = groupLabel(index)
    val season = seasonLink()
    val direct = rows("directLinks").ifEmpty { rows("sources") }
    return buildList {
        episodes[season].orEmpty().mapNotNullTo(this) { it.watchTarget(name, "series", "Episode") }
        direct.mapNotNullTo(this) { it.watchTarget(name, type, name) }
        if (season.isBlank() && direct.isEmpty()) watchTarget(name, type, name)?.let(::add)
    }.distinctBy { it.link }
}

internal class ProviderWatchRequest(
    val item: ProviderContentRef,
    val initial: StreamTarget,
    val manager: NativeProviderManager,
    val groups: List<Map<String, Any?>>,
    val loadedEpisodes: Map<String, List<Map<String, Any?>>>,
    val type: String,
    val synopsis: String,
    val saved: Boolean,
    val save: () -> Unit,
    val related: (ProviderContentRef) -> Unit,
    val restoreDetails: Boolean = false,
)

@Composable
internal fun ProviderWatchScreen(request: ProviderWatchRequest, close: () -> Unit) {
    val item = request.item
    val provider = item.provider
    val manager = request.manager
    var selected by remember { mutableStateOf(request.initial) }
    var retry by remember { mutableIntStateOf(0) }
    var groups by remember { mutableStateOf(request.groups) }
    var synopsis by remember { mutableStateOf(request.synopsis) }
    var episodes by remember { mutableStateOf(request.loadedEpisodes) }
    val resumeKey = "provider:${provider.source.author}:${provider.value}:${selected.link}"
    var source by remember(selected, retry) {
        mutableStateOf(Source(selected.title, "", resumeKey = resumeKey, mediaTitle = selected.title))
    }
    var status by remember(selected, retry) { mutableStateOf("Finding streams…") }
    var resolving by remember(selected, retry) { mutableStateOf(true) }
    LaunchedEffect(selected, retry) {
        try {
            var target = selected
            if (request.restoreDetails && selected == request.initial) {
                val refreshed = withTimeoutOrNull(6_000) {
                    try {
                        val info = manager.getMeta(provider, item.link)
                        groups = info.rows("linkList").ifEmpty { info.rows("links") }
                        synopsis = info.text("synopsis").ifBlank { info.text("description") }
                        val season = groups.firstOrNull { it.text("title") == selected.group }?.seasonLink().orEmpty()
                        if (season.isNotBlank() && season !in episodes) {
                            episodes = episodes + (season to manager.getEpisodes(provider, season))
                        }
                        groups.flatMapIndexed { index, group -> group.playableTargets(index, request.type, episodes) }
                            .firstOrNull { it.link == selected.link }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                }
                if (refreshed != null) target = refreshed
            }
            source = resolveEpisode(provider, target, manager) { status = it }
            status = ""
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            status = error.localizedMessage ?: "Could not open this episode."
        } finally {
            resolving = false
        }
    }
    LaunchedEffect(source.url.isNotBlank(), groups) {
        if (source.url.isBlank()) return@LaunchedEffect
        for (group in groups) {
            val link = group.seasonLink()
            if (link.isBlank() || link in episodes) continue
            try {
                val rows = manager.getEpisodes(provider, link)
                episodes = episodes + (link to rows)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Other seasons can still play when one season is unavailable.
            }
        }
    }
    val choices = remember(groups, episodes, selected.group) {
        val all = groups.flatMapIndexed { index, group ->
            group.playableTargets(index, request.type, episodes)
        }.distinctBy { it.link }
        if (selected.type == "series" && selected.group.isNotBlank())
            all.filter { it.group == selected.group }.ifEmpty { all }
        else all
    }
    var saved by remember { mutableStateOf(request.saved) }
    WatchScreen(source = source, close = close, changeSource = { source = it }, status = status,
        resolving = resolving, retryExtraction = { retry++ }, title = item.title,
        provider = provider.displayName, art = item.image, synopsis = synopsis,
        saved = saved, onSave = { request.save(); saved = !saved }, choices = choices,
        current = selected, select = { selected = it },
        loadRelated = if (choices.size <= 1) suspend {
            val catalog = manager.getCatalog(provider).firstOrNull()
            manager.getPosts(provider, catalog?.text("filter").orEmpty())
                .map { ProviderContentRef(provider, it) }
                .filter { it.link.isNotBlank() && it.link != item.link }
                .distinctBy { it.link }.take(15)
        } else null,
        onRelated = { close(); request.related(it) },
        resumeMedia = remember(item, selected) {
            ResumeMedia.Provider(item, selected.title, selected.link, selected.type, selected.group, selected.directMedia?.type)
        })
}

internal suspend fun resolveEpisode(
    provider: ProviderExtension, target: StreamTarget, manager: NativeProviderManager,
    onStatus: (String) -> Unit,
): Source {
    val resumeKey = "provider:${provider.source.author}:${provider.value}:${target.link}"
    target.directMedia?.let { media ->
        return media.copy(resumeKey = resumeKey, mediaTitle = target.title)
    }
    val providers = listOf(provider) + manager.repository.installedProviders().filterNot {
        it.value == provider.value && it.source.author == provider.source.author
    }
    var failure = "No streams available for this link."
    for (candidate in providers) {
        onStatus("Finding streams on ${candidate.displayName}…")
        try {
            val streams = manager.getStreams(candidate, target.link, target.type).mapIndexed { index, row ->
                val stream = row.asSource(index, target.link)
                stream.copy(label = "${candidate.displayName} · ${stream.label}")
            }.filter { Uri.parse(it.url).scheme?.lowercase() in setOf("http", "https", "magnet") }
                .distinctBy { it.url to it.headers }
                .sortedBy { it.isTorrent }
            android.util.Log.i("AirFlixPlayback", "Extractor ${candidate.value} returned ${streams.size} playable candidates")
            if (streams.isEmpty()) continue
            val preferred = streams.first()
            return preferred.copy(
                resumeKey = resumeKey,
                mediaTitle = target.title, alternatives = streams,
            )
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (e: Exception) {
            failure = e.localizedMessage ?: failure
        }
    }
    error(failure)
}

private fun Map<String, Any?>.rows(key: String): List<Map<String, Any?>> =
    (this[key] as? List<*>)?.mapNotNull { it.asProviderMap() }.orEmpty()

private fun Any?.asProviderMap(): Map<String, Any?>? = (this as? Map<*, *>)?.entries?.associate { it.key.toString() to it.value }

private fun Map<String, Any?>.text(key: String): String = this[key]?.toString()?.takeUnless { it == "null" }.orEmpty()

private fun Map<String, Any?>.asSource(index: Int, baseUrl: String): Source {
    val rawLink = text("link").ifBlank { text("url") }.ifBlank { text("uri") }.ifBlank { text("streamUrl") }.ifBlank { text("sourceLink") }
    val link = normalizeProviderUrl(rawLink, baseUrl)
    val headers = (this["headers"] as? Map<*, *>)?.entries
        ?.associate { it.key.toString() to it.value.toString() }.orEmpty()
    val subtitles = (this["subtitles"] as? List<*>)?.mapNotNull { item ->
        val subtitle = item.asProviderMap() ?: return@mapNotNull null
        val uri = normalizeProviderUrl(subtitle.text("uri").ifBlank { subtitle.text("url") }.ifBlank { subtitle.text("link") }, baseUrl)
        if (uri.isBlank()) null else SourceSubtitle(
            title = subtitle.text("title").ifBlank { "Subtitle" },
            language = subtitle.text("language"),
            mimeType = subtitle.text("type").ifBlank { subtitle.text("mimeType") },
            url = uri,
        )
    }.orEmpty()
    val label = listOf(
        text("server").ifBlank { text("provider") }.ifBlank { text("source") },
        text("quality").takeIf { it.isNotBlank() }?.let { quality ->
            if (quality.endsWith("p", true) || quality.any { !it.isDigit() }) quality else "${quality}p"
        },
        text("tag"),
    )
        .filter { !it.isNullOrBlank() }.joinToString(" · ").ifBlank { "Stream ${index + 1}" }
    val streamType = text("type").ifBlank {
        when {
            link.substringBefore('?').endsWith(".m3u8", true) -> "hls"
            link.substringBefore('?').endsWith(".mpd", true) -> "dash"
            else -> ""
        }
    }
    return Source(label, link, headers, subtitles, streamType)
}

private fun normalizeProviderUrl(value: String, baseUrl: String): String = runCatching {
    val trimmed = value.trim()
    when {
        trimmed.isBlank() -> ""
        trimmed.startsWith("//") -> "https:$trimmed"
        trimmed.startsWith("data:", true) -> trimmed
        trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true) -> trimmed
        else -> java.net.URI(baseUrl).resolve(trimmed).toString()
    }
}.getOrDefault(value.trim())

