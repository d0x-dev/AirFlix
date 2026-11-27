package dev.airflix.nativeapp.ui.screens

import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.ProviderExtension
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.searchMovies
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

internal val SearchAccent = Color(0xFFFA2D48)
internal val SearchSecondary = Color(0xFF8E8E93)
internal val SearchSurface = Color(0xFF1C1C1E)
private val searchFieldShape = RoundedCornerShape(12.dp)
private val searchTextStyle = TextStyle(fontFamily = FontFamily.SansSerif, color = Color.White)

private data class SearchSuggestion(val title: String, val fromHistory: Boolean = false)

@Composable
internal fun SearchScreen(
    query: String,
    onQuery: (String) -> Unit,
    manager: NativeProviderManager,
    popularMovies: List<Movie>,
    onSelectMovie: (Movie) -> Unit,
    onProviderSelect: (ProviderContentRef) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("search-history", 0) }
    var history by remember(preferences) {
        val stored = runCatching { JSONArray(preferences.getString("items", "[]")) }.getOrDefault(JSONArray())
        mutableStateOf((0 until stored.length()).mapNotNull { stored.optString(it).takeIf(String::isNotBlank) }
            .distinctBy { it.lowercase() })
    }
    var draft by remember { mutableStateOf(searchInput(query)) }
    var editing by remember { mutableStateOf(false) }
    var provider by rememberSaveable { mutableStateOf("all") }
    var genreName by rememberSaveable { mutableStateOf<String?>(null) }
    val genre = SearchGenre.entries.firstOrNull { it.name == genreName }
    val focusRequester = remember { FocusRequester() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val exploring = !editing && query.isBlank()

    fun saveHistory(items: List<String>) {
        history = items
        preferences.edit().putString("items", JSONArray(items).toString()).apply()
    }

    fun closeKeyboard() {
        focus.clearFocus(force = true)
        keyboard?.hide()
    }

    fun submit(value: String) {
        val term = value.trim()
        if (term.isEmpty()) return
        draft = searchInput(term)
        editing = false
        saveHistory((listOf(term) + history.filterNot { it.equals(term, ignoreCase = true) }).take(30))
        onQuery(term)
        closeKeyboard()
    }

    fun edit(value: String) {
        draft = searchInput(value)
        editing = true
        focusRequester.requestFocus()
        keyboard?.show()
    }

    fun cancel() {
        editing = false
        draft = searchInput("")
        onQuery("")
        closeKeyboard()
    }

    val voiceInput = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val recognized = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (!recognized.isNullOrBlank()) edit(recognized)
    }

    BackHandler(enabled = genre != null || !exploring) {
        when {
            genre != null -> genreName = null
            editing && query.isNotBlank() -> {
                draft = searchInput(query)
                editing = false
                closeKeyboard()
            }
            else -> cancel()
        }
    }
    if (genre != null) {
        SearchGenreScreen(genre, onBack = { genreName = null }, onSelectMovie = onSelectMovie)
        return
    }

    val term = draft.text.trim()
    val online = remember(term, editing) { mutableStateMapOf<String, List<Movie>>() }
    LaunchedEffect(term, editing) {
        if (!editing || term.length < 2) return@LaunchedEffect
        delay(150)
        for (type in listOf("movie", "series")) launch {
            try {
                online[type] = searchMovies(term, type, sortByRating = false).take(12)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // History and the typed query remain available during catalog outages.
            }
        }
    }
    val suggestions = if (editing && term.isNotEmpty()) {
        val remoteTitles = listOf("movie", "series").flatMap { online[it].orEmpty() }
        buildList {
            history.filter { it.contains(term, ignoreCase = true) }.forEach { add(SearchSuggestion(it, true)) }
            (remoteTitles + popularMovies.filter { it.title.contains(term, ignoreCase = true) })
                .sortedBy { movie ->
                    when {
                        movie.title.equals(term, ignoreCase = true) -> 0
                        movie.title.startsWith(term, ignoreCase = true) -> 1
                        else -> 2
                    }
                }
                .forEach { add(SearchSuggestion(it.title)) }
        }.distinctBy { it.title.lowercase() }.take(12).ifEmpty { listOf(SearchSuggestion(term)) }
    } else emptyList()

    Column(Modifier.fillMaxSize().background(Color.Black).statusBarsPadding().imePadding()) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
            AnimatedVisibility(
                visible = exploring,
                enter = expandVertically(tween(200)) + fadeIn(tween(180)),
                exit = shrinkVertically(tween(180)) + fadeOut(tween(140)),
            ) {
                Column {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Search",
                            Modifier.weight(1f),
                            style = searchTextStyle.copy(fontSize = 34.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
                        )
                        Image(
                            painterResource(R.mipmap.ic_launcher_foreground),
                            contentDescription = "Settings",
                            modifier = Modifier.size(38.dp).clip(CircleShape).pressAction(onClick = onOpenSettings),
                            contentScale = ContentScale.Crop,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TitleSearchField(
                    value = draft,
                    onValueChange = {
                        draft = it
                        editing = true
                    },
                    requester = focusRequester,
                    onActivate = { editing = true },
                    onSubmit = { submit(draft.text) },
                    onClear = { edit("") },
                    onVoiceSearch = {
                        try {
                            voiceInput.launch(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, "Search movies and TV shows")
                            })
                        } catch (_: ActivityNotFoundException) {
                            Toast.makeText(context, "Voice search is unavailable on this device", Toast.LENGTH_SHORT).show()
                        }
                    },
                    modifier = Modifier.weight(1f),
                )
                AnimatedVisibility(
                    visible = !exploring,
                    enter = expandHorizontally(tween(200), expandFrom = Alignment.End) + fadeIn(tween(180)),
                    exit = shrinkHorizontally(tween(180), shrinkTowards = Alignment.End) + fadeOut(tween(140)),
                ) {
                    Text(
                        "Cancel",
                        Modifier.padding(start = 8.dp).clip(searchFieldShape).clickable(role = Role.Button, onClick = ::cancel)
                            .padding(horizontal = 6.dp, vertical = 12.dp),
                        style = searchTextStyle.copy(color = SearchAccent, fontSize = 15.5.sp, fontWeight = FontWeight.Medium),
                        maxLines = 1,
                    )
                }
            }
        }
        when {
            exploring -> SearchGenreGrid { genreName = it.name }
            editing && term.isEmpty() -> RecentTitleSearches(
                history,
                onClear = { saveHistory(emptyList()) },
                onSubmit = ::submit,
                onEdit = ::edit,
                onDelete = { title -> saveHistory(history.filterNot { it == title }) },
            )
            editing -> LazyColumn(Modifier.fillMaxSize().springEdge()) {
                items(suggestions, key = { it.title.lowercase() }) { item ->
                    TitleSuggestionRow(item, term, onSelect = { submit(item.title) }, onEdit = { edit(item.title) },
                        showDivider = item != suggestions.last())
                }
            }
            else -> {
                val providers = manager.repository.installedProviders().filterNot { it.disabled }
                val source = provider.takeIf { selected ->
                    selected == "all" || selected == "cinemeta" || providers.any { it.value == selected }
                } ?: "all"
                SearchProviderPicker(source, providers) { provider = it }
                SearchMatches(
                    query,
                    manager,
                    providers = providers.filter { source == "all" || (source != "cinemeta" && it.value == source) },
                    includeCatalog = source == "all" || source == "cinemeta",
                    onProviderSelect = onProviderSelect,
                    onMovieSelect = onSelectMovie,
                    showTopResult = true,
                )
            }
        }
    }
}

private fun searchInput(value: String) = TextFieldValue(value, selection = TextRange(value.length))

@Composable
private fun TitleSearchField(
    value: TextFieldValue,
    onValueChange: (TextFieldValue) -> Unit,
    requester: FocusRequester,
    onActivate: () -> Unit,
    onSubmit: () -> Unit,
    onClear: () -> Unit,
    onVoiceSearch: () -> Unit,
    modifier: Modifier,
) {
    val keyboard = LocalSoftwareKeyboardController.current
    Row(
        modifier.heightIn(min = 46.dp).clip(searchFieldShape).background(SearchSurface)
            .border(0.75.dp, Color.White.copy(alpha = 0.20f), searchFieldShape)
            .clickable(indication = null, interactionSource = null) {
                onActivate()
                requester.requestFocus()
                keyboard?.show()
            }.padding(start = 12.dp, end = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.provider_search), null, Modifier.size(20.dp), tint = SearchSecondary)
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = searchTextStyle.copy(fontSize = 16.sp),
            cursorBrush = SolidColor(SearchAccent),
            modifier = Modifier.weight(1f).focusRequester(requester).onFocusChanged { if (it.isFocused) onActivate() }
                .onPreviewKeyEvent { event ->
                    if (event.key != Key.Enter && event.key != Key.NumPadEnter) return@onPreviewKeyEvent false
                    if (event.type == KeyEventType.KeyUp) onSubmit()
                    true
                },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
            decorationBox = { input ->
                Box(Modifier.fillMaxWidth().padding(vertical = 10.dp), contentAlignment = Alignment.CenterStart) {
                    if (value.text.isEmpty()) Text(
                        "Movies, TV Shows and More",
                        style = searchTextStyle.copy(color = SearchSecondary, fontSize = 16.sp, letterSpacing = (-0.2).sp),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    input()
                }
            },
        )
        if (value.text.isEmpty()) {
            SearchIconButton(R.drawable.search_mic, "Voice search", onVoiceSearch)
        } else {
            SearchIconButton(R.drawable.provider_close, "Clear search", onClear)
        }
    }
}

@Composable
private fun RecentTitleSearches(
    history: List<String>,
    onClear: () -> Unit,
    onSubmit: (String) -> Unit,
    onEdit: (String) -> Unit,
    onDelete: (String) -> Unit,
) {
    LazyColumn(Modifier.fillMaxSize().springEdge()) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Recent Searches", Modifier.weight(1f), style = searchTextStyle.copy(fontSize = 15.5.sp, fontWeight = FontWeight.SemiBold))
                if (history.isNotEmpty()) Text(
                    "Clear",
                    Modifier.clip(searchFieldShape).clickable(role = Role.Button, onClick = onClear)
                        .padding(horizontal = 8.dp, vertical = 9.dp),
                    style = searchTextStyle.copy(color = SearchAccent, fontSize = 14.sp, fontWeight = FontWeight.Medium),
                )
            }
        }
        if (history.isEmpty()) item {
            Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 48.dp), contentAlignment = Alignment.Center) {
                Text("Search movies and TV shows", style = searchTextStyle.copy(color = SearchSecondary, fontSize = 14.5.sp))
            }
        }
        items(history, key = { it }) { title ->
            TitleSuggestionRow(
                SearchSuggestion(title, true),
                term = "",
                onSelect = { onSubmit(title) },
                onEdit = { onEdit(title) },
                onRemove = { onDelete(title) },
                showDivider = title != history.last(),
            )
        }
    }
}

@Composable
private fun TitleSuggestionRow(
    item: SearchSuggestion,
    term: String,
    onSelect: () -> Unit,
    onEdit: () -> Unit,
    showDivider: Boolean,
    onRemove: (() -> Unit)? = null,
) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 46.dp).clickable(role = Role.Button, onClick = onSelect)
            .padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(if (item.fromHistory) R.drawable.ic_settings_history else R.drawable.provider_search),
            null,
            Modifier.size(20.dp),
            tint = SearchSecondary,
        )
        Spacer(Modifier.width(14.dp))
        val text = remember(item.title, term) {
            buildAnnotatedString {
                append(item.title)
                val index = if (term.isBlank()) -1 else item.title.indexOf(term, ignoreCase = true)
                if (index >= 0) {
                    addStyle(SpanStyle(color = Color.White.copy(alpha = 0.76f)), 0, length)
                    addStyle(SpanStyle(color = Color.White, fontWeight = FontWeight.SemiBold), index, index + term.length)
                }
            }
        }
        Text(text, Modifier.weight(1f), style = searchTextStyle.copy(fontSize = 15.5.sp), maxLines = 1, overflow = TextOverflow.Ellipsis)
        SearchIconButton(R.drawable.provider_back, "Fill search with ${item.title}", onEdit, rotation = 45f)
        if (onRemove != null) SearchIconButton(R.drawable.provider_close, "Remove ${item.title} from history", onRemove)
    }
    if (showDivider) HorizontalDivider(Modifier.padding(start = 50.dp, end = 16.dp), 0.5.dp, Color.White.copy(alpha = 0.08f))
}

@Composable
private fun SearchIconButton(icon: Int, label: String, onClick: () -> Unit, rotation: Float = 0f) {
    IconButton(onClick, Modifier.size(36.dp)) {
        Icon(painterResource(icon), label, Modifier.size(19.dp).rotate(rotation), tint = SearchSecondary)
    }
}

@Composable
private fun SearchProviderPicker(selected: String, providers: List<ProviderExtension>, onSelect: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val options = listOf("all" to "All sources", "cinemeta" to "Cinemeta") +
        providers.map { it.value to it.displayName.ifBlank { it.value } }
    Box(Modifier.padding(start = 16.dp, bottom = 4.dp)) {
        Row(
            Modifier.clip(CircleShape).background(SearchSurface).pressAction { open = true }
                .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(options.firstOrNull { it.first == selected }?.second ?: "All sources", style = searchTextStyle.copy(fontSize = 13.sp))
            Icon(painterResource(R.drawable.expand_more), "Choose search provider", Modifier.padding(start = 4.dp).size(16.dp), tint = SearchSecondary)
        }
        AirFlixMenu(open, { open = false }) {
            options.forEach { (id, title) ->
                DropdownMenuItem(text = { Text(title) }, onClick = { onSelect(id); open = false })
            }
        }
    }
}
