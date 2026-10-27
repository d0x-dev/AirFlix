package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.util.LruCache
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import javax.net.ssl.HttpsURLConnection

internal data class ExtendedDetails(
    val title: String,
    val year: String = "",
    val type: String = "movie",
    val overview: String = "",
    val director: String = "",
    val writers: String = "",
    val producers: String = "",
    val studio: String = "",
    val network: String = "",
    val certification: String = "",
    val runtime: String = "",
    val budget: String = "",
    val revenue: String = "",
    val country: String = "",
    val language: String = "",
    val imdbRating: String = "",
    val tomatoRating: String = "",
    val simklRating: String = "",
    val streamingProviders: List<String> = emptyList(),
    val genres: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val wikipediaExtract: String = "",
    val wikipediaTitle: String = "",
    val wikidataId: String = "",
    val imdbId: String = "",
    val tmdbId: String = "",
    val simklSlug: String = "",
    val logoUrl: String = "",
    val trailerUrl: String = "",
    val status: String = "",
)

private object ExtendedDetailsCache {
    val cache = LruCache<String, ExtendedDetails>(64)
}

private fun httpGet(urlStr: String, headers: Map<String, String> = emptyMap(), timeoutMs: Int = 5000): String? = runCatching {
    val url = URL(urlStr)
    val conn = (if (url.protocol == "https") url.openConnection() as HttpsURLConnection else url.openConnection() as HttpURLConnection).apply {
        connectTimeout = timeoutMs
        readTimeout = timeoutMs
        instanceFollowRedirects = true
        setRequestProperty("User-Agent", "AirFlix/1.0 (Android; native; github.com/d0x-dev/AirFlix)")
        setRequestProperty("Accept", "application/json, text/plain, */*")
        headers.forEach { (k, v) -> setRequestProperty(k, v) }
    }
    try {
        if (conn.responseCode in 200..299) {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } else null
    } finally {
        conn.disconnect()
    }
}.getOrNull()

private fun formatCurrency(amount: Long): String {
    if (amount <= 0) return ""
    return when {
        amount >= 1_000_000_000 -> "$${String.format(java.util.Locale.US, "%.1f", amount / 1_000_000_000f)}B"
        amount >= 1_000_000 -> "$${amount / 1_000_000}M"
        amount >= 1_000 -> "$${amount / 1_000}K"
        else -> "$$amount"
    }
}

private fun formatRuntime(minutes: Int): String {
    if (minutes <= 0) return ""
    val hours = minutes / 60
    val mins = minutes % 60
    return if (hours > 0) "${hours}h ${mins}m" else "${mins}m"
}

internal suspend fun fetchExtendedMovieDetails(
    title: String,
    imdbId: String?,
    type: String?,
    year: String?,
    fallbackOverview: String? = null,
): ExtendedDetails = withContext(Dispatchers.IO) {
    val cleanTitle = title.trim()
    val cacheKey = "$cleanTitle:${imdbId.orEmpty()}:${type.orEmpty()}"
    ExtendedDetailsCache.cache.get(cacheKey)?.let { return@withContext it }

    var resolvedImdbId = imdbId?.takeIf { it.startsWith("tt") }
    var resolvedTitle = cleanTitle
    var resolvedYear = year?.trim().orEmpty()
    val mediaType = type?.lowercase()?.takeIf { it in setOf("movie", "series", "tv", "anime") } ?: "movie"
    val isSeries = mediaType == "series" || mediaType == "tv"

    // 1. If no tt ID, query IMDb Suggest for fastest ID resolution & top cast
    var suggestTopCast = emptyList<String>()
    if (resolvedImdbId == null && cleanTitle.isNotBlank()) {
        val firstChar = cleanTitle.first().lowercaseChar().let { if (it in 'a'..'z') it.toString() else "x" }
        val suggestUrl = "https://v3.sg.media-imdb.com/suggestion/$firstChar/${Uri.encode(cleanTitle)}.json"
        val suggestJson = httpGet(suggestUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
        val array = suggestJson?.optJSONArray("d")
        if (array != null && array.length() > 0) {
            val candidate = (0 until array.length()).mapNotNull { array.optJSONObject(it) }
                .firstOrNull { obj ->
                    val label = obj.optString("l")
                    label.equals(cleanTitle, ignoreCase = true) || label.contains(cleanTitle, ignoreCase = true)
                } ?: array.optJSONObject(0)

            if (candidate != null) {
                resolvedImdbId = candidate.optString("id").takeIf { it.startsWith("tt") }
                if (resolvedYear.isBlank()) {
                    resolvedYear = candidate.optInt("y", 0).takeIf { it > 0 }?.toString().orEmpty()
                }
                val topCastStr = candidate.optString("s")
                if (topCastStr.isNotBlank()) {
                    suggestTopCast = topCastStr.split(",").map(String::trim).filter(String::isNotBlank)
                }
            }
        }
    }

    // 2. Fetch all other APIs in parallel
    coroutineScope {
        val simklDeferred = async {
            val tt = resolvedImdbId
            if (tt != null) {
                val endpoint = if (isSeries) "https://api.simkl.com/tv/$tt" else "https://api.simkl.com/movies/$tt"
                httpGet(endpoint)?.let { runCatching { JSONObject(it) }.getOrNull() }
            } else null
        }

        val wikiDeferred = async {
            val summaryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/${Uri.encode(cleanTitle)}"
            var wikiJson = httpGet(summaryUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
            if (wikiJson == null || wikiJson.optString("type") == "disambiguation") {
                val fallbackSuffix = if (isSeries) "_(TV_series)" else "_(film)"
                val retryUrl = "https://en.wikipedia.org/api/rest_v1/page/summary/${Uri.encode(cleanTitle)}$fallbackSuffix"
                wikiJson = httpGet(retryUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
            }
            wikiJson
        }

        val justWatchDeferred = async {
            val jwUrl = "https://imdb.iamidiotareyoutoo.com/justwatch?q=${Uri.encode(cleanTitle)}"
            httpGet(jwUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
        }

        val cinemetaDeferred = async {
            val tt = resolvedImdbId
            if (tt != null) {
                val cmType = if (isSeries) "series" else "movie"
                val cmUrl = "https://v3-cinemeta.strem.io/meta/$cmType/${Uri.encode(tt)}.json"
                httpGet(cmUrl)?.let { runCatching { JSONObject(it).optJSONObject("meta") }.getOrNull() }
            } else null
        }

        val tvmazeDeferred = async {
            if (isSeries && resolvedImdbId != null) {
                val tvUrl = "https://api.tvmaze.com/lookup/shows?imdb=$resolvedImdbId"
                httpGet(tvUrl)?.let { runCatching { JSONObject(it) }.getOrNull() }
            } else null
        }

        val simkl = simklDeferred.await()
        val wiki = wikiDeferred.await()
        val justWatch = justWatchDeferred.await()
        val cinemeta = cinemetaDeferred.await()
        val tvmaze = tvmazeDeferred.await()

        // Extract metadata fields
        val director = simkl?.optString("director").orEmpty()
            .ifBlank { cinemeta?.optJSONArray("director")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it) }.joinToString(", ") }.orEmpty() }
            .ifBlank { cinemeta?.optString("director").orEmpty() }

        val writers = cinemeta?.optJSONArray("writer")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optString(it) }.joinToString(", ") }.orEmpty()
            .ifBlank { cinemeta?.optString("writer").orEmpty() }

        val network = simkl?.optString("network").orEmpty()
            .ifBlank { tvmaze?.optJSONObject("network")?.optString("name").orEmpty() }
            .ifBlank { tvmaze?.optJSONObject("webChannel")?.optString("name").orEmpty() }

        val studio = if (isSeries) network else ""
        val certification = simkl?.optString("certification").orEmpty()
            .ifBlank { cinemeta?.optString("certification").orEmpty() }

        val runtimeMinutes = simkl?.optInt("runtime", 0)?.takeIf { it > 0 }
            ?: tvmaze?.optInt("runtime", 0)?.takeIf { it > 0 }
            ?: cinemeta?.optString("runtime")?.filter { it.isDigit() }?.toIntOrNull() ?: 0

        val runtimeStr = formatRuntime(runtimeMinutes)
        val budget = formatCurrency(simkl?.optLong("budget", 0) ?: 0)
        val revenue = formatCurrency(simkl?.optLong("revenue", 0) ?: 0)
        val country = simkl?.optString("country").orEmpty()
            .ifBlank { tvmaze?.optJSONObject("network")?.optJSONObject("country")?.optString("code").orEmpty() }
        val language = simkl?.optString("original_language").orEmpty().uppercase()

        // Ratings
        val imdbRating = simkl?.optJSONObject("ratings")?.optJSONObject("imdb")?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }
            ?: cinemeta?.optString("imdbRating").orEmpty()

        val simklRating = simkl?.optJSONObject("ratings")?.optJSONObject("simkl")?.optDouble("rating")?.takeIf { !it.isNaN() && it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }.orEmpty()

        // JustWatch data (tomato meter, streaming offers)
        var tomatoRating = ""
        val streamingProviders = mutableListOf<String>()
        val jwDescription = justWatch?.optJSONArray("description")
        if (jwDescription != null && jwDescription.length() > 0) {
            val jwFirst = jwDescription.optJSONObject(0)
            val tomato = jwFirst?.optInt("tomatoMeter", -1) ?: -1
            if (tomato in 0..100) {
                tomatoRating = "$tomato%"
            }
            val offers = jwFirst?.optJSONArray("offers")
            if (offers != null) {
                for (i in 0 until offers.length()) {
                    val offer = offers.optJSONObject(i) ?: continue
                    val name = offer.optString("name")
                    if (name.isNotBlank() && name !in streamingProviders) {
                        streamingProviders.add(name)
                    }
                }
            }
        }

        // Genres
        val genres = mutableListOf<String>()
        simkl?.optJSONArray("genres")?.let { arr ->
            for (i in 0 until arr.length()) {
                val g = arr.optString(i)
                if (g.isNotBlank() && g !in genres) genres.add(g)
            }
        }
        if (genres.isEmpty()) {
            cinemeta?.optJSONArray("genres")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val g = arr.optString(i)
                    if (g.isNotBlank() && g !in genres) genres.add(g)
                }
            }
        }

        // Cast parsing
        var castList = providerCast(cinemeta?.optJSONArray("cast")?.let { rows ->
            (0 until rows.length()).map { index ->
                when (val entry = rows.opt(index)) {
                    is JSONObject -> entry.keys().asSequence().associateWith { entry.opt(it) }
                    else -> entry
                }
            }
        })

        if (castList.isEmpty() && suggestTopCast.isNotEmpty()) {
            castList = suggestTopCast.map { CastMember(name = it) }
        }

        // Wikipedia summary & QID
        val wikipediaExtract = wiki?.optString("extract").orEmpty()
        val wikipediaTitle = wiki?.optString("title").orEmpty()
        val wikidataId = wiki?.optString("wikibase_item").orEmpty()

        // Overview resolution
        val bestOverview = listOfNotNull(
            fallbackOverview?.takeIf { it.isNotBlank() },
            simkl?.optString("overview")?.takeIf { it.isNotBlank() },
            cinemeta?.optString("description")?.takeIf { it.isNotBlank() },
            wikipediaExtract.takeIf { it.isNotBlank() },
            tvmaze?.optString("summary")?.replace(Regex("<[^>]*>"), "")?.trim()?.takeIf { it.isNotBlank() }
        ).firstOrNull() ?: ""

        val logoUrl = cinemeta?.optString("logo").orEmpty().takeUnless { it == "null" || it.isBlank() }.orEmpty()
        val trailerUrl = cinemeta?.optJSONArray("trailers")?.optJSONObject(0)?.optString("source").orEmpty()
            .ifBlank { simkl?.optJSONArray("trailers")?.optJSONObject(0)?.optString("youtube")?.let { "https://www.youtube.com/watch?v=$it" }.orEmpty() }

        val status = simkl?.optString("status").orEmpty()
            .ifBlank { tvmaze?.optString("status").orEmpty() }

        val tmdbId = simkl?.optJSONObject("ids")?.optString("tmdb").orEmpty()
        val simklSlug = simkl?.optJSONObject("ids")?.optString("slug").orEmpty()

        val result = ExtendedDetails(
            title = resolvedTitle,
            year = resolvedYear.ifBlank { simkl?.optString("year").orEmpty() },
            type = mediaType,
            overview = bestOverview,
            director = director,
            writers = writers,
            producers = simkl?.optString("producer").orEmpty(),
            studio = studio,
            network = network,
            certification = certification,
            runtime = runtimeStr,
            budget = budget,
            revenue = revenue,
            country = country,
            language = language,
            imdbRating = imdbRating,
            tomatoRating = tomatoRating,
            simklRating = simklRating,
            streamingProviders = streamingProviders,
            genres = genres,
            cast = castList,
            wikipediaExtract = wikipediaExtract,
            wikipediaTitle = wikipediaTitle,
            wikidataId = wikidataId,
            imdbId = resolvedImdbId.orEmpty(),
            tmdbId = tmdbId,
            simklSlug = simklSlug,
            logoUrl = logoUrl,
            trailerUrl = trailerUrl,
            status = status,
        )

        ExtendedDetailsCache.cache.put(cacheKey, result)
        result
    }
}

@Composable
internal fun SynopsisExtendedDetails(
    title: String,
    imdbId: String?,
    type: String?,
    year: String?,
    overview: String,
    palette: SynopsisPalette,
    trailerUrl: String? = null,
    onTrailerPlay: ((String) -> Unit)? = null,
    onLogo: ((String?) -> Unit)? = null,
) {
    var details by remember(title, imdbId, type) {
        mutableStateOf<ExtendedDetails?>(ExtendedDetailsCache.cache.get("$title:${imdbId.orEmpty()}:${type.orEmpty()}"))
    }
    var loading by remember(title, imdbId) { mutableStateOf(details == null) }

    LaunchedEffect(title, imdbId, type, year) {
        if (details == null) {
            loading = true
            try {
                val fetched = fetchExtendedMovieDetails(title, imdbId, type, year, overview)
                details = fetched
                if (onLogo != null && fetched.logoUrl.isNotBlank()) {
                    onLogo(fetched.logoUrl)
                }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep graceful fallback
            } finally {
                loading = false
            }
        } else if (onLogo != null && details?.logoUrl?.isNotBlank() == true) {
            onLogo(details?.logoUrl)
        }
    }

    val current = details
    val activeOverview = current?.overview?.ifBlank { overview } ?: overview

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // 1. Highlight Stats Chips (Rating, Tomato, Runtime, Age Rating, Year, Status)
        StatChipsRow(current = current, year = year, palette = palette)

        // 2. About section with expandable description
        if (activeOverview.isNotBlank()) {
            SynopsisAbout(activeOverview, palette)
        }

        // Trailer pill if present
        val effectiveTrailer = trailerUrl?.takeIf { it.isNotBlank() } ?: current?.trailerUrl?.takeIf { it.isNotBlank() }
        if (effectiveTrailer != null) {
            TrailerPillButton(effectiveTrailer, palette, onTrailerPlay)
        }

        // 3. Cast & Crew carousel
        val castMembers = current?.cast.orEmpty()
        if (castMembers.isNotEmpty()) {
            CastCards(castMembers)
        } else if (loading) {
            ShimmerCastRow()
        }

        // 4. Structured Facts / Information Section (Signature iTune Artist style)
        if (current != null) {
            StructuredInformationCard(current, palette)
        }

        // 5. Wikipedia Detailed Extract (if available and informative)
        if (current?.wikipediaExtract?.isNotBlank() == true && current.wikipediaExtract != activeOverview) {
            WikipediaArticleCard(current.wikipediaExtract, current.wikipediaTitle, palette)
        }
    }
}

private data class StatChipItem(
    val icon: String,
    val text: String,
    val label: String,
    val iconColor: Color? = null,
)

@Composable
private fun StatChipsRow(
    current: ExtendedDetails?,
    year: String?,
    palette: SynopsisPalette,
) {
    val chips = remember(current, year) {
        buildList {
            if (current != null) {
                if (current.imdbRating.isNotBlank()) {
                    add(StatChipItem("star", current.imdbRating, "IMDb", Color(0xFFFFC107)))
                }
                if (current.tomatoRating.isNotBlank()) {
                    add(StatChipItem("tomato", current.tomatoRating, "Rotten Tomatoes", Color(0xFFFF5252)))
                } else if (current.simklRating.isNotBlank()) {
                    add(StatChipItem("star", current.simklRating, "Simkl", Color(0xFFFFC107)))
                }
                if (current.runtime.isNotBlank()) {
                    add(StatChipItem("clock", current.runtime, "Runtime", Color.White.copy(alpha = 0.85f)))
                }
                if (current.certification.isNotBlank()) {
                    add(StatChipItem("badge", current.certification, "Rating", Color.White.copy(alpha = 0.85f)))
                }
                val releaseYear = current.year.ifBlank { year.orEmpty() }
                if (releaseYear.isNotBlank()) {
                    val statusSuffix = if (current.status.isNotBlank()) " · ${current.status}" else ""
                    add(StatChipItem("calendar", "$releaseYear$statusSuffix", "Release", Color.White.copy(alpha = 0.85f)))
                }
                if (current.country.isNotBlank() || current.language.isNotBlank()) {
                    val origin = listOf(current.country, current.language).filter(String::isNotBlank).joinToString(" · ")
                    add(StatChipItem("globe", origin, "Origin", Color.White.copy(alpha = 0.85f)))
                }
            } else if (!year.isNullOrBlank()) {
                add(StatChipItem("calendar", year, "Year", Color.White.copy(alpha = 0.85f)))
            }
        }
    }

    if (chips.isEmpty()) return

    LazyRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(chips) { chip ->
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f), CircleShape)
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                AirFlixIcon(
                    name = chip.icon,
                    size = 13.dp,
                    color = chip.iconColor ?: palette.accent,
                )
                Text(chip.text, color = Color.White, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                Text(chip.label, color = AirFlixMuted, style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun TrailerPillButton(
    trailerUrl: String,
    palette: SynopsisPalette,
    onTrailerPlay: ((String) -> Unit)?,
) {
    val uriHandler = LocalUriHandler.current
    Row(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.08f), CircleShape)
            .border(0.5.dp, Color.White.copy(alpha = 0.16f), CircleShape)
            .clickable {
                if (onTrailerPlay != null) onTrailerPlay(trailerUrl)
                else uriHandler.openUri(trailerUrl)
            }
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(R.drawable.flow_play),
            contentDescription = null,
            tint = palette.accent,
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text("Watch trailer", color = palette.accent, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun StructuredInformationCard(
    details: ExtendedDetails,
    palette: SynopsisPalette,
) {
    val hasFacts = details.director.isNotBlank() || details.writers.isNotBlank() ||
        details.producers.isNotBlank() || details.network.isNotBlank() ||
        details.budget.isNotBlank() || details.revenue.isNotBlank() ||
        details.genres.isNotEmpty() || details.streamingProviders.isNotEmpty() ||
        details.imdbId.isNotBlank()

    if (!hasFacts) return

    Column(Modifier.fillMaxWidth().padding(top = 10.dp)) {
        Text(
            "Information",
            color = Color.White,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 10.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(Color.White.copy(alpha = 0.06f))
                .border(0.5.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (details.director.isNotBlank()) {
                FactRow("Director", details.director)
            }
            if (details.writers.isNotBlank()) {
                FactRow("Writers", details.writers)
            }
            if (details.producers.isNotBlank()) {
                FactRow("Producers", details.producers)
            }
            if (details.network.isNotBlank()) {
                FactRow("Network", details.network)
            }
            if (details.budget.isNotBlank()) {
                FactRow("Budget", details.budget)
            }
            if (details.revenue.isNotBlank()) {
                FactRow("Box Office", details.revenue)
            }
            if (details.language.isNotBlank()) {
                FactRow("Original Language", details.language)
            }
            if (details.country.isNotBlank()) {
                FactRow("Country", details.country)
            }
            if (details.genres.isNotEmpty()) {
                FactRow("Genres", details.genres.joinToString("  ·  "))
            }
            if (details.streamingProviders.isNotEmpty()) {
                FactRow("Stream On", details.streamingProviders.take(5).joinToString("  ·  "))
            }

            // External Links & IDs (IMDb, TMDb, Wikipedia, Simkl)
            ExternalBadgesRow(details, palette)
        }
    }
}

@Composable
private fun FactRow(label: String, value: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            color = AirFlixMuted,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.widthIn(max = 130.dp),
        )
        Text(
            value,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f).padding(start = 14.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.End,
        )
    }
}

@Composable
private fun ExternalBadgesRow(
    details: ExtendedDetails,
    palette: SynopsisPalette,
) {
    val uriHandler = LocalUriHandler.current
    val links = remember(details) {
        buildList {
            if (details.imdbId.isNotBlank()) {
                add(Pair("IMDb", "https://www.imdb.com/title/${details.imdbId}/"))
            }
            if (details.tmdbId.isNotBlank()) {
                add(Pair("TMDb", "https://www.themoviedb.org/${details.type}/${details.tmdbId}"))
            }
            if (details.wikipediaTitle.isNotBlank()) {
                add(Pair("Wikipedia", "https://en.wikipedia.org/wiki/${Uri.encode(details.wikipediaTitle)}"))
            }
            if (details.simklSlug.isNotBlank()) {
                add(Pair("Simkl", "https://simkl.com/${details.type}s/${details.simklSlug}"))
            }
        }
    }

    if (links.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        HorizontalDivider(Modifier.padding(vertical = 8.dp), thickness = 0.5.dp, color = Color.White.copy(alpha = 0.08f))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("External", color = AirFlixMuted, style = MaterialTheme.typography.labelSmall)
            links.forEach { (name, url) ->
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.09f))
                        .border(0.5.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(8.dp))
                        .clickable { uriHandler.openUri(url) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name, color = palette.accent, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun WikipediaArticleCard(
    extract: String,
    wikiTitle: String,
    palette: SynopsisPalette,
) {
    var expanded by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(18.dp))
            .padding(16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Wikipedia Overview", style = MaterialTheme.typography.titleMedium, color = Color.White, fontWeight = FontWeight.SemiBold)
            Text(
                "WIKIPEDIA",
                style = MaterialTheme.typography.labelSmall,
                color = AirFlixMuted,
                letterSpacing = 1.sp,
                modifier = Modifier.clickable {
                    if (wikiTitle.isNotBlank()) {
                        uriHandler.openUri("https://en.wikipedia.org/wiki/${Uri.encode(wikiTitle)}")
                    }
                },
            )
        }
        Text(
            extract,
            modifier = Modifier
                .padding(top = 8.dp)
                .clickable { expanded = !expanded }
                .animateContentSize(),
            color = Color.White.copy(alpha = 0.82f),
            style = MaterialTheme.typography.bodyMedium,
            lineHeight = 21.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 3,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            if (expanded) "Show less" else "Read full article",
            color = palette.accent,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .padding(top = 6.dp)
                .clickable { expanded = !expanded },
        )
    }
}

@Composable
private fun ShimmerCastRow() {
    Row(
        Modifier.fillMaxWidth().padding(top = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        repeat(3) {
            Column(Modifier.width(104.dp)) {
                AirFlixShimmer(Modifier.size(104.dp, 130.dp), radius = 12.dp)
                Spacer(Modifier.height(6.dp))
                AirFlixShimmer(Modifier.size(80.dp, 14.dp), radius = 6.dp)
            }
        }
    }
}
