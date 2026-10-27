package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.progressSemantics
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.ContinueWatchingEntry
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.ResumeMedia

@Composable
internal fun ContinueWatchingShelf(
    entries: List<ContinueWatchingEntry>,
    onResume: (ContinueWatchingEntry) -> Unit,
    onRemove: (ContinueWatchingEntry) -> Unit,
) {
    if (entries.isEmpty()) return
    var removing by remember { mutableStateOf<ContinueWatchingEntry?>(null) }
    Column(Modifier.padding(top = 18.dp, bottom = 4.dp)) {
        Text(
            "Continue watching", Modifier.padding(start = 20.dp, end = 20.dp, bottom = 10.dp),
            style = MaterialTheme.typography.titleLarge,
        )
        LazyRow(
            Modifier.springEdge(horizontal = true),
            contentPadding = PaddingValues(horizontal = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(entries, key = { it.resumeKey }) { entry ->
                ContinueWatchingCard(entry, onResume = { onResume(entry) }, onRemove = { removing = entry })
            }
        }
    }
    removing?.let { entry ->
        AirFlixAlert(
            onDismissRequest = { removing = null },
            title = { Text("Remove from Continue watching?") },
            text = { Text("Remove the saved position for ${entry.media.title}.") },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(entry)
                    removing = null
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
private fun ContinueWatchingCard(entry: ContinueWatchingEntry, onResume: () -> Unit, onRemove: () -> Unit) {
    val progress = (entry.progress.positionMs.toDouble() / entry.progress.durationMs.coerceAtLeast(1L))
        .toFloat().coerceIn(0f, 1f)
    val episode = (entry.media as? ResumeMedia.Provider)?.episodeTitle?.takeIf { it != entry.media.title }
    val minutes = entry.progress.positionMs / 60_000L
    Column(
        Modifier.width(124.dp).clip(AirFlixArtShape).combinedClickable(
            role = Role.Button, onClickLabel = "Resume ${entry.media.title}", onClick = onResume,
            onLongClickLabel = "Remove from Continue watching", onLongClick = onRemove,
        ),
    ) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(AirFlixArtShape).background(AirFlixSurface),
            contentAlignment = Alignment.Center,
        ) {
            if (entry.media.artwork.isNotBlank()) {
                AsyncImage(entry.media.artwork, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop)
            } else {
                Icon(painterResource(R.drawable.flow_play), null, Modifier.size(30.dp), tint = AirFlixMuted)
            }
        }
        Text(
            entry.media.title, Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (episode != null) {
            Text(episode, style = MaterialTheme.typography.labelMedium, color = AirFlixMuted, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier.fillMaxWidth().padding(top = 6.dp).height(3.dp).clip(CircleShape)
                .background(AirFlixRaised).progressSemantics(progress),
        ) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White, CircleShape))
        }
        Text(
            if (minutes < 1) "Under 1 min watched" else "$minutes min watched",
            Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelSmall, color = AirFlixMuted,
        )
    }
}
