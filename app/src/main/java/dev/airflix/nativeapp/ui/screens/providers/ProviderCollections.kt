package dev.airflix.nativeapp.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.R
import kotlinx.coroutines.CancellationException

@Composable
internal fun ProviderGenreScreen(
    manager: NativeProviderManager,
    genre: Map<String, String>,
    onBack: () -> Unit,
    onSelect: (ProviderContentRef) -> Unit,
) {
    val provider = remember(manager, genre["provider"]) {
        manager.repository.installedProviders().firstOrNull { it.value == genre["provider"] && !it.disabled }
    }
    val directory = genre["filter"] == "__genres"
    var selectedGenre by rememberSaveable(genre["provider"], genre["filter"]) { mutableStateOf<Map<String, String>?>(null) }
    val browseGenres = directory && selectedGenre == null
    val destination = selectedGenre ?: genre
    val filter = destination["filter"].orEmpty()
    var categories by remember(provider) { mutableStateOf(emptyList<Map<String, String>>()) }
    var titles by remember(provider, filter) { mutableStateOf(emptyList<ProviderContentRef>()) }
    var page by remember(provider, filter) { mutableIntStateOf(1) }
    var attempt by remember(provider, filter) { mutableIntStateOf(0) }
    var loading by remember(provider, filter, page) { mutableStateOf(provider != null) }
    var failed by remember(provider, filter, page) { mutableStateOf(false) }
    var hasMore by remember(provider, filter) { mutableStateOf(false) }
    val back = {
        if (directory && selectedGenre != null) selectedGenre = null
        else onBack()
    }
    BackHandler(directory && selectedGenre != null, onBack = back)

    LaunchedEffect(provider, filter, page, attempt) {
        if (provider == null) return@LaunchedEffect
        loading = true
        failed = false
        try {
            if (browseGenres) {
                categories = manager.getGenres(provider).mapNotNull { row ->
                    val name = row["title"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    val nameFilter = row["filter"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    mapOf("title" to name, "filter" to nameFilter)
                }.distinctBy { it["filter"] }
            } else {
                val rows = manager.getPosts(provider, filter, page).map { ProviderContentRef(provider, it) }
                    .filter { it.link.isNotBlank() }
                val updated = (titles + rows).distinctBy { it.link }
                hasMore = updated.size > titles.size
                titles = updated
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            loading = false
        }
    }

    val empty = if (browseGenres) categories.isEmpty() else titles.isEmpty()
    val heading = destination["title"].orEmpty()
    val source = provider?.let { it.displayName.ifBlank { it.value } }.orEmpty()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        PageHeader(heading, back)
        when {
            provider == null -> LibraryEmptyState(
                R.drawable.provider_sources, "Provider unavailable",
                "Enable this provider in Settings to browse its catalog.", Modifier.fillMaxSize(),
            )
            empty && failed -> LibraryEmptyState(
                R.drawable.provider_refresh, "Couldn’t load ${if (browseGenres) "genres" else "titles"}",
                "$source couldn’t load this collection. Try again in a moment.", Modifier.fillMaxSize(),
                action = { TextButton(onClick = { attempt++ }) { Text("Retry") } },
            )
            empty && !loading -> LibraryEmptyState(
                R.drawable.provider_search,
                if (browseGenres) "No genres available" else "No titles found",
                if (browseGenres) "$source has no genres to browse." else "$source returned no titles for this collection.",
                Modifier.fillMaxSize(),
            )
            else -> key(filter) {
                LazyVerticalGrid(
                    columns = if (browseGenres) GridCells.Fixed(2) else GridCells.Adaptive(100.dp),
                    modifier = Modifier.fillMaxSize().springEdge(),
                    contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (loading && empty) items(if (browseGenres) 6 else 9) {
                        AirFlixShimmer(Modifier.fillMaxWidth().aspectRatio(if (browseGenres) 1.765f else 2f / 3f))
                    }
                    if (browseGenres) {
                        items(categories, key = { it.getValue("filter") }) { category ->
                            val title = category.getValue("title")
                            val artwork = SearchGenre.entries.firstOrNull { it.title.equals(title, ignoreCase = true) }
                            GenreTile(title, artwork) { selectedGenre = category }
                        }
                    } else {
                        items(titles, key = { it.link }) { item ->
                            PosterCard(item.title, item.image, Modifier.fillMaxWidth()) { onSelect(item) }
                        }
                        if (failed || hasMore) item(span = { GridItemSpan(maxLineSpan) }) {
                            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                if (failed) {
                                    Text("Couldn’t load more titles", color = AirFlixMuted, textAlign = TextAlign.Center)
                                    TextButton(onClick = { attempt++ }) { Text("Retry") }
                                } else {
                                    TextButton(onClick = { page++ }, enabled = !loading) {
                                        Text(if (loading) "Loading…" else "Load more")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
