package dev.airflix.nativeapp.ui.screens
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import dev.airflix.nativeapp.R
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
@Composable internal fun HomeScreen(
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    continueWatching: (@Composable () -> Unit)? = null,
    dynamicHomeScreen: Boolean = true,
    onHeroArtwork: ((String) -> Unit)? = null,
) {
    val hero = movies.firstOrNull()
    val heroImage = hero?.let { it.backdrop.ifBlank { it.poster } }.orEmpty()
    LaunchedEffect(heroImage) {
        if (heroImage.isNotBlank()) onHeroArtwork?.invoke(heroImage)
    }
    val defaultBg = MaterialTheme.colorScheme.background
    val palette = if (dynamicHomeScreen) {
        rememberSynopsisPalette(heroImage, defaultBg)
    } else {
        remember(defaultBg) { SynopsisPalette(defaultBg, Color.White, 0.26f) }
    }

    Box(Modifier.fillMaxSize().background(if (dynamicHomeScreen) palette.wash else defaultBg)) {
        LazyColumn(Modifier.springEdge().fillMaxSize(), contentPadding = PaddingValues(bottom = if (dynamicHomeScreen) 96.dp else 24.dp)) {
            if (movies.isNotEmpty() && hero != null) item {
                ProviderHero(
                    image = heroImage,
                    title = hero.title,
                    genres = hero.genres,
                    logo = null,
                    imdbId = hero.id,
                    palette = palette,
                    dynamicBg = dynamicHomeScreen,
                ) { onSelect(hero) }
            }
            if (continueWatching != null) item(key = "continue-watching") { continueWatching() }
            item { MovieRow("Popular right now", movies, onSelect, onCollection, palette, dynamicHomeScreen) }
            item { MovieRow("Discover", movies.reversed(), onSelect, onCollection, palette, dynamicHomeScreen) }
        }
    }
}

@Composable internal fun MovieRow(
    title: String,
    movies: List<Movie>,
    onSelect: (Movie) -> Unit,
    onCollection: (String) -> Unit,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = false,
) {
    Column(Modifier.padding(top=16.dp,bottom=10.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal=18.dp), verticalAlignment=Alignment.CenterVertically) {
            Text(title,Modifier.weight(1f),style=MaterialTheme.typography.titleLarge,color=Color.White)
            TextButton(onClick={onCollection(title)}) {
                Text("See all", color = if (dynamicBg && palette != null) palette.accent else AirFlixMuted)
            }
        }
        if(movies.isEmpty()) Text("No matching titles",Modifier.padding(18.dp),color=Color.LightGray)
        LazyRow(Modifier.springEdge(horizontal = true), contentPadding=PaddingValues(horizontal=18.dp),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            items(movies, key = { it.id }) { movie ->
                PosterCard(movie.title, movie.poster) { onSelect(movie) }
            }
        }
    }
}

@Composable internal fun MovieDetails(movie:Movie,onBack:()->Unit,isSaved:Boolean,onSave:()->Unit,manager:NativeProviderManager,onProviderSelect:(ProviderContentRef)->Unit,onStoryVisibilityChanged:(Boolean)->Unit = {}) {
    var titleLogo by remember(movie.type, movie.id) { mutableStateOf<String?>(null) }
    var storyOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    var searchOpen by remember(movie.type, movie.id) { mutableStateOf(false) }
    val storyIdentity = remember(movie.type, movie.id) {
        TmdbStoryIdentity(
            tmdbId = movie.id.takeIf { it.all(Char::isDigit) }.orEmpty(),
            imdbId = movie.id.takeIf { it.matches(Regex("tt[0-9]+")) }.orEmpty(),
            type = movie.type,
        )
    }
    LaunchedEffect(storyOpen) { onStoryVisibilityChanged(storyOpen) }
    DisposableEffect(Unit) { onDispose { onStoryVisibilityChanged(false) } }

    val details = remember(movie) {
        listOf(movie.year, movie.type.replaceFirstChar { it.uppercase() }) + movie.genres.take(3) +
            listOfNotNull(movie.rating.takeIf { it.isNotBlank() && it != "0.0" }?.let { "$it Rating" })
    }

    SynopsisPage(
        artwork = movie.backdrop.ifBlank { movie.poster },
        title = movie.title,
        onBack = onBack,
        fallbackArtwork = movie.poster,
        logo = titleLogo,
        imdbId = movie.id,
        details = details,
        onPlay = { searchOpen = true },
        playLabel = "Watch ${movie.title}",
        secondaryAction = SynopsisAction(R.drawable.ic_explore, "Explore") { storyOpen = true },
        saved = isSaved,
        onSave = onSave,
        onExplore = { storyOpen = true },
    ) { palette ->
        item(key = "synopsis-about") {
            SynopsisExtendedDetails(
                title = movie.title,
                imdbId = movie.id,
                type = movie.type,
                year = movie.year,
                overview = movie.overview,
                palette = palette,
                onLogo = { titleLogo = it },
            )
        }
        item(key = "synopsis-providers") {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text(
                    "Find this title in your providers",
                    Modifier.padding(bottom = 12.dp),
                    color = Color.White,
                    style = MaterialTheme.typography.titleLarge,
                )
                StreamPicker(movie, manager, onProviderSelect, palette)
            }
        }
    }

    if (searchOpen) {
        androidx.compose.ui.window.Dialog(
            onDismissRequest = { searchOpen = false },
            properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 18.dp)) {
                PageHeader("${movie.title} · Providers", back = { searchOpen = false })
                ProviderSearchResults(
                    query = movie.title,
                    manager = manager,
                    onSelect = { item ->
                        searchOpen = false
                        onProviderSelect(item)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    if (storyOpen) TmdbStoryDialog(
        storyIdentity, movie.title, movie.overview, movie.backdrop.ifBlank { movie.poster },
    ) { storyOpen = false }
}
