package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material3.LocalTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.airflix.nativeapp.R

internal val AirFlixBlack = Color(0xFF000000)
internal val AirFlixSurface = Color(0xFF1B1C20)
internal val AirFlixMuted = Color(0xFFB1B2B9)
internal val AirFlixRaised = Color(0xFF28292E)
internal val AirFlixEdge = Color.White.copy(alpha = .13f)
internal val AirFlixCardShape = RoundedCornerShape(16.dp)
internal val AirFlixArtShape = RoundedCornerShape(10.dp)
private val Linotee = FontFamily(Font(R.font.linotee, FontWeight.Normal))

@Composable
internal fun AirFlixShimmer(
    modifier: Modifier = Modifier,
    radius: Dp = 9.dp,
    color: Color = AirFlixSurface,
) {
    val transition = rememberInfiniteTransition(label = "loading shimmer")
    val progress = transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1250, easing = LinearEasing)),
        label = "highlight",
    )
    Box(modifier.clip(RoundedCornerShape(radius)).drawWithCache {
        val width = size.width.coerceAtLeast(1f)
        val highlight = Brush.horizontalGradient(
            listOf(Color.Transparent, Color.White.copy(alpha = .065f), Color.Transparent),
            startX = 0f, endX = width,
        )
        onDrawBehind {
            drawRect(color)
            translate(left = (progress.value * 2f - 1f) * width) { drawRect(highlight) }
        }
    })
}

@Composable
internal fun ProviderHomeLoadingSkeleton() {
    Column(Modifier.fillMaxWidth()) {
        HomeCoverSkeleton()
        repeat(2) {
            Column(Modifier.padding(top = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                AirFlixShimmer(Modifier.padding(start = 18.dp).size(134.dp, 24.dp))
                HomePosterRowSkeleton()
            }
        }
    }
}

@Composable
internal fun HomeCoverSkeleton() {
    Box(Modifier.fillMaxWidth().height(HomeHeroHeight).clip(HomeHeroShape)) {
        HomeArtworkSkeleton(Modifier.matchParentSize())
        Box(Modifier.matchParentSize().background(HomeHeroScrim))
        Column(
            Modifier.align(Alignment.BottomCenter).padding(bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            AirFlixShimmer(Modifier.size(208.dp, 44.dp))
            AirFlixShimmer(Modifier.size(148.dp, 24.dp))
            AirFlixShimmer(Modifier.size(114.dp, 42.dp), radius = 24.dp)
        }
    }
}

@Composable
internal fun HomeArtworkSkeleton(modifier: Modifier) {
    AirFlixShimmer(modifier, radius = 0.dp, color = AirFlixRaised)
}

@Composable
internal fun HomePosterRowSkeleton() {
    LazyRow(
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 18.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(5) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                AirFlixShimmer(Modifier.size(124.dp, 186.dp), radius = 12.dp)
                AirFlixShimmer(Modifier.size(110.dp, 14.dp), radius = 5.dp)
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
internal fun AirFlixTheme(amoled: Boolean, useLinotee: Boolean = false, content: @Composable () -> Unit) {
    val family = if (useLinotee) Linotee else FontFamily.SansSerif
    fun type(size: Int, leading: Int, weight: FontWeight, tracking: Float = 0f) =
        TextStyle(fontFamily = family, fontSize = size.sp, lineHeight = leading.sp,
            letterSpacing = tracking.sp, fontWeight = weight)
    val typography = androidx.compose.runtime.remember(family) {
        Typography(
            displayLarge = type(52, 57, FontWeight.Bold, -1.5f),
            displayMedium = type(44, 49, FontWeight.Bold, -1.2f),
            displaySmall = type(36, 41, FontWeight.Bold, -.9f),
            headlineLarge = type(32, 38, FontWeight.Bold, -.8f),
            headlineMedium = type(28, 34, FontWeight.Bold, -.6f),
            headlineSmall = type(23, 29, FontWeight.SemiBold, -.4f),
            titleLarge = type(20, 26, FontWeight.SemiBold, -.3f),
            titleMedium = type(17, 23, FontWeight.SemiBold),
            titleSmall = type(14, 19, FontWeight.SemiBold),
            bodyLarge = type(16, 24, FontWeight.Normal),
            bodyMedium = type(15, 21, FontWeight.Normal),
            bodySmall = type(13, 18, FontWeight.Normal),
            labelLarge = type(14, 20, FontWeight.Medium),
            labelMedium = type(12, 16, FontWeight.Medium),
            labelSmall = type(11, 15, FontWeight.Medium),
        )
    }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Color.White,
            onPrimary = Color.Black,
            secondary = Color.White,
            onSecondary = Color.Black,
            primaryContainer = AirFlixSurface, onPrimaryContainer = Color.White,
            secondaryContainer = AirFlixSurface, onSecondaryContainer = Color.White,
            surfaceContainerLowest = AirFlixBlack, surfaceContainerLow = Color(0xff15161a),
            surfaceContainer = AirFlixSurface, surfaceContainerHigh = AirFlixRaised,
            surfaceContainerHighest = Color(0xff35363c), outline = Color(0xff767880),
            outlineVariant = Color(0xff414249), surfaceTint = Color.Transparent,
            inverseSurface = Color(0xffeeeef1), inverseOnSurface = AirFlixSurface,
            inversePrimary = Color.Black,
            background = if (amoled) AirFlixBlack else Color(0xFF0D0E10),
            surface = if (amoled) AirFlixBlack else Color(0xFF0D0E10),
            onSurface = Color.White,
            onBackground = Color.White,
            onSurfaceVariant = Color(0xFFB5B6BA),
            surfaceVariant = AirFlixSurface,
            error = Color(0xffdedede),
        ),
        shapes = androidx.compose.material3.Shapes(
            extraSmall = RoundedCornerShape(6.dp), small = AirFlixArtShape, medium = AirFlixCardShape,
            large = RoundedCornerShape(22.dp), extraLarge = RoundedCornerShape(28.dp),
        ),
        typography = typography,
        content = {
            CompositionLocalProvider(androidx.compose.foundation.LocalOverscrollConfiguration provides null, LocalTextStyle provides typography.bodyMedium, content = content)
        },
    )
}

@Composable
internal fun AirFlixIcon(
    name: String,
    modifier: Modifier = Modifier,
    size: Dp = 25.dp,
    color: Color = Color.White,
) {
    Canvas(modifier.size(size)) {
        val unit = this.size.minDimension / 24f
        scale(unit, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            val stroke = Stroke(width = 2f, cap = StrokeCap.Round)
            fun line(x1: Float, y1: Float, x2: Float, y2: Float) = drawLine(
                color,
                androidx.compose.ui.geometry.Offset(x1, y1),
                androidx.compose.ui.geometry.Offset(x2, y2),
                stroke.width,
                cap = StrokeCap.Round,
            )
            when (name) {
                "menu" -> {
                    line(3f, 6f, 21f, 6f)
                    line(3f, 12f, 21f, 12f)
                    line(3f, 18f, 21f, 18f)
                }
                "search" -> {
                    drawCircle(color, 7.5f, androidx.compose.ui.geometry.Offset(10f, 10f), style = stroke)
                    line(15.5f, 15.5f, 21f, 21f)
                }
                "tv" -> {
                    drawRoundRect(color, androidx.compose.ui.geometry.Offset(2f, 4f), androidx.compose.ui.geometry.Size(20f, 15f), androidx.compose.ui.geometry.CornerRadius(2f), style = stroke)
                    line(8f, 21f, 16f, 21f)
                    line(12f, 19f, 12f, 21f)
                    line(9f, 2f, 12f, 5f)
                    line(15f, 2f, 12f, 5f)
                }
                "home" -> {
                    val roof = Path().apply { moveTo(2f, 11f); lineTo(12f, 3f); lineTo(22f, 11f) }
                    drawPath(roof, color, style = stroke)
                    val body = Path().apply {
                        moveTo(5f, 10f); lineTo(5f, 21f); lineTo(10f, 21f); lineTo(10f, 14f)
                        lineTo(14f, 14f); lineTo(14f, 21f); lineTo(19f, 21f); lineTo(19f, 10f)
                    }
                    drawPath(body, color, style = stroke)
                }
                "bookmark" -> {
                    val path = Path().apply {
                        moveTo(6f, 3f); lineTo(18f, 3f); lineTo(18f, 22f); lineTo(12f, 17f)
                        lineTo(6f, 22f); close()
                    }
                    drawPath(path, color, style = stroke)
                }
                "settings" -> {
                    drawCircle(color, 6f, androidx.compose.ui.geometry.Offset(12f, 12f), style = stroke)
                    drawCircle(color, 2f, androidx.compose.ui.geometry.Offset(12f, 12f))
                    for (angle in 0..7) {
                        val radians = Math.PI * angle / 4.0
                        val inner = 8.2f
                        val outer = 10.5f
                        line(
                            12f + kotlin.math.cos(radians).toFloat() * inner,
                            12f + kotlin.math.sin(radians).toFloat() * inner,
                            12f + kotlin.math.cos(radians).toFloat() * outer,
                            12f + kotlin.math.sin(radians).toFloat() * outer,
                        )
                    }
                }
                "download" -> {
                    line(12f, 3f, 12f, 15f)
                    line(7f, 10f, 12f, 15f)
                    line(17f, 10f, 12f, 15f)
                    line(4f, 19f, 20f, 19f)
                    line(4f, 19f, 4f, 21f)
                    line(20f, 19f, 20f, 21f)
                }
                "back" -> {
                    line(19f, 12f, 5f, 12f)
                    line(5f, 12f, 12f, 5f)
                    line(5f, 12f, 12f, 19f)
                }
                "close" -> {
                    line(5f, 5f, 19f, 19f)
                    line(19f, 5f, 5f, 19f)
                }
                "check" -> {
                    val check = Path().apply {
                        moveTo(4.5f, 12f)
                        lineTo(9.5f, 17f)
                        lineTo(19.5f, 7f)
                    }
                    drawPath(check, color, style = stroke)
                }
                "person" -> {
                    drawCircle(color, 4f, androidx.compose.ui.geometry.Offset(12f, 8f), style = stroke)
                    val body = Path().apply {
                        moveTo(5f, 20f)
                        cubicTo(5f, 15.5f, 8.5f, 14f, 12f, 14f)
                        cubicTo(15.5f, 14f, 19f, 15.5f, 19f, 20f)
                    }
                    drawPath(body, color, style = stroke)
                }
                "play" -> {
                    val triangle = Path().apply { moveTo(7f, 4f); lineTo(20f, 12f); lineTo(7f, 20f); close() }
                    drawPath(triangle, color)
                }
                "pause" -> {
                    drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(6f, 4f), size = androidx.compose.ui.geometry.Size(4f, 16f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f))
                    drawRoundRect(color, topLeft = androidx.compose.ui.geometry.Offset(14f, 4f), size = androidx.compose.ui.geometry.Size(4f, 16f), cornerRadius = androidx.compose.ui.geometry.CornerRadius(1f))
                }
                "more" -> for (y in listOf(5f, 12f, 19f)) drawCircle(color, 1.5f, androidx.compose.ui.geometry.Offset(12f, y))
                "star" -> {
                    val star = Path().apply {
                        moveTo(12f, 2.5f)
                        lineTo(14.8f, 8.8f)
                        lineTo(21.5f, 9.5f)
                        lineTo(16.5f, 14.1f)
                        lineTo(17.9f, 20.8f)
                        lineTo(12f, 17.3f)
                        lineTo(6.1f, 20.8f)
                        lineTo(7.5f, 14.1f)
                        lineTo(2.5f, 9.5f)
                        lineTo(9.2f, 8.8f)
                        close()
                    }
                    drawPath(star, color)
                }
                "clock" -> {
                    drawCircle(color, 9f, androidx.compose.ui.geometry.Offset(12f, 12f), style = stroke)
                    line(12f, 12f, 12f, 7f)
                    line(12f, 12f, 16f, 12f)
                }
                "calendar" -> {
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(3f, 5f),
                        size = androidx.compose.ui.geometry.Size(18f, 16f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f),
                        style = stroke,
                    )
                    line(3f, 10f, 21f, 10f)
                    line(7f, 2.5f, 7f, 6.5f)
                    line(17f, 2.5f, 17f, 6.5f)
                }
                "globe" -> {
                    drawCircle(color, 9f, androidx.compose.ui.geometry.Offset(12f, 12f), style = stroke)
                    drawOval(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(7.5f, 3f),
                        size = androidx.compose.ui.geometry.Size(9f, 18f),
                        style = stroke,
                    )
                    line(3f, 12f, 21f, 12f)
                }
                "badge" -> {
                    val shield = Path().apply {
                        moveTo(12f, 3f)
                        lineTo(20f, 6f)
                        lineTo(20f, 13f)
                        cubicTo(20f, 18f, 16f, 21f, 12f, 22f)
                        cubicTo(8f, 21f, 4f, 18f, 4f, 13f)
                        lineTo(4f, 6f)
                        close()
                    }
                    drawPath(shield, color, style = stroke)
                }
                "tomato" -> {
                    drawCircle(color, 7.5f, androidx.compose.ui.geometry.Offset(12f, 13f))
                    val crown = Path().apply {
                        moveTo(12f, 4f); lineTo(12f, 8f)
                        moveTo(9f, 6f); lineTo(12f, 8f); lineTo(15f, 6f)
                    }
                    drawPath(crown, color, style = stroke)
                }
                "chevron_left" -> {
                    val chevron = Path().apply {
                        moveTo(15f, 5.5f)
                        lineTo(8.5f, 12f)
                        lineTo(15f, 18.5f)
                    }
                    drawPath(chevron, color, style = stroke)
                }
                "lock" -> {
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(5f, 10.5f),
                        size = androidx.compose.ui.geometry.Size(14f, 10.5f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f),
                        style = stroke,
                    )
                    val shackle = Path().apply {
                        moveTo(8f, 10.5f)
                        lineTo(8f, 7.5f)
                        cubicTo(8f, 4.2f, 16f, 4.2f, 16f, 7.5f)
                        lineTo(16f, 10.5f)
                    }
                    drawPath(shackle, color, style = stroke)
                }
                "unlock" -> {
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(5f, 10.5f),
                        size = androidx.compose.ui.geometry.Size(14f, 10.5f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f),
                        style = stroke,
                    )
                    val shackle = Path().apply {
                        moveTo(8f, 10.5f)
                        lineTo(8f, 7.2f)
                        cubicTo(8f, 3.8f, 15.5f, 3.8f, 16f, 7.2f)
                    }
                    drawPath(shackle, color, style = stroke)
                }
                "cast" -> {
                    val frame = Path().apply {
                        moveTo(2f, 9f)
                        lineTo(2f, 5.5f)
                        cubicTo(2f, 4.4f, 2.9f, 3.5f, 4f, 3.5f)
                        lineTo(20f, 3.5f)
                        cubicTo(21.1f, 3.5f, 22f, 4.4f, 22f, 5.5f)
                        lineTo(22f, 18.5f)
                        cubicTo(22f, 19.6f, 21.1f, 20.5f, 20f, 20.5f)
                        lineTo(13.5f, 20.5f)
                    }
                    drawPath(frame, color, style = stroke)
                    drawCircle(color, 1.4f, androidx.compose.ui.geometry.Offset(3.2f, 19.3f))
                    drawArc(
                        color,
                        startAngle = -90f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(-3.5f, 14.5f),
                        size = androidx.compose.ui.geometry.Size(11f, 11f),
                        style = stroke,
                    )
                    drawArc(
                        color,
                        startAngle = -90f,
                        sweepAngle = 90f,
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(-7.5f, 10.5f),
                        size = androidx.compose.ui.geometry.Size(19f, 19f),
                        style = stroke,
                    )
                }
                "speed" -> {
                    drawArc(
                        color,
                        startAngle = 145f,
                        sweepAngle = 250f,
                        useCenter = false,
                        topLeft = androidx.compose.ui.geometry.Offset(3f, 3.5f),
                        size = androidx.compose.ui.geometry.Size(18f, 18f),
                        style = stroke,
                    )
                    drawCircle(color, 1.8f, androidx.compose.ui.geometry.Offset(12f, 13.5f))
                    line(12f, 13.5f, 16.5f, 8.5f)
                }
                "resize_cover" -> {
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(2.5f, 5f),
                        size = androidx.compose.ui.geometry.Size(19f, 14f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.5f),
                        style = stroke,
                    )
                    val innerStroke = Stroke(width = 1.6f, cap = StrokeCap.Round)
                    val tl = Path().apply { moveTo(6f, 10.5f); lineTo(6f, 8f); lineTo(9f, 8f) }
                    val br = Path().apply { moveTo(18f, 13.5f); lineTo(18f, 16f); lineTo(15f, 16f) }
                    drawPath(tl, color, style = innerStroke)
                    drawPath(br, color, style = innerStroke)
                }
                "captions_card" -> {
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(2.5f, 4.5f),
                        size = androidx.compose.ui.geometry.Size(19f, 15f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.8f),
                        style = stroke,
                    )
                    line(6.5f, 11.5f, 8.5f, 11.5f)
                    line(11.5f, 11.5f, 17.5f, 11.5f)
                    line(6.5f, 15.2f, 12.5f, 15.2f)
                    line(15.5f, 15.2f, 17.5f, 15.2f)
                }
                "hd_badge" -> {
                    val thin = Stroke(width = 1.7f, cap = StrokeCap.Round)
                    drawRoundRect(
                        color,
                        topLeft = androidx.compose.ui.geometry.Offset(2f, 4.8f),
                        size = androidx.compose.ui.geometry.Size(20f, 14.4f),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.8f),
                        style = thin,
                    )
                    drawLine(color, androidx.compose.ui.geometry.Offset(6.2f, 8.8f), androidx.compose.ui.geometry.Offset(6.2f, 15.2f), 1.7f, StrokeCap.Round)
                    drawLine(color, androidx.compose.ui.geometry.Offset(10.2f, 8.8f), androidx.compose.ui.geometry.Offset(10.2f, 15.2f), 1.7f, StrokeCap.Round)
                    drawLine(color, androidx.compose.ui.geometry.Offset(6.2f, 12f), androidx.compose.ui.geometry.Offset(10.2f, 12f), 1.7f, StrokeCap.Round)
                    val d = Path().apply {
                        moveTo(13.2f, 8.8f)
                        lineTo(13.2f, 15.2f)
                        lineTo(15.2f, 15.2f)
                        cubicTo(18.2f, 15.2f, 18.2f, 8.8f, 15.2f, 8.8f)
                        close()
                    }
                    drawPath(d, color, style = thin)
                }
                else -> drawCircle(color, 8f, androidx.compose.ui.geometry.Offset(12f, 12f), style = stroke)
            }
        }
    }
}
