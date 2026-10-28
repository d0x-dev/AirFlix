package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.background
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.ProviderExtension
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.searchMovies
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

private sealed interface SearchBatch {
    data class Provider(val titles: List<ProviderContentRef>) : SearchBatch
    data class Catalog(val titles: List<Movie>) : SearchBatch
}

@Composable
internal fun SearchMatches(
    query: String,
    manager: NativeProviderManager,
    providers: List<ProviderExtension>,
    includeCatalog: Boolean,
    onProviderSelect: (ProviderContentRef) -> Unit,
    modifier: Modifier = Modifier,
    onMovieSelect: (Movie) -> Unit = {},
    showTopResult: Boolean = false,
) {
    val term = query.trim()
    var attempt by remember(term, providers, includeCatalog) { mutableIntStateOf(0) }
    val batches = remember(term, providers, includeCatalog, attempt) { mutableStateListOf<SearchBatch>() }
    val sourceCount = providers.size + if (includeCatalog) 2 else 0
    var pending by remember(batches, term, providers, includeCatalog, attempt) { mutableIntStateOf(sourceCount) }
    val unsuccessful = remember(term, providers, includeCatalog, attempt) { mutableStateListOf<Pair<String, Boolean>>() }
    val failures = unsuccessful.count { it.second }

    LaunchedEffect(term, manager, providers, includeCatalog, attempt) {
        if (term.isBlank()) return@LaunchedEffect
        suspend fun searchSource(label: String, fetch: suspend () -> SearchBatch?) {
            try {
                val batch = fetch()
                currentCoroutineContext().ensureActive()
                if (batch != null) batches.add(batch) else unsuccessful.add(label to false)
            } catch (failure: Exception) {
                currentCoroutineContext().ensureActive()
                unsuccessful.add(label to true)
            } finally {
                pending--
            }
        }
        for (provider in providers) launch {
            searchSource(provider.displayName) {
                val rows = manager.getSearchPosts(provider, term)
                    .map { ProviderContentRef(provider, it) }.distinctBy { it.link }
                if (rows.isEmpty()) null else SearchBatch.Provider(rows)
            }
        }
        if (includeCatalog) for (type in listOf("movie", "series")) launch {
            searchSource(if (type == "series") "Cinemeta · Series" else "Cinemeta · Movies") {
                val rows = searchMovies(term, type)
                if (rows.isEmpty()) null else SearchBatch.Catalog(rows)
            }
        }
    }
    if (term.isBlank()) return
    val status = when {
        pending > 0 -> "Searching ${pending} ${if (pending == 1) "source" else "sources"}…"
        sourceCount == 0 -> "Install providers in Settings → Provider Manager to search their catalogs."
        failures > 0 -> "Could not search $failures ${if (failures == 1) "source" else "sources"}."
        batches.isEmpty() -> "No results found"
        else -> ""
    }
    val top = if (showTopResult) {
        val candidates = batches.flatMap { batch ->
            when (batch) {
                is SearchBatch.Provider -> batch.titles.map { item ->
                    TitleResult(item.title, item.image, providerName(item.provider)) { onProviderSelect(item) }
                }
                is SearchBatch.Catalog -> batch.titles.map { item ->
                    val detail = listOf(if (item.type == "series") "TV Show" else "Movie", item.year)
                        .filter(String::isNotBlank).joinToString(" · ")
                    TitleResult(item.title, item.poster, detail) { onMovieSelect(item) }
                }
            }
        }
        val normalized = term.filter(Char::isLetterOrDigit)
        candidates.firstOrNull {
            it.title.filter(Char::isLetterOrDigit).equals(normalized, ignoreCase = true)
        } ?: candidates.firstOrNull()
    } else null

    Column(modifier) {
        if (!showTopResult && status.isNotEmpty()) {
            Text(status, Modifier.padding(horizontal = 20.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        LazyColumn(Modifier.springEdge().fillMaxSize(), contentPadding = PaddingValues(bottom = 18.dp)) {
            if (top != null) item(key = "top-result") {
                Column(Modifier.padding(horizontal = 16.dp)) {
                    TitleResultHeader("Top Result")
                    TopTitleResult(top)
                }
            } else if (showTopResult && pending > 0) item(key = "top-result-loading") {
                AirFlixShimmer(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp).height(90.dp), radius = 16.dp)
            }
            for (batch in batches) {
                val heading = when (batch) {
                    is SearchBatch.Provider -> providerName(batch.titles.first().provider)
                    is SearchBatch.Catalog -> if (batch.titles.first().type == "series") "Cinemeta · Series" else "Cinemeta · Movies"
                }
                item {
                    Text(heading, Modifier.padding(start = 18.dp, top = 16.dp, bottom = 8.dp),
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    LazyRow(Modifier.springEdge(horizontal = true), contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        when (batch) {
                            is SearchBatch.Provider -> items(batch.titles, key = { it.link }) { item ->
                                PosterCard(item.title, item.image) { onProviderSelect(item) }
                            }
                            is SearchBatch.Catalog -> items(batch.titles, key = { it.id }) { item ->
                                PosterCard(item.title, item.poster) { onMovieSelect(item) }
                            }
                        }
                    }
                }
            }
            if (showTopResult && status.isNotEmpty()) {
                item { Text(status, Modifier.padding(horizontal = 18.dp, vertical = 12.dp), color = SearchSecondary, fontSize = 14.sp) }
            }
            val sourceMessages = if (showTopResult) unsuccessful.filter { it.second } else unsuccessful
            items(sourceMessages) { (source, failed) ->
                Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp)) {
                    Text(source, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(if (failed) "Search unavailable" else "No matches", color = AirFlixMuted, fontSize = 14.sp)
                }
            }
            if (pending == 0 && failures > 0) item { TextButton(onClick = { attempt++ }) { Text("Retry search") } }
        }
    }
}

private fun providerName(provider: ProviderExtension) = provider.displayName.ifBlank { provider.value }

private data class TitleResult(val title: String, val artwork: String, val detail: String, val onOpen: () -> Unit)

@Composable
private fun TitleResultHeader(title: String) {
    Text(
        title, Modifier.padding(top = 14.dp, bottom = 8.dp),
        color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
    )
}

@Composable
private fun TopTitleResult(item: TitleResult) {
    val shape = AirFlixCardShape
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(0xFF35303D), Color(0xFF201E25), Color(0xFF141418))))
            .border(0.8.dp, Color.White.copy(alpha = 0.14f), shape)
            .pressAction(onClick = item.onOpen)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AsyncImage(
            item.artwork, null,
            Modifier.size(62.dp).clip(AirFlixArtShape).background(SearchSurface),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f).padding(start = 13.dp, end = 8.dp)) {
            Text(
                item.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(item.detail, color = SearchSecondary, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(painterResource(R.drawable.expand_more), null, Modifier.size(18.dp).rotate(-90f), tint = SearchSecondary)
    }
}

@Composable
internal fun PosterCard(title: String, image: String, modifier: Modifier = Modifier.width(124.dp), open: () -> Unit) {
    Column(modifier.clip(AirFlixArtShape).pressAction(onClick = open)) {
        AsyncImage(image, null, Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(AirFlixArtShape)
            .background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixArtShape), contentScale = ContentScale.Crop)
        Text(title, Modifier.padding(start = 2.dp, end = 2.dp, top = 7.dp, bottom = 3.dp),
            color = Color.White, style = MaterialTheme.typography.titleSmall,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
