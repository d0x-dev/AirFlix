package dev.airflix.nativeapp.ui.screens

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.ripple
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import dev.airflix.nativeapp.ProviderExtension
import dev.airflix.nativeapp.R

@Composable
internal fun AirFlixNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    dynamicHomeScreen: Boolean = true,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onSelect: (String) -> Unit,
) {
    if (dynamicHomeScreen) {
        FloatingPillNavigationBar(
            selected = selected,
            labels = labels,
            hideDownloads = hideDownloads,
            backdrop = backdrop,
            origin = origin,
            palette = palette,
            onSelect = onSelect,
        )
    } else {
        ClassicNavigationBar(
            selected = selected,
            labels = labels,
            hideDownloads = hideDownloads,
            onSelect = onSelect,
        )
    }
}

@Composable
private fun FloatingPillNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onSelect: (String) -> Unit,
) {
    val wash = palette?.wash ?: Color(0xFF141416)
    val accent = palette?.accent ?: Color.White

    // Morph background wash adapting dynamically to screen background
    val pillBg = remember(wash, backdrop) {
        wash.copy(alpha = if (backdrop != null) 0.52f else 0.86f)
    }

    Box(
        Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .widthIn(max = 410.dp)
                .fillMaxWidth()
                .height(64.dp)
                .shadow(
                    elevation = 18.dp,
                    shape = CircleShape,
                    ambientColor = wash.copy(alpha = 0.70f),
                    spotColor = Color.Black.copy(alpha = 0.85f),
                )
                .clip(CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            // Real-time backdrop blur + refraction lens sample if available
            if (backdrop != null) {
                BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = true)
            }

            // Morph blur tint and specular highlights matching background palette
            Box(
                Modifier
                    .matchParentSize()
                    .background(pillBg)
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                accent.copy(alpha = 0.20f),
                                wash.copy(alpha = 0.10f),
                                Color.Black.copy(alpha = 0.35f),
                            )
                        )
                    )
            )

            // Dynamic glassy rim border matching background palette
            Box(
                Modifier
                    .matchParentSize()
                    .border(
                        0.5.dp,
                        Brush.verticalGradient(
                            listOf(
                                accent.copy(alpha = 0.45f),
                                wash.copy(alpha = 0.20f),
                                accent.copy(alpha = 0.30f),
                            )
                        ),
                        CircleShape,
                    )
            )

            Row(
                Modifier
                    .fillMaxSize()
                    .selectableGroup()
                    .padding(horizontal = 6.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val destinations = listOf("Home", "TV", "Downloads", "Watchlist", "Settings")
                    .filterNot { hideDownloads && it == "Downloads" }

                destinations.forEach { destination ->
                    val active = selected == destination
                    val interactionSource = remember(destination) { MutableInteractionSource() }

                    val activeCapsuleBg = remember(active, accent, wash) {
                        if (active) {
                            Brush.horizontalGradient(
                                listOf(
                                    accent.copy(alpha = 0.22f),
                                    wash.copy(alpha = 0.15f),
                                    accent.copy(alpha = 0.22f),
                                )
                            )
                        } else null
                    }

                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .padding(horizontal = 3.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .then(
                                if (active && activeCapsuleBg != null) {
                                    Modifier
                                        .background(activeCapsuleBg)
                                        .border(0.5.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(22.dp))
                                } else Modifier
                            )
                            .pressFeedback(interactionSource)
                            .clickable(
                                interactionSource = interactionSource,
                                indication = ripple(bounded = true, radius = 28.dp),
                                role = Role.Tab,
                                onClick = { onSelect(destination) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            when (destination) {
                                "Home" -> Icon(
                                    painter = painterResource(R.drawable.ic_home),
                                    contentDescription = "Home",
                                    modifier = Modifier.size(23.dp),
                                    tint = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                                )
                                "Downloads" -> Icon(
                                    painter = painterResource(R.drawable.ic_download),
                                    contentDescription = "Downloads",
                                    modifier = Modifier.size(23.dp),
                                    tint = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                                )
                                "TV" -> AirFlixIcon("tv", size = 23.dp, color = if (active) Color.White else Color.White.copy(alpha = .65f))
                                "Watchlist" -> Icon(
                                    painter = painterResource(if (active) R.drawable.watch_bookmark_filled else R.drawable.watch_bookmark),
                                    contentDescription = "Watchlist",
                                    modifier = Modifier.size(23.dp),
                                    tint = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                                )
                                else -> Icon(
                                    painter = painterResource(R.drawable.ic_settings_nav),
                                    contentDescription = "Settings",
                                    modifier = Modifier.size(23.dp),
                                    tint = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                                )
                            }
                            if (labels) {
                                Text(
                                    text = if (destination == "TV") "TV" else destination,
                                    modifier = Modifier.padding(top = 2.dp),
                                    color = if (active) Color.White else Color.White.copy(alpha = 0.65f),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ClassicNavigationBar(
    selected: String,
    labels: Boolean,
    hideDownloads: Boolean,
    onSelect: (String) -> Unit,
) {
    Surface(color = MaterialTheme.colorScheme.surface, contentColor = Color.White) {
        Row(
            Modifier.fillMaxWidth().selectableGroup().navigationBarsPadding().height(if (labels) 66.dp else 54.dp),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            listOf("Home", "TV", "Downloads", "Watchlist", "Settings").filterNot { hideDownloads && it == "Downloads" }.forEach { destination ->
                val active = selected == destination
                val glyph = when (destination) {
                    "Home" -> "home"
                    "Downloads" -> "download"
                    "TV" -> "tv"
                    "Watchlist" -> "bookmark"
                    else -> "settings"
                }
                val interactionSource = remember(destination) { MutableInteractionSource() }
                Column(
                    Modifier.weight(1f).fillMaxHeight().semantics { if (!labels) contentDescription = destination }
                        .pressFeedback(interactionSource)
                        .selectable(selected = active, interactionSource = interactionSource, indication = null,
                            role = Role.Tab) { onSelect(destination) },
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Box(Modifier.size(52.dp, 30.dp).background(if (active) AirFlixRaised else Color.Transparent,
                        CircleShape), contentAlignment = Alignment.Center) {
                        AirFlixIcon(glyph, size = 22.dp, color = if (active) Color.White else AirFlixMuted)
                    }
                    if (labels) {
                        Text(
                            destination,
                            Modifier.padding(top = 3.dp),
                            color = if (active) Color.White else AirFlixMuted,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun ProviderDrawerPanel(
    visible: Boolean,
    providers: List<ProviderExtension>,
    selectedProvider: String,
    dynamicHomeScreen: Boolean = true,
    amoled: Boolean = false,
    backdrop: GraphicsLayer? = null,
    origin: Offset = Offset.Zero,
    palette: SynopsisPalette? = null,
    onClose: () -> Unit,
    onSelectProvider: (ProviderExtension) -> Unit,
    onSelectTv: () -> Unit = {},
    onSelectDownloads: () -> Unit,
    onSelectSettings: () -> Unit,
    onManageProviders: () -> Unit,
) {
    val wash = palette?.wash ?: Color(0xFF141416)
    val accent = palette?.accent ?: Color.White
    val sheetShape = RoundedCornerShape(topEnd = 22.dp, bottomEnd = 22.dp)
    val sheetBg = when {
        dynamicHomeScreen -> wash.copy(alpha = if (backdrop != null) 0.56f else 0.88f)
        amoled -> Color.Black
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(durationMillis = 280, easing = FastOutSlowInEasing)),
        exit = fadeOut(tween(durationMillis = 230, easing = FastOutSlowInEasing)),
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color(0x88000000))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onClose,
                ),
        ) {
            Box(
                modifier = Modifier
                    .animateEnterExit(
                        enter = slideInHorizontally(
                            animationSpec = tween(durationMillis = 340, easing = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)),
                            initialOffsetX = { -it },
                        ),
                        exit = slideOutHorizontally(
                            animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
                            targetOffsetX = { -it },
                        ),
                    )
                    .width(310.dp)
                    .fillMaxHeight()
                    .shadow(
                        elevation = 24.dp,
                        shape = sheetShape,
                        ambientColor = if (dynamicHomeScreen) wash.copy(alpha = 0.70f) else Color.Black.copy(alpha = 0.85f),
                        spotColor = Color.Black.copy(alpha = 0.90f),
                    )
                    .clip(sheetShape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {},
                    ),
            ) {
                if (dynamicHomeScreen && backdrop != null) {
                    BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = false)
                }
                Box(
                    Modifier
                        .matchParentSize()
                        .background(sheetBg)
                        .then(
                            if (dynamicHomeScreen) {
                                Modifier.background(
                                    Brush.verticalGradient(
                                        listOf(
                                            accent.copy(alpha = 0.16f),
                                            wash.copy(alpha = 0.08f),
                                            Color.Black.copy(alpha = 0.34f),
                                        )
                                    )
                                )
                            } else Modifier
                        )
                        .border(
                            width = 0.6.dp,
                            brush = if (dynamicHomeScreen) {
                                Brush.verticalGradient(
                                    listOf(
                                        accent.copy(alpha = 0.42f),
                                        wash.copy(alpha = 0.18f),
                                        accent.copy(alpha = 0.28f),
                                    )
                                )
                            } else {
                                SolidColor(if (amoled) Color.White.copy(alpha = 0.12f) else AirFlixEdge)
                            },
                            shape = sheetShape,
                        )
                )

                Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                    Column(Modifier.padding(start = 22.dp, end = 18.dp, top = 24.dp, bottom = 18.dp)) {
                        Text("Choose source", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = .08f))
                    androidx.compose.foundation.lazy.LazyColumn(
                        Modifier.springEdge().weight(1f).padding(horizontal = 8.dp),
                    ) {
                        items(providers.size, key = { providers[it].value }) { index ->
                            val provider = providers[index]
                            val chosen = provider.value == selectedProvider
                            val chosenModifier = if (chosen) {
                                if (dynamicHomeScreen) {
                                    Modifier
                                        .background(
                                            Brush.horizontalGradient(
                                                listOf(
                                                    accent.copy(alpha = 0.22f),
                                                    wash.copy(alpha = 0.15f),
                                                    accent.copy(alpha = 0.22f),
                                                )
                                            )
                                        )
                                        .border(0.5.dp, accent.copy(alpha = 0.35f), AirFlixCardShape)
                                } else {
                                    Modifier.background(Color.White.copy(alpha = if (amoled) .10f else .08f))
                                }
                            } else Modifier

                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                    .clip(AirFlixCardShape)
                                    .then(chosenModifier)
                                    .pressAction { onSelectProvider(provider) }
                                    .padding(horizontal = 14.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                if (provider.value.equals("airflix", true)) {
                                    Image(
                                        painter = painterResource(R.drawable.airflix_icon),
                                        contentDescription = null,
                                        modifier = Modifier.size(25.dp).clip(RoundedCornerShape(6.dp)),
                                    )
                                } else if (provider.icon.isNotBlank()) {
                                    AsyncImage(provider.icon, provider.displayName, Modifier.size(25.dp).clip(RoundedCornerShape(6.dp)))
                                } else {
                                    AirFlixIcon("play", Modifier.size(24.dp), size = 21.dp, color = if (chosen) Color.White else AirFlixMuted)
                                }
                                Text(
                                    provider.displayName,
                                    Modifier.weight(1f).padding(start = 12.dp),
                                    color = if (chosen) Color.White else Color(0xFFD9D9DC),
                                    fontSize = 16.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (chosen) AirFlixIcon("check", size = 18.dp, color = Color.White)
                            }
                        }
                        if (providers.isEmpty()) {
                            item {
                                Text(
                                    "No providers installed",
                                    Modifier.padding(20.dp),
                                    color = AirFlixMuted,
                                )
                            }
                        }
                    }
                    HorizontalDivider(color = Color.White.copy(alpha = .08f))
                    DrawerAction("Live TV", "tv", onSelectTv)
                    DrawerAction("Downloads", "download", onSelectDownloads)
                    DrawerAction("Provider Manager", "play", onManageProviders)
                    DrawerAction("Settings", "settings", onSelectSettings)
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

@Composable
private fun DrawerAction(title: String, icon: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(AirFlixCardShape).pressAction(onClick = onClick).padding(horizontal = 21.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AirFlixIcon(icon, size = 22.dp, color = AirFlixMuted)
        Text(title, Modifier.padding(start = 17.dp), color = Color.White, fontSize = 16.sp)
    }
}

@Composable
internal fun HomeGlassAction(
    @DrawableRes icon: Int,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 44.dp,
    iconSize: Dp = 22.dp,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Color.Black.copy(alpha = 0.35f), CircleShape)
            .background(
                Brush.verticalGradient(
                    listOf(
                        Color.White.copy(alpha = 0.18f),
                        Color.White.copy(alpha = 0.06f),
                        Color.Black.copy(alpha = 0.18f),
                    )
                ),
                CircleShape,
            )
            .border(
                0.5.dp,
                Brush.linearGradient(
                    listOf(
                        Color.White.copy(alpha = 0.45f),
                        Color.White.copy(alpha = 0.12f),
                        Color.White.copy(alpha = 0.32f),
                    )
                ),
                CircleShape,
            )
            .pressFeedback(source)
            .clickable(
                interactionSource = source,
                indication = ripple(bounded = false, radius = size / 2),
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = label,
            modifier = Modifier.size(iconSize),
            tint = Color.White,
        )
    }
}

@Composable
internal fun HomeActions(openMenu: () -> Unit, openSearch: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HomeGlassAction(R.drawable.menu_lines, "Open menu", openMenu, size = 44.dp, iconSize = 22.dp)
        HomeGlassAction(R.drawable.provider_search, "Search titles", openSearch, size = 44.dp, iconSize = 22.dp)
    }
}

@Composable
internal fun ProviderHero(
    image: String,
    title: String,
    genres: List<String>,
    logo: String?,
    imdbId: String?,
    palette: SynopsisPalette? = null,
    dynamicBg: Boolean = false,
    onSelect: () -> Unit,
) {
    var loadingArtwork by remember(image) { mutableStateOf(image.isNotBlank()) }
    val heroBg = if (dynamicBg && palette != null) palette.wash else AirFlixSurface
    val heroShape = if (dynamicBg) RectangleShape else HomeHeroShape
    Box(Modifier.fillMaxWidth().height(HomeHeroHeight).clip(heroShape).background(heroBg)) {
        if (loadingArtwork) HomeArtworkSkeleton(Modifier.matchParentSize())
        AsyncImage(
            model = image,
            contentDescription = null,
            modifier = Modifier.matchParentSize(),
            contentScale = ContentScale.Crop,
            onSuccess = { loadingArtwork = false },
            onError = { loadingArtwork = false },
        )
        if (dynamicBg && palette != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && image.isNotBlank()) {
            Box(
                Modifier.matchParentSize().graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
                    val mask = Brush.verticalGradient(.55f to Color.Transparent, .85f to Color.Black)
                    onDrawWithContent {
                        drawContent()
                        drawRect(mask, blendMode = BlendMode.DstIn)
                    }
                },
            ) {
                AsyncImage(
                    model = image,
                    contentDescription = null,
                    modifier = Modifier.matchParentSize().blur(48.dp, BlurredEdgeTreatment.Rectangle),
                    contentScale = ContentScale.Crop,
                )
            }
        }
        val scrim = if (dynamicBg && palette != null) {
            Brush.verticalGradient(
                .0f to Color.Black.copy(alpha = .22f),
                .28f to Color.Black.copy(alpha = .08f),
                .45f to Color.Transparent,
                .65f to palette.wash.copy(.30f),
                .82f to palette.wash.copy(.72f),
                .94f to palette.wash.copy(.95f),
                1f to palette.wash,
            )
        } else {
            HomeHeroScrim
        }
        Box(Modifier.matchParentSize().background(scrim))
        Column(
            Modifier.align(Alignment.BottomCenter).padding(horizontal = 20.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            SynopsisTitle(title, logo, imdbId, centered = true)
            if (genres.isNotEmpty()) Text(
                genres.take(3).joinToString("  ·  "),
                Modifier.padding(top = 6.dp),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val btnContainer = if (dynamicBg && palette != null) palette.accent else MaterialTheme.colorScheme.primary
            val isLight = btnContainer.luminance() > 0.5f
            val btnContent = if (isLight) Color.Black else Color.White
            Button(
                onClick = onSelect,
                modifier = Modifier.padding(top = 14.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = btnContainer,
                    contentColor = btnContent,
                ),
            ) {
                Icon(painterResource(R.drawable.flow_play), null, Modifier.size(16.dp), tint = btnContent)
                Spacer(Modifier.width(8.dp))
                Text("Watch now", color = btnContent)
            }
        }
    }
}

internal val HomeHeroShape = RoundedCornerShape(bottomStart = 28.dp, bottomEnd = 28.dp)
internal val HomeHeroHeight = 410.dp
internal val HomeHeroScrim = Brush.verticalGradient(
    0f to Color.Black.copy(.2f), .28f to Color.Black.copy(.08f),
    .7f to Color.Black.copy(.72f), 1f to AirFlixBlack,
)
