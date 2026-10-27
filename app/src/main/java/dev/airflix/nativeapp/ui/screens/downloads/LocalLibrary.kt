package dev.airflix.nativeapp.ui.screens

import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.airflix.nativeapp.R
import dev.airflix.nativeapp.Source

@Composable
internal fun LocalLibrary() {
    val context = LocalContext.current
    val prefs = context.getSharedPreferences("library", 0)
    var videos by remember { mutableStateOf(prefs.all.mapValues { it.value.toString() }) }
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var playing by rememberSaveable { mutableStateOf(false) }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val name = context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            } ?: "Video"
            prefs.edit().putString(uri.toString(), name).apply()
            videos = videos + (uri.toString() to name)
            selected = uri.toString()
            error = null
        }.onFailure { error = "Could not open the selected file." }
    }
    val back = { if (playing) playing = false else selected = null; error = null }
    BackHandler(selected != null) { back() }
    Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
        val key = selected
        if (key == null) {
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("On this device", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                Button(onClick = { picker.launch(arrayOf("video/*")) }) {
                    Icon(painterResource(R.drawable.provider_add), null, Modifier.size(18.dp))
                    Spacer(Modifier.width(7.dp))
                    Text("Add video")
                }
            }
            if (videos.isEmpty()) LibraryEmptyState(
                R.drawable.ic_download, "No local videos",
                "Add a video from your device to play it here.", Modifier.weight(1f).fillMaxWidth(),
            ) else LazyColumn(Modifier.springEdge().weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(videos.keys.sortedBy { videos[it] }) { id ->
                    Surface(onClick = { selected = id; error = null }, color = AirFlixSurface,
                        shape = AirFlixCardShape, border = androidx.compose.foundation.BorderStroke(1.dp, AirFlixEdge)) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(48.dp).clip(AirFlixArtShape).background(AirFlixRaised), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.flow_play), null, Modifier.size(20.dp), tint = Color.White)
                            }
                            Text(videos[id].orEmpty(), Modifier.weight(1f).padding(horizontal = 12.dp),
                                style = MaterialTheme.typography.bodyMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Icon(painterResource(R.drawable.expand_more), null, Modifier.size(20.dp), tint = AirFlixMuted)
                        }
                    }
                }
            }
        } else {
            Text(videos[key].orEmpty(), Modifier.padding(top = 8.dp, bottom = 14.dp),
                style = MaterialTheme.typography.titleMedium)
            Button(onClick = { error = null; playing = true }) {
                Icon(painterResource(R.drawable.flow_play), null, Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Play video")
            }
            TextButton(onClick = {
                prefs.edit().remove(key).apply()
                runCatching { context.contentResolver.releasePersistableUriPermission(Uri.parse(key), Intent.FLAG_GRANT_READ_URI_PERMISSION) }
                videos = videos - key
                selected = null
            }) { Text("Remove from library") }
        }
        error?.let { Text(it, Modifier.padding(vertical = 8.dp), color = MaterialTheme.colorScheme.error) }
    }
    if (playing && selected != null) {
        NativePlayerDialog(Source(videos[selected].orEmpty(), selected!!), onClose = { playing = false })
    }
}
