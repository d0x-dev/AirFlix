package dev.airflix.nativeapp.ui.screens

import android.net.Uri
import android.util.LruCache
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.fetchJsonArray
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

internal data class CastMember(
    val name: String,
    val portrait: String? = null,
    val role: String? = null,
)

private fun String.nameKey() =
    Normalizer.normalize(trim(), Normalizer.Form.NFD)
        .replace(Regex("""\p{M}+"""), "")
        .lowercase(Locale.ROOT)

private fun Any?.photoUrl(): String? =
    (this as? String)?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }

internal fun providerCast(raw: Any?): List<CastMember> =
    (raw as? List<*>)
        .orEmpty()
        .mapNotNull { value ->
            when (value) {
                is String -> value.trim().takeIf(String::isNotEmpty)?.let { CastMember(it) }
                is Map<*, *> -> {
                    val name =
                        listOf("name", "title", "value").firstNotNullOfOrNull {
                            (value[it] as? String)?.trim()?.takeIf(String::isNotEmpty)
                        } ?: return@mapNotNull null
                    val photo =
                        listOf("image", "photo", "thumbnail", "profile").firstNotNullOfOrNull { key
                            ->
                            when (val image = value[key]) {
                                is Map<*, *> ->
                                    image["medium"].photoUrl() ?: image["original"].photoUrl()
                                else -> image.photoUrl()
                            }
                        }
                    CastMember(
                        name,
                        photo,
                        (value["character"] as? String) ?: value["role"] as? String,
                    )
                }
                else -> null
            }
        }
        .distinctBy { it.name.nameKey() }

private object CastPortraits {
    // Empty entries are confirmed misses. Network failures can be retried on the next visit.
    private val cache = LruCache<String, String>(256)
    private val requests = Semaphore(2)

    suspend fun find(name: String): String? {
        val key = name.nameKey()
        return requests.withPermit {
            cache.get(key)?.let {
                return@withPermit it.ifEmpty { null }
            }
            val matches =
                fetchJsonArray("https://api.tvmaze.com/search/people?q=${Uri.encode(name)}")
            val person =
                (0 until matches.length())
                    .mapNotNull { matches.optJSONObject(it)?.optJSONObject("person") }
                    .filter { it.optString("name").nameKey() == key }
                    .distinctBy { it.optLong("id") }
                    .singleOrNull()
            val images = person?.optJSONObject("image")
            val portrait =
                images?.optString("medium").photoUrl() ?: images?.optString("original").photoUrl()
            cache.put(key, portrait.orEmpty())
            portrait
        }
    }
}

@Composable
internal fun CastCards(cast: List<CastMember>) {
    if (cast.isEmpty()) return
    val uriHandler = LocalUriHandler.current
    Column(Modifier.fillMaxWidth().padding(top = 12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Cast",
                Modifier.weight(1f),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
            )
            if (cast.any { it.portrait == null }) {
                TextButton(onClick = { uriHandler.openUri("https://www.tvmaze.com/") }) {
                    Text("Photos · TVmaze", color = AirFlixMuted, fontSize = 12.sp)
                }
            }
        }
        LazyRow(
            Modifier.springEdge(horizontal = true).fillMaxWidth().padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(cast, key = { it.name }) { member -> CastCard(member) }
        }
    }
}

@Composable
private fun CastCard(member: CastMember) {
    var portrait by remember(member) { mutableStateOf(member.portrait) }
    LaunchedEffect(member) {
        if (member.portrait == null) {
            try {
                portrait = CastPortraits.find(member.name)
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                // Keep the named card visible when the portrait service is unavailable.
            }
        }
    }
    Column(Modifier.width(104.dp).clip(AirFlixCardShape).background(AirFlixSurface).border(.5.dp, AirFlixEdge, AirFlixCardShape)) {
        Box(
            Modifier.fillMaxWidth().aspectRatio(.8f).background(AirFlixRaised),
            contentAlignment = Alignment.Center,
        ) {
            val initials =
                member.name.split(' ').filter(String::isNotBlank).let { words ->
                    listOfNotNull(words.firstOrNull(), words.lastOrNull().takeIf { words.size > 1 })
                        .joinToString("") { word -> word.take(1).uppercase() }
                }
            Text(
                initials,
                Modifier.clearAndSetSemantics {},
                color = Color(0xffd7d7d9),
                style = MaterialTheme.typography.titleLarge,
            )
            portrait?.let { url ->
                AsyncImage(
                    url,
                    null,
                    Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.TopCenter,
                )
            }
        }
        Column(Modifier.padding(horizontal = 9.dp, vertical = 8.dp)) {
            Text(
                member.name,
                fontSize = 14.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            member.role?.takeIf(String::isNotBlank)?.let {
                Text(
                    it,
                    color = AirFlixMuted,
                    fontSize = 12.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
