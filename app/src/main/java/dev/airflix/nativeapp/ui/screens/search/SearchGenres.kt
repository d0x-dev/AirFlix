package dev.airflix.nativeapp.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.browseMoviesByGenre
import kotlinx.coroutines.CancellationException

// Backdrops are sourced from Metahub using the IMDb IDs for the pictured films.
internal enum class SearchGenre(val title: String, @param:DrawableRes val artwork: Int, val color: Color) {
    Action("Action", R.drawable.genre_action, Color(0xFF9F3A29)),
    Adventure("Adventure", R.drawable.genre_adventure, Color(0xFFB97923)),
    Comedy("Comedy", R.drawable.genre_comedy, Color(0xFFC34574)),
    Drama("Drama", R.drawable.genre_drama, Color(0xFF37526C)),
    ScienceFiction("Sci-Fi", R.drawable.genre_sci_fi, Color(0xFF385D94)),
    Horror("Horror", R.drawable.genre_horror, Color(0xFF305649)),
    Romance("Romance", R.drawable.genre_romance, Color(0xFF8F487C)),
    Thriller("Thriller", R.drawable.genre_thriller, Color(0xFF635033)),
    Animation("Animation", R.drawable.genre_animation, Color(0xFF9F4D35)),
    Fantasy("Fantasy", R.drawable.genre_fantasy, Color(0xFF596733)),
    Crime("Crime", R.drawable.genre_crime, Color(0xFF592D42)),
    Mystery("Mystery", R.drawable.genre_mystery, Color(0xFF7C4731)),
    Family("Family", R.drawable.genre_family, Color(0xFF2D5F92)),
    Documentary("Documentary", R.drawable.genre_documentary, Color(0xFF746044)),
    History("History", R.drawable.genre_history, Color(0xFF8C422B)),
    War("War", R.drawable.genre_war, Color(0xFF72452C)),
    Western("Western", R.drawable.genre_western, Color(0xFF906737)),
    Music("Music", R.drawable.genre_music, Color(0xFF4B4773)),
}

@Composable
internal fun SearchGenreGrid(onSelect: (SearchGenre) -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(2),
        modifier = Modifier.fillMaxSize().springEdge(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 2.dp, bottom = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Text(
                "Explore Categories", Modifier.padding(top = 6.dp),
                color = Color.White, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
                fontSize = 18.sp, letterSpacing = (-0.3).sp,
            )
        }
        items(SearchGenre.entries, key = { it.name }) { genre ->
            GenreTile(genre.title, genre) { onSelect(genre) }
        }
    }
}

@Composable
internal fun GenreTile(title: String, genre: SearchGenre?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier.fillMaxWidth().aspectRatio(1.765f).clip(shape)
            .background(genre?.color ?: AirFlixSurface).border(0.6.dp, Color.White.copy(alpha = 0.14f), shape)
            .pressAction(onClick = onClick),
    ) {
        if (genre != null) {
            Image(
                painterResource(genre.artwork), contentDescription = null,
                modifier = Modifier.matchParentSize(), contentScale = ContentScale.Crop,
            )
            Box(
                Modifier.matchParentSize().background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.08f),
                        0.42f to genre.color.copy(alpha = 0.24f),
                        1f to Color.Black.copy(alpha = 0.78f),
                    ),
                ),
            )
        }
        Text(
            title,
            Modifier.align(Alignment.BottomStart).padding(start = 12.dp, end = 12.dp, bottom = 10.dp),
            color = Color.White, fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Bold,
            fontSize = 16.sp, letterSpacing = (-0.3).sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun SearchGenreScreen(genre: SearchGenre, onBack: () -> Unit, onSelectMovie: (Movie) -> Unit) {
    var type by rememberSaveable(genre.name) { mutableStateOf("movie") }
    var page by remember(genre, type) { mutableIntStateOf(0) }
    var retry by remember(genre, type) { mutableIntStateOf(0) }
    var movies by remember(genre, type) { mutableStateOf(emptyList<Movie>()) }
    var loading by remember(genre, type, page) { mutableStateOf(true) }
    var loadFailed by remember(genre, type, page) { mutableStateOf(false) }
    var hasMore by remember(genre, type) { mutableStateOf(false) }
    LaunchedEffect(genre, type, page, retry) {
        loading = true
        loadFailed = false
        try {
            val result = browseMoviesByGenre(genre.title, type, 50 * page)
            val updated = (movies + result).distinctBy { it.id }
            hasMore = result.size >= 49 && updated.size > movies.size
            movies = updated
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }
    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding()) {
        PageHeader(genre.title, onBack)
        Row(Modifier.padding(start = 16.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("movie" to "Movies", "series" to "TV Shows").forEach { (value, text) ->
                val selected = type == value
                Text(
                    text,
                    Modifier.clip(CircleShape).background(if (selected) SearchAccent else SearchSurface)
                        .pressAction { type = value }.padding(horizontal = 14.dp, vertical = 8.dp),
                    color = if (selected) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        }
        key(type) {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(98.dp),
                modifier = Modifier.fillMaxSize().springEdge(),
                contentPadding = PaddingValues(16.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (movies.isEmpty() && loading) items(9) {
                    AirFlixShimmer(Modifier.fillMaxWidth().aspectRatio(2f / 3f))
                }
                items(movies, key = { it.id }) { movie ->
                    PosterCard(movie.title, movie.poster, Modifier.fillMaxWidth()) { onSelectMovie(movie) }
                }
                item(span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        when {
                            loadFailed -> TextButton(onClick = { retry++ }) { Text("Retry loading ${genre.title}", color = SearchAccent) }
                            movies.isEmpty() && !loading -> Text("No titles found", color = SearchSecondary)
                            hasMore -> TextButton(onClick = { page++ }, enabled = !loading) {
                                Text(if (loading) "Loading…" else "Load more", color = SearchAccent)
                            }
                        }
                    }
                }
            }
        }
    }
}
