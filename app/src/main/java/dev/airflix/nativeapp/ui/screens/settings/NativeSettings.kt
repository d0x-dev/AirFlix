package dev.airflix.nativeapp.ui.screens

import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.R
import kotlinx.coroutines.launch

private enum class Page(val title: String, val detail: String, @param:DrawableRes val icon: Int) {
    Appearance("Appearance", "Theme and display", R.drawable.ic_settings_liquid_glass),
    Extensions("Provider Manager", "Install and test providers", R.drawable.ic_settings_proxy),
    Player("Player", "Playback speed and video layout", R.drawable.ic_settings_streaming_quality),
    Subtitles("Subtitle Style", "Caption size, opacity and position", R.drawable.ic_settings_lyrics),
    Preferences("Preferences", "Navigation, privacy and downloads", R.drawable.ic_settings_equalizer),
    About("About AirFlix", "Version and project information", R.drawable.ic_settings_about),
    Project("Project website", "d0x-dev / AirFlix", R.drawable.ic_settings_ishare)
}

private val secondary = AirFlixMuted

@Composable
private fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        Text(title.uppercase(), Modifier.padding(start = 14.dp, bottom = 7.dp), color = secondary,
            fontSize = 12.sp, letterSpacing = .65.sp, fontWeight = FontWeight.SemiBold)
        Column(Modifier.fillMaxWidth().clip(AirFlixCardShape).background(settingsCard).border(.5.dp, AirFlixEdge, AirFlixCardShape), content = content)
    }
}

@Composable
private fun Entry(title: String, @DrawableRes icon: Int, detail: String = "", value: String = "",
    checked: Boolean? = null, onClick: (() -> Unit)? = null) {
    val interactionSource = remember { MutableInteractionSource() }
    val interaction = when {
        onClick == null -> Modifier
        checked != null -> Modifier.toggleable(checked, interactionSource = interactionSource, indication = null, role = Role.Switch) { onClick() }
        else -> Modifier.clickable(interactionSource = interactionSource, indication = null, role = Role.Button, onClick = onClick)
    }
    Row(Modifier.fillMaxWidth().pressFeedback(interactionSource).then(interaction).heightIn(min = 54.dp).padding(horizontal = 15.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(32.dp).clip(AirFlixArtShape).background(AirFlixRaised), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), null, Modifier.size(18.dp), tint = Color.White)
        }
        Column(Modifier.weight(1f).padding(start = 14.dp, end = 8.dp)) {
            Text(title, color = Color.White, fontSize = 15.sp, lineHeight = 18.sp, fontWeight = FontWeight.Medium)
            if (detail.isNotBlank()) Text(detail, color = secondary, fontSize = 12.sp, lineHeight = 16.sp)
        }
        if (checked != null) {
            Switch(checked, onCheckedChange = null, modifier = Modifier.size(46.dp, 28.dp),
                colors = SwitchDefaults.colors(checkedTrackColor = Color.White, checkedThumbColor = Color.Black,
                    uncheckedTrackColor = Color(0xff454549), uncheckedThumbColor = Color.White, uncheckedBorderColor = Color.Transparent))
        } else {
            if (value.isNotBlank()) Text(value, color = secondary, fontSize = 13.sp)
            if (onClick != null) Text("›", Modifier.padding(start = 6.dp), color = secondary, fontSize = 20.sp)
        }
    }
    HorizontalDivider(Modifier.padding(start = 60.dp), thickness = .5.dp, color = Color.White.copy(alpha = .08f))
}

@Composable
private fun Toggle(title: String, @DrawableRes icon: Int, key: String, default: Boolean, file: String = "style") {
    val prefs = LocalContext.current.getSharedPreferences(file, 0)
    var checked by remember(key) { mutableStateOf(prefs.getBoolean(key, default)) }
    Entry(title, icon, checked = checked) {
        checked = !checked
        prefs.edit().putBoolean(key, checked).apply()
    }
}

@Composable
private fun <T> Choice(title: String, @DrawableRes icon: Int, selected: T, options: List<Pair<T,String>>, change: (T) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    Box {
        Entry(title, icon, value = options.firstOrNull { it.first == selected }?.second.orEmpty()) { open = true }
        AirFlixMenu(open, { open = false }) {
            options.forEach { (key, label) ->
                DropdownMenuItem(text = { Text(label, fontSize = 14.sp) }, trailingIcon = {
                    if (selected == key) AirFlixIcon("check", size = 16.dp, color = Color.White)
                }, onClick = { change(key); open = false })
            }
        }
    }
}

@Composable
internal fun NativeSettings(
    manager: NativeProviderManager,
    appUpdates: AppUpdateState,
    showContinueWatching: Boolean,
    setContinueWatching: (Boolean) -> Unit,
    refresh: () -> Unit,
    openProviderManager: Boolean = false,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val style = remember(context) { context.getSharedPreferences("style", 0) }
    val player = remember(context) { context.getSharedPreferences("player-preferences", 0) }
    var page by rememberSaveable(openProviderManager) { mutableStateOf(if (openProviderManager) Page.Extensions else null) }
    val back = { page = if (page == Page.Project) Page.About else null }
    BackHandler(page != null) { back() }
    if (page == Page.Extensions) {
        ProviderManagerScreen(manager, onBack = back)
        return
    }
    key(page) {
        Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
            if (page != null) IconButton(onClick = back) {
                Icon(painterResource(R.drawable.provider_back), "Back", Modifier.size(21.dp), tint = Color.White)
            }
            if (page == Page.Project) {
                AndroidView(factory = { ctx -> WebView(ctx).apply {
                    settings.allowFileAccess = false
                    settings.allowContentAccess = false
                    webViewClient = WebViewClient()
                    loadUrl("https://github.com/d0x-dev/AirFlix")
                } }, modifier = Modifier.fillMaxSize(), onRelease = { it.destroy() }, update = {})
            } else Column(Modifier.fillMaxSize().springEdge().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                Text(page?.title ?: "Settings", Modifier.padding(start = 2.dp, top = 14.dp, bottom = 20.dp),
                    style = MaterialTheme.typography.headlineLarge, color = Color.White)
                when (page) {
                    null -> {
                        Group("Interface") {
                            listOf(Page.Appearance, Page.Preferences).forEach { Entry(it.title, it.icon, it.detail) { page = it } }
                            Entry(
                                "Show Continue watching on Home",
                                R.drawable.ic_settings_history,
                                "Turning this off clears saved playback progress.",
                                checked = showContinueWatching,
                            ) { setContinueWatching(!showContinueWatching) }
                        }
                        Group("Media") {
                            listOf(Page.Extensions, Page.Player, Page.Subtitles).forEach { Entry(it.title, it.icon, it.detail) { page = it } }
                        }
                        Group("About") { Entry(Page.About.title, Page.About.icon, Page.About.detail) { page = Page.About } }
                        Group("Updates") {
                            Entry(
                                "Check on startup",
                                R.drawable.ic_settings_notifications,
                                "Look for a new release when AirFlix opens",
                                checked = appUpdates.checkOnStartup,
                            ) { appUpdates.setStartupCheck(!appUpdates.checkOnStartup) }
                            Entry(
                                "Check for updates",
                                R.drawable.ic_settings_sync_library,
                                detail = when {
                                    appUpdates.checking -> "Checking GitHub…"
                                    appUpdates.status.isNotBlank() -> appUpdates.status
                                    else -> "Compare this build with the latest GitHub release"
                                },
                                onClick = if (appUpdates.checking) null else {
                                    { scope.launch { appUpdates.check(manual = true) } }
                                },
                            )
                        }
                    }
                    Page.Appearance -> {
                        Group("Display") {
                            Toggle("Dynamic Home screen", R.drawable.ic_settings_liquid_glass, "dynamicHomeScreen", true)
                            Toggle("Splash animation", R.drawable.ic_settings_animated_art, "splashScreenEnabled", true)
                            Toggle("AMOLED pure black", R.drawable.ic_settings_offline, "amoled", false)
                            Toggle("Linotee font", R.drawable.ic_settings_content_language, "useLinoteeFont", false)
                        }
                    }
                    Page.Preferences -> {
                        Group("Experience") {
                            Toggle("Tab bar labels", R.drawable.ic_settings_content_language, "labels", true)
                            Toggle("Hide downloads tab", R.drawable.ic_settings_downloads, "hideDownloadsTab", false)
                            Toggle("Hamburger menu", R.drawable.ic_settings_dynamic_island, "showHamburgerMenu", false)
                            Toggle("Disable drawer gestures", R.drawable.ic_settings_dynamic_island, "disableDrawer", false)
                            Toggle("Haptic feedback", R.drawable.ic_settings_haptics, "hapticFeedback", true)
                        }
                        Group("Playback") {
                            Toggle("External player", Page.Player.icon, "externalPlayer", false)
                            Toggle("Show media controls", Page.Preferences.icon, "showMediaControls", true)
                            Toggle("Hide seek buttons", R.drawable.ic_settings_history, "hideSeekButtons", false)
                            Toggle("Swipe gestures", R.drawable.ic_settings_haptics, "enableSwipeGesture", true)
                        }
                        Group("Privacy") { Toggle("Usage and crash reports", R.drawable.ic_settings_notifications, "telemetryOptIn", false) }
                        Group("Downloads and network") {
                            var count by remember { mutableIntStateOf(style.getInt("downloadConcurrency", 3)) }
                            Choice("Parallel downloads", R.drawable.ic_settings_downloads, count, (1..8).map { it to it.toString() }) {
                                count = it
                                style.edit().putInt("downloadConcurrency", it).apply()
                            }
                            Toggle("DNS over HTTPS", R.drawable.ic_settings_wifi, "dohEnabled", false)
                            Entry("Refresh catalog", R.drawable.ic_settings_sync_library, "Reload the Home screen", onClick = refresh)
                        }
                    }
                    Page.Player -> {
                        var speed by remember { mutableFloatStateOf(player.getFloat("defaultSpeed", 1f)) }
                        var resize by remember { mutableIntStateOf(player.getInt("resizeMode", 0)) }
                        Group("Playback") {
                            Choice("Default playback speed", Page.Player.icon, speed, listOf(.5f,.75f,1f,1.25f,1.5f,2f).map { it to "${it}×" }) {
                                speed = it
                                player.edit().putFloat("defaultSpeed", it).apply()
                            }
                            Choice("Default aspect ratio", R.drawable.watch_fullscreen, resize, listOf(
                                AspectRatioFrameLayout.RESIZE_MODE_FIT to "Fit",
                                AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Zoom",
                                AspectRatioFrameLayout.RESIZE_MODE_FILL to "Fill",
                            )) {
                                resize = it
                                player.edit().putInt("resizeMode", it).apply()
                            }
                            Toggle("Keep screen on", R.drawable.ic_settings_dynamic_island, "keepScreenOn", true, "player-preferences")
                        }
                    }
                    Page.Subtitles -> SubtitleSettings(context)
                    Page.About -> Group("Project") {
                        Entry("AirFlix", Page.About.icon, "Native Android · ${appUpdates.versionName}")
                        Entry(Page.Project.title, Page.Project.icon, Page.Project.detail) { page = Page.Project }
                    }
                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun SubtitleSettings(context: Context) {
    val prefs = remember(context) { context.getSharedPreferences("player-preferences", 0) }
    var size by remember { mutableFloatStateOf(prefs.getFloat("captionSize", 16f)) }
    var opacity by remember { mutableFloatStateOf(prefs.getFloat("captionOpacity", 1f)) }
    var bottom by remember { mutableFloatStateOf(prefs.getFloat("captionBottomPadding", 10f)) }
    var edit by rememberSaveable { mutableStateOf("") }
    Group("Captions") {
        Entry("Font size", Page.Subtitles.icon, value = "${size.toInt()} sp") { edit = "Font size" }
        Entry("Opacity", Page.Appearance.icon, value = "${(opacity*100).toInt()}%") { edit = "Opacity" }
        Entry("Bottom elevation", R.drawable.ic_settings_dynamic_island, value = "${bottom.toInt()} dp") { edit = "Bottom elevation" }
        Box(Modifier.fillMaxWidth().height(104.dp), Alignment.BottomCenter) {
            Text("Subtitle preview", Modifier.padding(bottom = bottom.dp), color = Color.White.copy(alpha = opacity), fontSize = size.sp)
        }
    }
    Group("Options") {
        Entry("System caption settings", Page.Preferences.icon) {
            runCatching { context.startActivity(Intent(Settings.ACTION_CAPTIONING_SETTINGS)) }.onFailure {
                android.widget.Toast.makeText(context, "Caption settings unavailable", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        Entry("Reset to defaults", R.drawable.ic_settings_sync_library) {
            size = 16f
            opacity = 1f
            bottom = 10f
            prefs.edit().putFloat("captionSize", size).putFloat("captionOpacity", opacity).putFloat("captionBottomPadding", bottom).apply()
        }
    }
    if (edit.isNotEmpty()) {
        val initial = when(edit) { "Font size" -> size; "Opacity" -> opacity; else -> bottom }
        var draft by rememberSaveable(edit) { mutableFloatStateOf(initial) }
        AirFlixAlert({ edit = "" }, { Text(edit) }, {
            Column {
                Text(when(edit) { "Font size" -> "${draft.toInt()} sp"; "Opacity" -> "${(draft*100).toInt()}%"; else -> "${draft.toInt()} dp" })
                Slider(draft, { draft = it }, valueRange = when(edit) { "Font size" -> 10f..36f; "Opacity" -> .1f..1f; else -> 0f..48f })
            }
        }, confirmButton = { TextButton(onClick = {
            when(edit) {
                "Font size" -> { size = draft; prefs.edit().putFloat("captionSize", draft).apply() }
                "Opacity" -> { opacity = draft; prefs.edit().putFloat("captionOpacity", draft).apply() }
                else -> { bottom = draft; prefs.edit().putFloat("captionBottomPadding", draft).apply() }
            }
            edit = ""
        }) { Text("Done") } }, dismissButton = { TextButton(onClick = { edit = "" }) { Text("Cancel") } })
    }
}
