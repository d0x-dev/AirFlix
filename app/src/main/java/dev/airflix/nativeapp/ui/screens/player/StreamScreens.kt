package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.airflix.nativeapp.Movie
import dev.airflix.nativeapp.NativeProviderManager
import dev.airflix.nativeapp.ProviderContentRef
import dev.airflix.nativeapp.R

@Composable
internal fun StreamPicker(
    movie: Movie,
    manager: NativeProviderManager,
    onProviderSelect: (ProviderContentRef) -> Unit,
    palette: SynopsisPalette? = null,
) {
    var searchOpen by remember(movie.id) { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(16.dp)
    val glassBg = Color.White.copy(alpha = 0.08f).compositeOver(palette?.wash?.copy(alpha = 0.30f) ?: Color.Transparent)
    val glassBorder = Color.White.copy(alpha = 0.14f)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .background(glassBg, cardShape)
            .border(1.dp, glassBorder, cardShape)
            .clickable { searchOpen = true }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            modifier = Modifier
                .size(42.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.provider_search),
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(20.dp),
            )
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = "STREAM SOURCES / PROVIDERS",
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp,
                ),
                color = Color.White.copy(alpha = 0.55f),
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "Find stream links in providers",
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
                color = Color.White,
            )
        }
        Box(
            modifier = Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f), CircleShape)
                .border(0.5.dp, Color.White.copy(alpha = 0.15f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.expand_more),
                contentDescription = "Search",
                tint = Color.White,
                modifier = Modifier.size(18.dp).rotate(-90f),
            )
        }
    }
    if (searchOpen) {
        Dialog(
            onDismissRequest = { searchOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 18.dp)) {
                PageHeader("${movie.title} · Providers", back = { searchOpen = false })
                ProviderSearchResults(
                    query = movie.title,
                    manager = manager,
                    onSelect = { item ->
                        searchOpen = false
                        onProviderSelect(item)
                    },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}
