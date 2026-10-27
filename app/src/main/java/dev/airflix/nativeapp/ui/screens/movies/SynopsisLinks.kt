package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.R

@Composable
internal fun SynopsisHeader(
    image: String, title: String, logo: String?, imdbId: String?, details: List<String>,
    saved: Boolean, onSave: () -> Unit, onBack: () -> Unit, onRefresh: (() -> Unit)? = null,
    storyIdentity: TmdbStoryIdentity? = null, onOpenStory: (() -> Unit)? = null,
) {
    Box(Modifier.fillMaxWidth().height(320.dp).background(AirFlixSurface)) {
        AsyncImage(image, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
            0f to Color.Black.copy(.3f), .36f to Color.Transparent, .73f to Color.Black.copy(.72f), 1f to Color.Black,
        )))
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 12.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            HeaderButton(R.drawable.provider_back, "Back", onBack)
            Spacer(Modifier.weight(1f))
            if (onRefresh != null) HeaderButton(R.drawable.provider_refresh, "Refresh details", onRefresh)
            Spacer(Modifier.width(6.dp))
            HeaderButton(R.drawable.watch_bookmark, if (saved) "Remove from watchlist" else "Add to watchlist", onSave, saved)
        }
        Column(Modifier.align(Alignment.BottomStart).padding(start = 18.dp, end = 18.dp, bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SynopsisTitle(title, logo, imdbId)
            if (details.isNotEmpty()) Text(details.filter(String::isNotBlank).distinct().joinToString("  ·  "),
                color = Color.White.copy(alpha = .78f), style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (storyIdentity != null && onOpenStory != null) StoryAction(storyIdentity, onOpenStory)
        }
    }
}

@Composable
private fun HeaderButton(icon: Int, label: String, click: () -> Unit, selected: Boolean = false) {
    IconButton(onClick = click, modifier = Modifier.size(48.dp)
        .background(if (selected) Color.White else Color.Black.copy(.66f), CircleShape).border(1.dp, AirFlixEdge, CircleShape)) {
        Icon(painterResource(icon), label, Modifier.size(22.dp), tint = if (selected) Color.Black else Color.White)
    }
}

@Composable
internal fun LinkGroupSelector(
    labels: List<String>,
    selected: Int,
    palette: SynopsisPalette? = null,
    select: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val glassBg = Color.White.copy(alpha = 0.08f).compositeOver(palette?.wash?.copy(alpha = 0.30f) ?: Color.Transparent)
    val glassBorder = Color.White.copy(alpha = 0.14f)

    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 10.dp)) {
        val width = maxWidth
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(glassBg, shape)
                .border(1.dp, glassBorder, shape)
                .clickable { open = true }
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f), CircleShape)
                    .border(1.dp, Color.White.copy(alpha = 0.15f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.play),
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.size(14.dp),
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    text = "SOURCE / SEASON",
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.8.sp,
                    ),
                    color = Color.White.copy(alpha = 0.55f),
                    maxLines = 1,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = labels.getOrNull(selected) ?: "Select a link group",
                    color = Color.White,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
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
                    contentDescription = "Select group",
                    modifier = Modifier.size(20.dp).rotate(if (open) 180f else 0f),
                    tint = Color.White,
                )
            }
        }
        val menuBg = Color(0xFF141416).copy(alpha = 0.96f).compositeOver(palette?.wash?.copy(alpha = 0.25f) ?: Color.Transparent)
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            modifier = Modifier
                .width(width)
                .heightIn(max = 380.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(menuBg, RoundedCornerShape(16.dp))
                .border(1.dp, Color.White.copy(alpha = 0.15f), RoundedCornerShape(16.dp)),
        ) {
            labels.forEachIndexed { index, label ->
                val isSelected = index == selected
                DropdownMenuItem(
                    text = {
                        Text(
                            label,
                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.75f),
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            fontSize = 14.sp,
                        )
                    },
                    trailingIcon = {
                        if (isSelected) {
                            AirFlixIcon("check", size = 16.dp, color = Color.White)
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(if (isSelected) Modifier.background(Color.White.copy(alpha = 0.12f)) else Modifier),
                    onClick = {
                        open = false
                        select(index)
                    },
                )
            }
        }
    }
}

@Composable
internal fun SynopsisLinkCard(target: StreamTarget, quality: String, download: () -> Unit, play: () -> Unit) {
    val cardShape = RoundedCornerShape(16.dp)
    val thumbShape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .clip(cardShape)
            .background(Color.White.copy(alpha = 0.07f), cardShape)
            .border(1.dp, Color.White.copy(alpha = 0.10f), cardShape)
            .clickable(onClick = play)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            modifier = Modifier
                .size(width = 96.dp, height = 60.dp)
                .clip(thumbShape)
                .border(1.dp, Color.White.copy(alpha = 0.15f), thumbShape)
                .background(Color.White.copy(alpha = 0.05f)),
            contentAlignment = Alignment.Center,
        ) {
            if (target.image.isNotBlank()) {
                AsyncImage(
                    model = target.image,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painter = painterResource(R.drawable.play),
                    contentDescription = null,
                    modifier = Modifier.size(13.dp),
                    tint = Color.White,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            val label = quality.ifBlank { "Episode" }
            Text(
                text = label.uppercase(),
                style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                ),
                color = Color.White.copy(alpha = 0.55f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = target.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                ),
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (target.description.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = target.description,
                    style = MaterialTheme.typography.bodySmall.copy(lineHeight = 16.sp),
                    color = Color.White.copy(alpha = 0.65f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, Color.White.copy(alpha = 0.12f), CircleShape)
                .clickable(onClick = download),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                painter = painterResource(R.drawable.ic_download),
                contentDescription = "Download ${target.title}",
                tint = Color.White,
                modifier = Modifier.size(17.dp),
            )
        }
    }
}

@Composable
internal fun SynopsisSkeleton(onBack: () -> Unit) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(340.dp)
                .background(Color.Black),
        ) {
            AirFlixShimmer(Modifier.fillMaxSize(), radius = 0.dp, color = Color.White.copy(alpha = 0.05f))
            Box(
                Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.7f to Color.Black.copy(0.6f),
                            1f to Color.Black,
                        )
                    )
            )
            Row(
                Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f), CircleShape)
                        .border(0.5.dp, Color.White.copy(alpha = 0.25f), CircleShape),
                ) {
                    Icon(
                        painter = painterResource(R.drawable.provider_back),
                        contentDescription = "Back",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                AirFlixShimmer(
                    Modifier.size(width = 88.dp, height = 44.dp),
                    radius = 22.dp,
                    color = Color.White.copy(alpha = 0.10f),
                )
            }
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .padding(horizontal = 24.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AirFlixShimmer(Modifier.size(width = 220.dp, height = 36.dp), radius = 8.dp, color = Color.White.copy(alpha = 0.12f))
                AirFlixShimmer(Modifier.size(width = 160.dp, height = 14.dp), radius = 4.dp, color = Color.White.copy(alpha = 0.08f))
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AirFlixShimmer(Modifier.size(52.dp), radius = 26.dp, color = Color.White.copy(alpha = 0.08f))
            AirFlixShimmer(Modifier.size(70.dp), radius = 35.dp, color = Color.White.copy(alpha = 0.14f))
            AirFlixShimmer(Modifier.size(52.dp), radius = 26.dp, color = Color.White.copy(alpha = 0.08f))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            AirFlixShimmer(Modifier.size(width = 80.dp, height = 18.dp), radius = 4.dp, color = Color.White.copy(alpha = 0.10f))
            AirFlixShimmer(Modifier.fillMaxWidth().height(14.dp), radius = 4.dp, color = Color.White.copy(alpha = 0.06f))
            AirFlixShimmer(Modifier.fillMaxWidth(0.85f).height(14.dp), radius = 4.dp, color = Color.White.copy(alpha = 0.06f))
        }
        Spacer(Modifier.height(8.dp))
        SynopsisEpisodeSkeleton()
    }
}

@Composable
internal fun SynopsisEpisodeSkeleton() {
    val cardShape = RoundedCornerShape(16.dp)
    repeat(4) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .clip(cardShape)
                .background(Color.White.copy(alpha = 0.04f), cardShape)
                .border(1.dp, Color.White.copy(alpha = 0.07f), cardShape)
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AirFlixShimmer(
                Modifier.size(width = 96.dp, height = 60.dp),
                radius = 10.dp,
                color = Color.White.copy(alpha = 0.06f),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                AirFlixShimmer(
                    Modifier.fillMaxWidth(0.35f).height(10.dp),
                    radius = 4.dp,
                    color = Color.White.copy(alpha = 0.05f),
                )
                Spacer(Modifier.height(8.dp))
                AirFlixShimmer(
                    Modifier.fillMaxWidth(0.75f).height(15.dp),
                    radius = 5.dp,
                    color = Color.White.copy(alpha = 0.07f),
                )
                Spacer(Modifier.height(6.dp))
                AirFlixShimmer(
                    Modifier.fillMaxWidth(0.50f).height(11.dp),
                    radius = 4.dp,
                    color = Color.White.copy(alpha = 0.05f),
                )
            }
            Spacer(Modifier.width(8.dp))
            AirFlixShimmer(
                Modifier.size(36.dp),
                radius = 18.dp,
                color = Color.White.copy(alpha = 0.06f),
            )
        }
    }
}
