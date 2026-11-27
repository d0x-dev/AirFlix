package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.webkit.WebView
import android.webkit.WebChromeClient
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.compose.ui.graphics.toArgb
import coil.compose.AsyncImage
import dev.airflix.nativeapp.fetchJson
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.util.Locale

private const val STORY_KEY = "426a40c5472a731b577da9abc723b103"
private const val STORY_API = "https://api.themoviedb.org/3"
private const val STORY_IMAGES = "https://image.tmdb.org/t/p/"
private val storyCache = mutableMapOf<String, Pair<Long, TmdbStoryData>>()

internal data class TmdbStoryIdentity(val tmdbId: String = "", val imdbId: String = "", val type: String = "movie")
private data class TmdbStoryData(
    val id: String, val tv: Boolean, val title: String, val tagline: String, val overview: String,
    val backdrops: List<String>, val trailerKey: String, val trailerName: String, val releaseDate: String,
    val runtime: Int, val rating: Double, val votes: Int, val certification: String, val status: String,
    val language: String, val genres: List<String>, val keywords: List<String>, val creators: List<String>,
    val companies: List<String>, val countries: List<String>, val networks: List<String>,
    val cast: List<StoryCast>, val collectionTitle: String, val collection: List<StoryItem>, val trendingRank: Int?,
)
private data class StoryCast(val id: String, val name: String, val role: String, val image: String)
private data class StoryItem(val id: String, val title: String, val subtitle: String, val image: String)

private fun JSONObject.storyText(key: String) = optString(key).takeUnless { it == "null" }.orEmpty()
private fun JSONObject.storyRows(key: String): List<JSONObject> {
    val array = optJSONArray(key) ?: return emptyList()
    return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
}
private fun storyImage(path: String, size: String = "w780") =
    path.takeIf(String::isNotBlank)?.let { STORY_IMAGES + size + it }.orEmpty()

private suspend fun loadTmdbStory(identity: TmdbStoryIdentity): TmdbStoryData {
    var type = if (identity.type.equals("series", true) || identity.type.equals("tv", true)) "tv" else "movie"
    val cacheKey = type + ":" + identity.tmdbId + ":" + identity.imdbId
    synchronized(storyCache) {
        storyCache[cacheKey]?.takeIf { System.currentTimeMillis() - it.first < 86_400_000 }?.let { return it.second }
    }
    var id = identity.tmdbId.toLongOrNull()?.takeIf { it > 0 }?.toString().orEmpty()
    if (id.isBlank()) {
        require(identity.imdbId.matches(Regex("tt[0-9]+"))) { "This title has no IMDb or TMDB ID." }
        val found = fetchJson(STORY_API + "/find/" + identity.imdbId + "?api_key=" + STORY_KEY + "&external_source=imdb_id&language=en-US")
        val preferred = if (type == "tv") "tv_results" else "movie_results"
        var match = found.optJSONArray(preferred)?.optJSONObject(0)
        if (match == null) {
            type = if (type == "tv") "movie" else "tv"
            match = found.optJSONArray(if (type == "tv") "tv_results" else "movie_results")?.optJSONObject(0)
        }
        id = match?.storyText("id").orEmpty()
        require(id.isNotBlank()) { "TMDB could not match this IMDb ID." }
    }
    val tv = type == "tv"
    val append = if (tv) "aggregate_credits,content_ratings,keywords,external_ids,images,videos"
        else "credits,release_dates,keywords,external_ids,images,videos"
    val details = fetchJson(STORY_API + "/" + type + "/" + id + "?api_key=" + STORY_KEY +
        "&language=en-US&include_image_language=en%2Cnull&append_to_response=" + append)
    val credits = details.optJSONObject(if (tv) "aggregate_credits" else "credits")
    val cast = credits?.storyRows("cast").orEmpty().take(16).map { person ->
        val role = if (tv) person.storyRows("roles").firstOrNull()?.storyText("character").orEmpty() else person.storyText("character")
        StoryCast(person.storyText("id"), person.storyText("name"), role, storyImage(person.storyText("profile_path"), "w342"))
    }
    val crew = credits?.storyRows("crew").orEmpty()
    val creators = if (tv) details.storyRows("created_by").map { it.storyText("name") }
        else crew.filter { it.storyText("job") == "Director" }.map { it.storyText("name") }
    val keywordData = details.optJSONObject("keywords")
    val keywords = (if (tv) keywordData?.storyRows("results") else keywordData?.storyRows("keywords"))
        .orEmpty().map { it.storyText("name") }.take(10)
    val videos = details.optJSONObject("videos")?.storyRows("results").orEmpty()
        .filter { it.storyText("site") == "YouTube" && it.storyText("key").isNotBlank() }
    val trailer = videos.firstOrNull { it.storyText("type") == "Trailer" && it.optBoolean("official") }
        ?: videos.firstOrNull { it.storyText("type") == "Trailer" }
        ?: videos.firstOrNull { it.storyText("type") == "Teaser" } ?: videos.firstOrNull()
    val releases = details.optJSONObject("release_dates")?.storyRows("results").orEmpty()
    val usRelease = releases.firstOrNull { it.storyText("iso_3166_1") == "US" } ?: releases.firstOrNull()
    val certification = if (tv) {
        val ratings = details.optJSONObject("content_ratings")?.storyRows("results").orEmpty()
        (ratings.firstOrNull { it.storyText("iso_3166_1") == "US" } ?: ratings.firstOrNull())?.storyText("rating").orEmpty()
    } else usRelease?.storyRows("release_dates")?.firstOrNull { it.storyText("certification").isNotBlank() }?.storyText("certification").orEmpty()
    val paths = (listOf(details.storyText("backdrop_path")) +
        details.optJSONObject("images")?.storyRows("backdrops").orEmpty().map { it.storyText("file_path") })
        .filter(String::isNotBlank).distinct().take(10)
    val collectionId = details.optJSONObject("belongs_to_collection")?.storyText("id").orEmpty()
    val collectionData = if (!tv && collectionId.isNotBlank())
        runCatching { fetchJson(STORY_API + "/collection/" + collectionId + "?api_key=" + STORY_KEY + "&language=en-US") }.getOrNull()
    else null
    val collection = if (tv) details.storyRows("seasons").filter { it.optInt("season_number") > 0 }.map { season ->
        val count = season.optInt("episode_count")
        StoryItem(season.storyText("id"), season.storyText("name"), if (count > 0) count.toString() + " episodes" else "", storyImage(season.storyText("poster_path"), "w342"))
    } else collectionData?.storyRows("parts").orEmpty().map { part ->
        StoryItem(part.storyText("id"), part.storyText("title"), part.storyText("release_date").take(4), storyImage(part.storyText("poster_path"), "w342"))
    }
    val trendingRows = runCatching { fetchJson(STORY_API + "/trending/" + type + "/week?api_key=" + STORY_KEY + "&language=en-US") }
        .getOrNull()?.storyRows("results").orEmpty()
    val rank = trendingRows.indexOfFirst { it.storyText("id") == id }.let { if (it >= 0) it + 1 else null }
    val story = TmdbStoryData(
        id, tv, details.storyText(if (tv) "name" else "title"), details.storyText("tagline"), details.storyText("overview"),
        paths.map { storyImage(it) }, trailer?.storyText("key").orEmpty(), trailer?.storyText("name").orEmpty(),
        details.storyText(if (tv) "first_air_date" else "release_date"),
        if (tv) details.optJSONArray("episode_run_time")?.optInt(0) ?: 0 else details.optInt("runtime"),
        details.optDouble("vote_average"), details.optInt("vote_count"), certification, details.storyText("status"),
        details.storyText("original_language").uppercase(Locale.ROOT), details.storyRows("genres").map { it.storyText("name") },
        keywords, creators.distinct().take(5), details.storyRows("production_companies").map { it.storyText("name") }.take(6),
        details.storyRows("production_countries").map { it.storyText("name") }.take(5), details.storyRows("networks").map { it.storyText("name") }.take(5),
        cast, collectionData?.storyText("name") ?: details.optJSONObject("belongs_to_collection")?.storyText("name").orEmpty(),
        collection, rank,
    )
    synchronized(storyCache) { storyCache[cacheKey] = System.currentTimeMillis() to story }
    return story
}

@Composable
internal fun StoryAction(identity: TmdbStoryIdentity, onClick: () -> Unit) {
    if (identity.tmdbId.toLongOrNull()?.let { it > 0 } == true || identity.imdbId.matches(Regex("tt[0-9]+")))
        TextButton(onClick = onClick) { Text("Explore", color = Color.White) }
}

@Composable
internal fun TmdbStoryDialog(identity: TmdbStoryIdentity, fallbackTitle: String, fallbackOverview: String, fallbackBackdrop: String, onClose: () -> Unit) {
    var attempt by remember(identity) { mutableIntStateOf(0) }
    var story by remember(identity, attempt) { mutableStateOf<TmdbStoryData?>(null) }
    var error by remember(identity, attempt) { mutableStateOf("") }
    var loading by remember(identity, attempt) { mutableStateOf(true) }
    LaunchedEffect(identity, attempt) {
        loading = true
        story = null
        error = ""
        try { story = loadTmdbStory(identity) }
        catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
        catch (failure: Exception) { error = failure.localizedMessage ?: "TMDB details are unavailable." }
        finally { loading = false }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val dialogView = LocalView.current
        val dialogWindow = (dialogView.parent as? DialogWindowProvider)?.window
        SideEffect {
            dialogWindow?.let { window ->
                WindowCompat.setDecorFitsSystemWindows(window, false)
                window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.Black.toArgb()))
                window.decorView.setBackgroundColor(Color.Black.toArgb())
                window.statusBarColor = Color.Black.toArgb()
                window.navigationBarColor = Color.Black.toArgb()
                WindowInsetsControllerCompat(window, window.decorView).apply {
                    isAppearanceLightStatusBars = false
                    isAppearanceLightNavigationBars = false
                }
            }
        }
        Surface(Modifier.fillMaxSize(), shape = RoundedCornerShape(0.dp), color = Color.Black) {
            val data = story
            if (data == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(Modifier.padding(28.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (loading) CircularProgressIndicator(color = Color.White)
                        else {
                            Text("Story unavailable", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.Bold)
                            Text(error, color = AirFlixMuted)
                            TextButton(onClick = { attempt++ }) { Text("Try again", color = Color.White) }
                        }
                    }
                    TextButton(onClick = onClose, modifier = Modifier.align(Alignment.TopEnd).statusBarsPadding().padding(10.dp)) {
                        AirFlixIcon("close", size = 20.dp, color = Color.White)
                    }
                }
            } else StoryPages(data, fallbackTitle, fallbackOverview, fallbackBackdrop, onClose)
        }
    }
}

private data class StoryTab(val title: String)
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun StoryPages(data: TmdbStoryData, fallbackTitle: String, fallbackOverview: String, fallbackBackdrop: String, onClose: () -> Unit) {
    val pages = buildList {
        add(StoryTab("About"))
        if (data.trailerKey.isNotBlank()) add(StoryTab("Trailer"))
        if (data.cast.isNotEmpty()) add(StoryTab("Cast"))
        add(StoryTab("Facts"))
        if (data.collection.isNotEmpty()) add(StoryTab(if (data.tv) "Seasons" else "Collection"))
    }
    val pager = rememberPagerState(pageCount = { pages.size })
    val pagerScope = rememberCoroutineScope()
    var backdropIndex by remember(data.id) { mutableIntStateOf(0) }
    val backdrops = (data.backdrops + fallbackBackdrop).filter(String::isNotBlank).distinct()
    LaunchedEffect(backdrops) {
        if (backdrops.size > 1) while (true) { delay(5_000); backdropIndex = (backdropIndex + 1) % backdrops.size }
    }
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            pages.forEachIndexed { index, _ ->
                Box(Modifier.weight(1f).height(5.dp).clip(RoundedCornerShape(4.dp))
                    .clickable { pagerScope.launch { pager.animateScrollToPage(index) } }
                    .background(if (index == pager.currentPage) Color.White else Color.White.copy(alpha = .24f)))
            }
            TextButton(onClick = onClose) { AirFlixIcon("close", size = 20.dp, color = Color.White) }
        }
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize()) { page ->
            val pageTitle = pages[page].title
            LazyColumn(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(14.dp), contentPadding = PaddingValues(bottom = 36.dp)) {
                when (pageTitle) {
                    "About" -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            backdrops.getOrNull(backdropIndex)?.let {
                                AsyncImage(it, null, Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(24.dp)), contentScale = ContentScale.Crop)
                            }
                            Text(data.title.ifBlank { fallbackTitle }, color = Color.White, fontSize = 31.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold)
                            if (data.tagline.isNotBlank()) Text(data.tagline, color = Color.White, fontSize = 18.sp)
                            StoryHeading("What's it about")
                            Text(data.overview.ifBlank { fallbackOverview }.ifBlank { "No overview is available." }, color = Color.LightGray, fontSize = 19.sp, lineHeight = 28.sp)
                        }
                    }
                    "Trailer" -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            StoryHeading("Trailer")
                            AndroidView(
                                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(22.dp)),
                                factory = { context -> WebView(context).apply {
                                    settings.javaScriptEnabled = true
                                    settings.domStorageEnabled = true
                                    settings.mediaPlaybackRequiresUserGesture = true
                                    webViewClient = WebViewClient()
                                    webChromeClient = WebChromeClient()
                                    val trailerUrl = "https://www.youtube.com/embed/" + Uri.encode(data.trailerKey) +
                                        "?playsinline=1&rel=0&modestbranding=1&origin=https%3A%2F%2Fairflix.app"
                                    val html = """
                                        <!doctype html>
                                        <html><head><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1" />
                                        <style>html,body,iframe{width:100%;height:100%;margin:0;padding:0;border:0;overflow:hidden;background:#000}</style>
                                        </head><body><iframe src="$trailerUrl" title="YouTube trailer"
                                        allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; web-share"
                                        referrerpolicy="strict-origin-when-cross-origin" allowfullscreen></iframe></body></html>
                                    """.trimIndent()
                                    loadDataWithBaseURL("https://airflix.app/", html, "text/html", "UTF-8", null)
                                } }, update = {}, onRelease = { it.destroy() },
                            )
                            Text(data.trailerName.ifBlank { data.title + " trailer" }, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                            val uri = LocalUriHandler.current
                            OutlinedButton(onClick = { uri.openUri("https://www.youtube.com/watch?v=" + Uri.encode(data.trailerKey)) }) { Text("Open in YouTube", color = Color.White) }
                        }
                    }
                    "Cast" -> {
                        item { StoryHeading("Cast") }
                        items(data.cast) { person ->
                            Row(Modifier.fillMaxWidth().clip(AirFlixCardShape).background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape), verticalAlignment = Alignment.CenterVertically) {
                                if (person.image.isNotBlank()) AsyncImage(person.image, person.name, Modifier.size(92.dp, 118.dp), contentScale = ContentScale.Crop)
                                else Box(Modifier.size(92.dp, 118.dp).background(AirFlixSurface), contentAlignment = Alignment.Center) { AirFlixIcon("person", size = 32.dp, color = AirFlixMuted) }
                                Column(Modifier.padding(14.dp)) {
                                    Text(person.name, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    if (person.role.isNotBlank()) Text(person.role, color = AirFlixMuted, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                    "Facts" -> item {
                        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                            StoryHeading("Ratings & facts")
                            val facts = buildList {
                                data.trendingRank?.let { add("Trending this week" to ("#" + it)) }
                                if (data.rating > 0) add((compactCount(data.votes) + " votes") to ("%.1f/10".format(Locale.ROOT, data.rating)))
                                if (data.certification.isNotBlank()) add("Content rating" to data.certification)
                                if (data.releaseDate.isNotBlank()) add("Released" to data.releaseDate.take(4))
                                if (data.runtime > 0) add((if (data.tv) "Episode runtime" else "Runtime") to runtime(data.runtime))
                                if (data.status.isNotBlank()) add("Status" to data.status)
                            }
                            facts.chunked(2).forEach { row ->
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEach { (label, value) ->
                                        Column(Modifier.weight(1f).clip(AirFlixCardShape).background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape).padding(16.dp)) {
                                            Text(value, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                                            Text(label, color = AirFlixMuted, modifier = Modifier.padding(top = 5.dp))
                                        }
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                            StoryChips("Directed by", data.creators)
                            StoryChips("Genres", data.genres)
                            StoryChips("Themes", data.keywords)
                            StoryChips("Production", data.networks + data.companies)
                            StoryChips("Countries · language", data.countries + listOf(data.language).filter(String::isNotBlank))
                        }
                    }
                    else -> {
                        item { StoryHeading(data.collectionTitle.ifBlank { pageTitle }) }
                        items(data.collection) { entry ->
                            Row(Modifier.fillMaxWidth().clip(AirFlixCardShape).background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape), verticalAlignment = Alignment.CenterVertically) {
                                if (entry.image.isNotBlank()) AsyncImage(entry.image, entry.title, Modifier.size(82.dp, 112.dp), contentScale = ContentScale.Crop)
                                Column(Modifier.padding(16.dp)) {
                                    Text(entry.title, color = Color.White, fontWeight = FontWeight.SemiBold)
                                    if (entry.subtitle.isNotBlank()) Text(entry.subtitle, color = AirFlixMuted, modifier = Modifier.padding(top = 4.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun StoryHeading(title: String) {
    Text(title, color = Color.White, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
}
@Composable private fun StoryChips(title: String, values: List<String>) {
    if (values.isNotEmpty()) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        values.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                row.forEach { Text(it, Modifier.clip(AirFlixCardShape).background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape).padding(horizontal = 11.dp, vertical = 7.dp), color = Color.White, fontSize = 13.sp) }
            }
        }
    }
}
private fun compactCount(value: Int) = if (value >= 1_000_000) "%.1fM".format(Locale.ROOT, value / 1_000_000.0) else if (value >= 1_000) "%.1fK".format(Locale.ROOT, value / 1_000.0) else value.toString()
private fun runtime(minutes: Int) = if (minutes >= 60) (minutes / 60).toString() + "h " + (minutes % 60) + "m" else minutes.toString() + "m"
