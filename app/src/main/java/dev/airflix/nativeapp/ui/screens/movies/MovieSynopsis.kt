package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.fetchJson
import kotlinx.coroutines.CancellationException

@Composable
internal fun MovieSynopsis(movie: Movie, onLogo: (String?) -> Unit) = key(movie.type, movie.id) {
    var cast by remember { mutableStateOf(emptyList<CastMember>()) }
    var description by remember { mutableStateOf(movie.overview.trim().takeUnless { it == "null" }.orEmpty()) }
    var attempt by remember { mutableIntStateOf(0) }
    var loading by remember { mutableStateOf(true) }
    var failed by remember { mutableStateOf(false) }
    var expanded by remember { mutableStateOf(false) }
    var overflows by remember(description) { mutableStateOf(false) }
    LaunchedEffect(attempt) {
        loading = true
        failed = false
        try {
            val meta = fetchJson("https://v3-cinemeta.strem.io/meta/${movie.type}/${Uri.encode(movie.id)}.json").getJSONObject("meta")
            onLogo(meta.optString("logo").takeUnless { it.isBlank() || it == "null" })
            val credits = meta.optJSONArray("cast")
            cast = providerCast(credits?.let { rows ->
                (0 until rows.length()).map { index ->
                    when (val entry = rows.opt(index)) {
                        is org.json.JSONObject -> entry.keys().asSequence().associateWith { entry.opt(it) }
                        else -> entry
                    }
                }
            })
            if (!meta.isNull("description")) meta.optString("description").trim().takeIf { it.isNotBlank() }?.let { description = it }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { failed = true }
        finally { loading = false }
    }
    Column(Modifier.padding(vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        when {
            loading -> Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                repeat(3) { index ->
                    AirFlixShimmer(
                        Modifier.fillMaxWidth(if (index == 0) 1f else if (index == 1) .92f else .74f)
                            .height(14.dp),
                        radius = 8.dp,
                    )
                }
            }
            description.isNotBlank() -> Column {
                Text(
                    description,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 22.sp,
                    maxLines = if (expanded) Int.MAX_VALUE else 3,
                    onTextLayout = { if (!expanded) overflows = it.hasVisualOverflow },
                )
                if (overflows || expanded) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Show less" else "Read more")
                    }
                }
            }
            failed -> TextButton(onClick = { attempt++ }) { Text("Synopsis unavailable · Retry") }
            else -> Text("No synopsis available.")
        }
        CastCards(cast)
    }
}
