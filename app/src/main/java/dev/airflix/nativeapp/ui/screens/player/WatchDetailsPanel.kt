package dev.airflix.nativeapp.ui.screens

import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.*
import coil.compose.AsyncImage
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.R

private val secondaryInk = Color(0xffbbc0cc)
private val pill = RoundedCornerShape(50)
private val glassFill = Brush.verticalGradient(listOf(Color.White.copy(alpha = .10f), Color.White.copy(alpha = .035f)))
private val glassEdge = Color.White.copy(alpha = .14f)
private val formatTags = Regex("""\b(?:\d{3,4}p|4K|WEB[- .]?DL|WEBRip|BluRay|HDR10\+?|HEVC|[xh][ .]?26[45]|AV1)\b""", RegexOption.IGNORE_CASE)

@Composable
internal fun WatchDetailsPanel(
    title: String, provider: String, synopsis: String, art: String,
    choices: List<StreamTarget>, current: StreamTarget?, related: List<ProviderContentRef>,
    saved: Boolean, loadingRelated: Boolean, ambient: ImageBitmap?, duration: Long,
    onSave: (() -> Unit)?, onDownload: (() -> Unit)?, downloadStatus: String?, share: () -> Unit,
    onSelect: (StreamTarget) -> Unit, onRelated: (ProviderContentRef) -> Unit,
    onHeaderHeight: (Int) -> Unit, openQueue: () -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    var expanded by remember(title) { mutableStateOf(false) }
    val tags = remember(title, provider, current) {
        val description = listOf(title, current?.title, current?.group, current?.description).joinToString(" ")
        (listOf(provider) + current?.group.orEmpty().split('•', '·', '|').map(String::trim) + formatTags.findAll(description).map { it.value }.toList())
            .filter(String::isNotBlank).distinctBy { it.lowercase() }
    }
    Column(Modifier.fillMaxSize().clip(shape).watchAmbient(ambient, panel = true).border(0.5.dp, Color.White.copy(alpha = .16f), shape)) {
        Column(Modifier.fillMaxWidth().onSizeChanged { onHeaderHeight(it.height) }.padding(horizontal = 17.dp)) {
            Spacer(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 9.dp)
                .size(36.dp, 4.dp).background(Color(0xff70737e), pill))
            Text(title, Modifier.padding(top = 6.dp, bottom = 7.dp), color = Color.White,
                fontWeight = FontWeight.Bold, fontSize = 19.sp, lineHeight = 24.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        LazyColumn(Modifier.springEdge(), contentPadding = PaddingValues(start = 17.dp, end = 17.dp, bottom = 20.dp)) {
            item {
                Row(Modifier.springEdge(horizontal = true).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    tags.forEach { tag ->
                        Text(tag, Modifier.background(glassFill, pill).border(.7.dp, glassEdge, pill)
                            .padding(horizontal = 11.dp, vertical = 5.dp), color = Color.White, fontSize = 11.sp)
                    }
                }
                if (synopsis.isNotBlank()) Text(synopsis, Modifier.fillMaxWidth().clickable { expanded = !expanded }
                    .padding(top = 12.dp), color = secondaryInk, fontSize = 13.sp, lineHeight = 18.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                Row(Modifier.fillMaxWidth().padding(vertical = 17.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (onSave != null) GlassAction(if (saved) "Saved" else "Watchlist", R.drawable.watch_bookmark, Modifier.weight(1f), onSave)
                    GlassAction("Download", R.drawable.ic_download, Modifier.weight(1f), onDownload)
                    GlassAction("Share", R.drawable.ic_share, Modifier.weight(.85f), share)
                }
                if (downloadStatus != null) Text(downloadStatus, Modifier.padding(bottom = 8.dp),
                    color = secondaryInk, fontSize = 13.sp)
            }
            if (choices.isNotEmpty()) item {
                val isTv = choices.any { it.type.equals("tv", true) || it.type.equals("channel", true) }
                val episodes = !isTv && choices.any { it.type.equals("series", true) }
                Row(Modifier.fillMaxWidth().clickable(onClick = openQueue).padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    val heading = when {
                        isTv -> "Channels"
                        episodes -> "Episodes"
                        else -> "Versions"
                    }
                    Text(heading, Modifier.weight(1f), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    val noun = when {
                        isTv -> "channel"
                        episodes -> "episode"
                        else -> "version"
                    }
                    Text("${choices.size} $noun${if (choices.size == 1) "" else "s"}  ›", color = secondaryInk, fontSize = 12.sp)
                }
            }
            items(choices, key = { it.link }) { choice ->
                val selected = choice.link == current?.link
                val detail = listOf(choice.group, choice.description).filter(String::isNotBlank).distinct().joinToString(" · ")
                val runtime = when {
                    selected && duration > 0 -> watchTime(duration)
                    else -> choice.durationLabel
                }
                WatchDetailRow(choice.title, detail, choice.image.ifBlank { art }, runtime, selected, { onSelect(choice) })
            }
            if (related.isNotEmpty() || loadingRelated) item {
                Text("More from $provider", Modifier.padding(vertical = 10.dp), color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            if (loadingRelated) item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
            items(related, key = { "related:" + it.link }) { row ->
                WatchDetailRow(row.title, provider, row.image, "", false) { onRelated(row) }
            }
        }
    }
}

@Composable
private fun GlassAction(text: String, icon: Int, modifier: Modifier, click: (() -> Unit)?) {
    Row(modifier.heightIn(min = 42.dp).clip(pill).background(glassFill).border(.7.dp, glassEdge, pill)
        .clickable(enabled = click != null, role = Role.Button) { click?.invoke() }.padding(horizontal = 3.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
        val tint = Color.White.copy(alpha = if (click == null) .45f else 1f)
        Icon(painterResource(icon), null, Modifier.size(17.dp), tint = tint)
        Spacer(Modifier.width(5.dp))
        Text(text, color = tint, fontSize = 12.sp, maxLines = 1)
    }
}

@Composable
private fun WatchDetailRow(name: String, detail: String, image: String, runtime: String, selected: Boolean, play: () -> Unit) {
    var menu by remember { mutableStateOf(false) }
    val context = androidx.compose.ui.platform.LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(enabled = !selected, onClick = play).padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.width(112.dp).aspectRatio(16f / 9f).clip(AirFlixArtShape).background(AirFlixRaised).border(.5.dp, AirFlixEdge, AirFlixArtShape),
            contentAlignment = Alignment.Center,
        ) {
            val isChannel = runtime == "LIVE" || image.endsWith(".png", true)
            if (image.isNotBlank()) AsyncImage(
                image, null,
                Modifier.fillMaxSize().padding(if (isChannel) 6.dp else 0.dp),
                contentScale = if (isChannel) ContentScale.Fit else ContentScale.Crop,
            )
            if (runtime.isNotBlank()) {
                val isLive = runtime == "LIVE"
                Text(
                    runtime,
                    Modifier.align(Alignment.BottomEnd).padding(3.dp)
                        .background(if (isLive) Color(0xFFE50914).copy(alpha = 0.88f) else Color.Black.copy(alpha = .82f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 1.dp),
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = if (isLive) FontWeight.Bold else FontWeight.Normal,
                )
            }
        }
        Column(Modifier.weight(1f).padding(start = 10.dp)) {
            Text(name, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (detail.isNotBlank()) Text(detail, color = secondaryInk, fontSize = 11.sp, lineHeight = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Box {
            IconButton(onClick = { menu = true }, modifier = Modifier.width(36.dp)) {
                Icon(painterResource(R.drawable.ic_more_vert), "Options for $name", Modifier.size(18.dp), tint = secondaryInk)
            }
            AirFlixMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text(if (selected) "Now playing" else "Play") }, enabled = !selected, onClick = { menu = false; play() })
                DropdownMenuItem(text = { Text("Share title") }, onClick = { menu = false; shareWatchTitle(context, name) })
            }
        }
    }
    HorizontalDivider(Modifier.padding(start = 122.dp), color = Color.White.copy(alpha = .07f))
}

internal fun shareWatchTitle(context: android.content.Context, title: String) {
    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
        .putExtra(android.content.Intent.EXTRA_TEXT, title)
    context.startActivity(android.content.Intent.createChooser(send, null))
}

// A filtered enlargement of a tiny frame preserves separate pools of color across the screen.
internal fun Modifier.watchAmbient(frame: ImageBitmap?, panel: Boolean) = drawWithCache {
    val shade = if (panel) Brush.verticalGradient(0f to Color.Black.copy(alpha = .31f),
        .48f to Color(0xdd101115), 1f to Color(0xff0c0d10))
        else Brush.verticalGradient(listOf(Color.Black.copy(alpha = .40f), Color.Black.copy(alpha = .53f)))
    val area = IntSize(size.width.toInt(), size.height.toInt())
    onDrawBehind {
        drawRect(Color(0xff191a20))
        if (frame != null) drawImage(frame, dstSize = area, filterQuality = FilterQuality.Medium)
        drawRect(shade)
    }
}
