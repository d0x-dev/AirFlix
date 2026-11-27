package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.SubcomposeAsyncImage
import coil.compose.SubcomposeAsyncImageContent

internal fun synopsisLogoUrl(logo: String?, imdbId: String?): String? =
    logo?.trim()?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
        ?: imdbId?.takeIf { it.matches(Regex("tt[0-9]+")) }?.let { "https://images.metahub.space/logo/medium/$it/img" }

@Composable
internal fun SynopsisTitle(title: String, logo: String?, imdbId: String?, modifier: Modifier = Modifier, centered: Boolean = false) {
    val artwork = synopsisLogoUrl(logo, imdbId)
    val plainTitle: @Composable () -> Unit = {
        Text(title, textAlign = if (centered) androidx.compose.ui.text.style.TextAlign.Center else androidx.compose.ui.text.style.TextAlign.Start,
            maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, color = Color.White, fontSize = 31.sp, fontWeight = FontWeight.Bold, lineHeight = 35.sp)
    }
    Box(modifier) {
        if (artwork == null) plainTitle()
        else key(title, artwork) {
            SubcomposeAsyncImage(
                model = artwork,
                contentDescription = title,
                contentScale = ContentScale.Fit,
                alignment = if (centered) Alignment.Center else Alignment.CenterStart,
                loading = { plainTitle() },
                error = { plainTitle() },
                success = { SubcomposeAsyncImageContent(modifier = if (centered) Modifier.size(280.dp, 94.dp) else Modifier.size(220.dp, 64.dp)) },
            )
        }
    }
}
