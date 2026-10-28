package dev.airflix.nativeapp.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderExtension
import dev.airflix.nativeapp.ProviderSource
import dev.airflix.nativeapp.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private enum class ProviderPopup {
    Search,
    Add,
    Sources,
    Test,
}

private val ProviderExtension.rowKey
    get() = "${source.author}:$value"

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ProviderManagerScreen(manager: NativeProviderManager, onBack: () -> Unit) {
    val repository = manager.repository
    val scope = rememberCoroutineScope()
    val snack = remember { SnackbarHostState() }
    var source by remember { mutableStateOf(repository.defaultSource()) }
    var available by remember(source.url) { mutableStateOf(emptyList<ProviderExtension>()) }
    var installed by remember { mutableStateOf(repository.installedProviders()) }
    var installedTab by rememberSaveable { mutableStateOf(false) }
    var filter by rememberSaveable { mutableStateOf("") }
    var popup by remember { mutableStateOf<ProviderPopup?>(null) }
    var overflow by remember { mutableStateOf(false) }
    var refresh by remember(source.url) { mutableIntStateOf(0) }
    var loading by remember(source.url) { mutableStateOf(true) }
    var loadError by remember(source.url) { mutableStateOf("") }
    var active by remember { mutableStateOf<String?>(null) }
    var testName by remember { mutableStateOf("") }
    var testMessage by remember { mutableStateOf("") }
    var testing by remember { mutableStateOf(false) }
    var testFailed by remember { mutableStateOf(false) }

    LaunchedEffect(source.url, refresh) {
        loading = true
        loadError = ""
        try {
            available = repository.fetchManifest(source, force = refresh > 0)
            installed = repository.installedProviders()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            loadError = e.localizedMessage ?: "Could not load this source."
        } finally {
            loading = false
        }
    }

    fun notify(text: String) {
        scope.launch {
            snack.currentSnackbarData?.dismiss()
            snack.showSnackbar(text)
        }
    }
    fun selectSource(candidate: ProviderSource) {
        repository.setDefaultSource(candidate.author)
        source = repository.defaultSource()
        installedTab = false
        filter = ""
        popup = null
    }
    fun changeInstallation(provider: ProviderExtension, remove: Boolean = false) {
        if (active != null) return
        val updating = installed.any { it.rowKey == provider.rowKey }
        active = provider.rowKey
        scope.launch {
            try {
                if (remove) withContext(Dispatchers.IO) { repository.remove(provider) }
                else manager.install(provider)
                installed = repository.installedProviders()
                val action = if (remove) "Removed" else if (updating) "Updated" else "Installed"
                notify("$action ${provider.displayName}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                notify(e.localizedMessage ?: "Could not change this provider.")
            } finally {
                active = null
            }
        }
    }
    fun test(provider: ProviderExtension) {
        if (active != null) return
        active = provider.rowKey
        testing = true
        testFailed = false
        testName = provider.displayName
        testMessage = "Starting test…"
        popup = ProviderPopup.Test
        scope.launch {
            try {
                testMessage = manager.testProvider(provider) { stage -> testMessage = stage }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                testFailed = true
                testMessage = e.localizedMessage ?: "Provider test failed."
            } finally {
                active = null
                testing = false
            }
        }
    }

    val installedByKey = remember(installed) { installed.associateBy { it.rowKey } }
    val availableByKey = remember(available) { available.associateBy { it.rowKey } }
    val rows = if (installedTab) installed else available
    val visible =
        remember(rows, filter) {
            rows
                .distinctBy { it.rowKey }
                .filter {
                    listOf(it.displayName, it.value, it.type, it.source.author).any { field ->
                        field.contains(filter, true)
                    }
                }
        }
    val listState = rememberLazyListState()
    LaunchedEffect(installedTab, filter, source.url) { listState.scrollToItem(0) }
    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
        contentColor = MaterialTheme.colorScheme.onBackground,
    ) {
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Column(Modifier.fillMaxSize()) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ProviderAction(R.drawable.provider_back, "Back", onClick = onBack)
                    Column(Modifier.weight(1f).padding(start = 2.dp)) {
                        Text(
                            "Providers",
                            fontWeight = FontWeight.Bold,
                            fontSize = 22.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            source.author,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    ProviderAction(R.drawable.provider_search, "Search providers") {
                        popup = ProviderPopup.Search
                    }
                    ProviderAction(
                        R.drawable.provider_add,
                        "Add source",
                        enabled = active == null,
                    ) {
                        popup = ProviderPopup.Add
                    }
                    Box {
                        ProviderAction(R.drawable.ic_more_vert, "More provider options") {
                            overflow = true
                        }
                        AirFlixMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                            ProviderMenuItem(
                                "Switch source",
                                R.drawable.provider_sources,
                                active == null,
                            ) {
                                overflow = false
                                popup = ProviderPopup.Sources
                            }
                            ProviderMenuItem(
                                "Refresh list",
                                R.drawable.provider_refresh,
                                !loading && active == null,
                            ) {
                                overflow = false
                                refresh++
                            }
                            if (testMessage.isNotEmpty())
                                ProviderMenuItem("Test result", R.drawable.provider_test) {
                                    overflow = false
                                    popup = ProviderPopup.Test
                                }
                        }
                    }
                }
                PrimaryTabRow(
                    selectedTabIndex = if (installedTab) 1 else 0,
                    containerColor = Color.Transparent,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ) {
                    Tab(
                        selected = !installedTab,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { installedTab = false },
                        text = { Text("Browse") },
                    )
                    Tab(
                        selected = installedTab,
                        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        onClick = { installedTab = true },
                        text = { Text("Installed (${installed.size})") },
                    )
                }
                if (filter.isNotEmpty())
                    Row(
                        Modifier.fillMaxWidth().padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Results for “$filter”",
                            Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ProviderAction(R.drawable.provider_close, "Clear search") { filter = "" }
                    }
                if (loading && !installedTab) LinearProgressIndicator(Modifier.fillMaxWidth())
                if (loadError.isNotBlank() && !installedTab)
                    Row(
                        Modifier.padding(start = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            loadError,
                            Modifier.weight(1f),
                            color = MaterialTheme.colorScheme.error,
                        )
                        ProviderAction(R.drawable.provider_refresh, "Retry provider list") {
                            refresh++
                        }
                    }
                LazyColumn(
                    Modifier.springEdge().fillMaxSize(),
                    state = listState,
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    items(visible, key = { it.rowKey }) { row ->
                        val local = installedByKey[row.rowKey]
                        val catalog = availableByKey[row.rowKey] ?: row
                        ProviderRow(
                            row,
                            local,
                            catalog,
                            busy = active != null,
                            working = active == row.rowKey,
                            onInstall = { changeInstallation(catalog) },
                            onRemove = { if (local != null) changeInstallation(local, true) },
                            onTest = { if (local != null) test(local) },
                            onUse = { selectSource(row.source) },
                        )
                        HorizontalDivider(
                            Modifier.padding(start = 68.dp),
                            color = MaterialTheme.colorScheme.onSurface.copy(alpha = .08f),
                        )
                    }
                    if (visible.isEmpty() && (installedTab || !loading && loadError.isBlank()))
                        item {
                            Text(
                                when {
                                    filter.isNotEmpty() -> "No matching providers."
                                    installedTab -> "No providers installed."
                                    else -> "No providers in this source."
                                },
                                Modifier.padding(20.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                }
            }
            SnackbarHost(snack, Modifier.align(Alignment.BottomCenter))
        }
    }

    when (popup) {
        ProviderPopup.Search ->
            ProviderInputDialog(
                "Search providers",
                "Name, ID, type or author",
                filter,
                "Search",
                { popup = null },
            ) {
                filter = it.trim()
                popup = null
                null
            }
        ProviderPopup.Add ->
            ProviderInputDialog(
                "Add source",
                "GitHub author or repository URL",
                "",
                "Add",
                { popup = null },
                requireInput = true,
            ) {
                try {
                    source = repository.addSource(it.trim(), makeDefault = true)
                    filter = ""
                    installedTab = false
                    popup = null
                    null
                } catch (e: Exception) {
                    e.localizedMessage ?: "Invalid source."
                }
            }
        ProviderPopup.Sources ->
            AirFlixAlert(
                onDismissRequest = { popup = null },
                title = { Text("Provider sources") },
                text = {
                    LazyColumn(Modifier.springEdge().fillMaxWidth().heightIn(max = 360.dp)) {
                        items(repository.sources(), key = { it.author }) { candidate ->
                            Surface(
                                onClick = { selectSource(candidate) },
                                color = Color.Transparent,
                                contentColor = MaterialTheme.colorScheme.onSurface,
                            ) {
                                Row(
                                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    RadioButton(
                                        selected = candidate.url == source.url,
                                        onClick = null,
                                    )
                                    Text(candidate.author, Modifier.padding(start = 12.dp))
                                }
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { popup = null }) { Text("Close") } },
            )
        ProviderPopup.Test ->
            AirFlixAlert(
                onDismissRequest = { popup = null },
                title = { Text(testName) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (testing) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Text(
                            testMessage,
                            color =
                                if (testFailed) MaterialTheme.colorScheme.error
                                else MaterialTheme.colorScheme.onSurface,
                        )
                    }
                },
                confirmButton = { TextButton(onClick = { popup = null }) { Text("Close") } },
            )
        null -> Unit
    }
}

@Composable
private fun ProviderRow(
    row: ProviderExtension,
    local: ProviderExtension?,
    catalog: ProviderExtension,
    busy: Boolean,
    working: Boolean,
    onInstall: () -> Unit,
    onRemove: () -> Unit,
    onTest: () -> Unit,
    onUse: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val update = local != null && local.version != catalog.version && !catalog.disabled
    Row(
        Modifier.fillMaxWidth().padding(start = 14.dp, end = 4.dp).heightIn(min = 64.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(40.dp)
                .clip(AirFlixCardShape)
                .background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                row.displayName.take(1).uppercase(),
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Bold,
            )
            if (row.icon.isNotBlank()) AsyncImage(row.icon, null, Modifier.fillMaxSize())
        }
        Column(Modifier.weight(1f).padding(horizontal = 12.dp, vertical = 6.dp)) {
            Text(
                row.displayName,
                fontWeight = FontWeight.SemiBold,
                fontSize = 16.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val version =
                if (update) "v${local?.version} → ${catalog.version}" else "v${row.version}"
            Text(
                listOf(version, row.type, if (catalog.disabled) "Unavailable" else "")
                    .filter(String::isNotBlank)
                    .joinToString(" · "),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (working)
            Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            }
        else if (local == null) {
            ProviderAction(
                R.drawable.ic_download,
                "Install ${row.displayName}",
                enabled = !busy && !catalog.disabled,
                onClick = onInstall,
            )
        } else {
            ProviderAction(
                R.drawable.provider_test,
                "Test ${row.displayName}",
                enabled = !busy,
                onClick = onTest,
            )
            Box {
                ProviderAction(
                    R.drawable.ic_more_vert,
                    "Options for ${row.displayName}",
                    enabled = !busy,
                ) {
                    menu = true
                }
                AirFlixMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    if (update)
                        ProviderMenuItem("Update", R.drawable.ic_download) {
                            menu = false
                            onInstall()
                        }
                    ProviderMenuItem(
                        "Use source · ${row.source.author}",
                        R.drawable.provider_sources,
                    ) {
                        menu = false
                        onUse()
                    }
                    ProviderMenuItem("Remove", R.drawable.provider_remove) {
                        menu = false
                        onRemove()
                    }
                }
            }
        }
    }
}

@Composable
private fun ProviderAction(
    @DrawableRes icon: Int,
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp)) {
        Icon(painterResource(icon), label, Modifier.size(22.dp))
    }
}

@Composable
private fun ProviderMenuItem(
    label: String,
    @DrawableRes icon: Int,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    DropdownMenuItem(
        text = { Text(label) },
        leadingIcon = { Icon(painterResource(icon), null, Modifier.size(20.dp)) },
        enabled = enabled,
        onClick = onClick,
    )
}

@Composable
private fun ProviderInputDialog(
    title: String,
    field: String,
    initial: String,
    action: String,
    dismiss: () -> Unit,
    requireInput: Boolean = false,
    submit: (String) -> String?,
) {
    var input by rememberSaveable(title) { mutableStateOf(initial) }
    var error by remember(title) { mutableStateOf<String?>(null) }
    val focus = remember { FocusRequester() }
    val accept = { if (!requireInput || input.isNotBlank()) error = submit(input) }
    AirFlixAlert(
        onDismissRequest = dismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = input,
                onValueChange = {
                    input = it
                    error = null
                },
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
                label = { Text(field) },
                singleLine = true,
                isError = error != null,
                supportingText = error?.let { { Text(it) } },
                keyboardOptions =
                    KeyboardOptions(
                        imeAction = if (requireInput) ImeAction.Done else ImeAction.Search
                    ),
                keyboardActions = KeyboardActions(onSearch = { accept() }, onDone = { accept() }),
            )
            LaunchedEffect(Unit) { focus.requestFocus() }
        },
        confirmButton = {
            TextButton(onClick = accept, enabled = !requireInput || input.isNotBlank()) {
                Text(action)
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}
