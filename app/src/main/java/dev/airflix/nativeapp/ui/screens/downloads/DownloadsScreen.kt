package dev.airflix.nativeapp.ui.screens

import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.NativeDownloadRecord
import dev.airflix.nativeapp.NativeDownloadRepository
import dev.airflix.nativeapp.NativeDownloadStatus
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.Source
import dev.airflix.nativeapp.progressFraction
import dev.airflix.nativeapp.searchMovies
import dev.airflix.nativeapp.statusText
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext

@Composable
internal fun NativeDownloadsScreen() {
    val context = LocalContext.current
    val repository = remember(context) { NativeDownloadRepository(context) }
    val downloads by remember(repository) { repository.observe() }.collectAsState(initial = remember(repository) { repository.list() })
    var playing by remember { mutableStateOf<NativeDownloadRecord?>(null) }
    var missingVideo by rememberSaveable { mutableStateOf(false) }
    var showLocal by rememberSaveable { mutableStateOf(false) }
    BackHandler(showLocal) { showLocal = false }
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (showLocal) {
            PageHeader("Local videos", back = { showLocal = false })
            LocalLibrary()
        } else {
            PageHeader("Downloads") {
                TextButton(onClick = { showLocal = true }) { Text("Local videos") }
            }
            if (downloads.isEmpty()) {
                LibraryEmptyState(
                    R.drawable.ic_download, "No downloads yet",
                    "Download a video from the player or an episode list.", Modifier.fillMaxSize(),
                )
            } else {
                val (completed, transfers) = downloads.partition { it.status == NativeDownloadStatus.COMPLETED }
                LazyColumn(
                    Modifier.springEdge().fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    for ((heading, records) in listOf("Transfers" to transfers, "Downloaded videos" to completed)) {
                        if (records.isEmpty()) continue
                        item(key = heading) {
                            Text(heading, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleMedium)
                        }
                        items(records, key = { it.id }) { record ->
                            DownloadCard(record, repository) {
                                if (File(record.localPath).isFile) playing = record else missingVideo = true
                            }
                        }
                    }
                }
            }
        }
    }
    playing?.let { record ->
        val source = Source(record.displayTitle, Uri.fromFile(File(record.localPath)).toString())
        NativePlayerDialog(source, onClose = { playing = null }, art = record.artwork)
    }
    if (missingVideo) {
        AirFlixAlert(
            onDismissRequest = { missingVideo = false },
            title = { Text("Video file is missing") },
            text = { Text("The file may have been moved or deleted. Download it again to play it.") },
            confirmButton = { TextButton(onClick = { missingVideo = false }) { Text("Close") } },
        )
    }
}

private val episodeNumber = Regex("""\b(?:S\d{1,3}\s*E\d{1,4}|(?:Episode|Ep\.?)[\s.-]*\d{1,4})\b""", RegexOption.IGNORE_CASE)
private val titleYear = Regex("""\s*\((\d{4})\)\s*$""")

internal val NativeDownloadRecord.displayTitle: String
    get() {
        val titleParts = title.split(" · ", limit = 2)
        val main = titleParts.first().trim().ifEmpty { "Downloaded video" }
        val episode = titleParts.getOrNull(1)?.let { episodeNumber.find(it)?.value }
        return if (episode != null && !main.contains(episode, ignoreCase = true)) "$main · $episode" else main
    }

@Composable
private fun DownloadCard(record: NativeDownloadRecord, repository: NativeDownloadRepository, play: () -> Unit) {
    var options by remember { mutableStateOf(false) }
    val active = record.status == NativeDownloadStatus.DOWNLOADING || record.status == NativeDownloadStatus.QUEUED
    Surface(color = AirFlixSurface, shape = AirFlixCardShape, border = BorderStroke(1.dp, AirFlixEdge)) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 11.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                DownloadArtwork(record)
                Text(
                    record.displayTitle,
                    Modifier.weight(1f).padding(start = 10.dp, end = 4.dp),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                when (record.status) {
                    NativeDownloadStatus.COMPLETED -> DownloadAction(R.drawable.flow_play, "Play", play)
                    NativeDownloadStatus.QUEUED, NativeDownloadStatus.DOWNLOADING ->
                        DownloadAction(R.drawable.flow_pause, "Pause") { repository.pause(record.id) }
                    NativeDownloadStatus.PAUSED ->
                        DownloadAction(R.drawable.flow_play, "Resume") { repository.resume(record.id) }
                    else -> DownloadAction(R.drawable.replay, "Retry") { repository.resume(record.id) }
                }
                Box {
                    IconButton(onClick = { options = true }, modifier = Modifier.size(38.dp)) {
                        Icon(painterResource(R.drawable.ic_more_vert), "Options for ${record.displayTitle}", Modifier.size(19.dp))
                    }
                    AirFlixMenu(options, { options = false }) {
                        if (active || record.status == NativeDownloadStatus.PAUSED) {
                            DropdownMenuItem(text = { Text("Cancel transfer") }, onClick = {
                                options = false
                                repository.cancel(record.id)
                            })
                        }
                        DropdownMenuItem(text = { Text("Remove") }, onClick = {
                            options = false
                            repository.remove(record.id)
                        })
                    }
                }
            }
            Text(
                record.statusText,
                Modifier.fillMaxWidth().padding(top = 8.dp),
                color = AirFlixMuted, fontSize = 12.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            val progress = record.progressFraction
            if (progress != null && (active || record.status == NativeDownloadStatus.PAUSED)) {
                Box(
                    Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape)
                        .background(AirFlixRaised).progressSemantics(progress),
                ) {
                    if (progress > 0f) Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White, CircleShape))
                }
            } else if (active) {
                LinearProgressIndicator(
                    Modifier.fillMaxWidth().padding(top = 8.dp).height(4.dp).clip(CircleShape),
                    color = Color.White, trackColor = AirFlixRaised,
                )
            }
        }
    }
}

@Composable
private fun DownloadAction(icon: Int, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(44.dp)) {
        Box(Modifier.size(34.dp).background(AirFlixRaised, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(19.dp), tint = Color.White)
        }
    }
}

@Composable
private fun DownloadArtwork(record: NativeDownloadRecord) {
    val completed = record.status == NativeDownloadStatus.COMPLETED
    val image by produceState<Any?>(record.artwork.ifBlank { null }, record.id, record.artwork, completed) {
        value = record.artwork.ifBlank { null }
        if (value != null) return@produceState
        value = lookupDownloadPoster(record.title.substringBefore(" · ").trim())
            ?: if (completed) downloadVideoFrame(record.localPath) else null
    }
    Box(Modifier.size(44.dp, 64.dp).clip(AirFlixArtShape).background(AirFlixRaised), contentAlignment = Alignment.Center) {
        Icon(painterResource(R.drawable.ic_download), null, Modifier.size(20.dp), tint = AirFlixMuted)
        AsyncImage(image, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
    }
}

private suspend fun lookupDownloadPoster(label: String): String? = coroutineScope {
    val year = titleYear.find(label)?.groupValues?.get(1)
    val title = label.replace(titleYear, "").trim()
    if (title.isEmpty()) return@coroutineScope null
    val endpoints = listOf("movie", "series").map { type ->
        async {
            try {
                searchMovies(title, type, sortByRating = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                emptyList()
            }
        }
    }
    endpoints.flatMap { it.await() }
        .filter { item -> item.title.equals(title, ignoreCase = true) && item.poster.isNotBlank() && item.poster != "null" }
        .filter { year == null || it.year.startsWith(year) }
        .maxByOrNull { it.year.take(4).toIntOrNull() ?: 0 }
        ?.poster
}

private suspend fun downloadVideoFrame(path: String) = withContext(Dispatchers.IO) {
    if (!File(path).isFile) return@withContext null
    runCatching {
        val retriever = MediaMetadataRetriever()
        try {
            retriever.setDataSource(path)
            if (android.os.Build.VERSION.SDK_INT >= 27) {
                retriever.getScaledFrameAtTime(-1L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 120, 180)
            }
            else retriever.frameAtTime
        } finally {
            retriever.release()
        }
    }.getOrNull()
}
