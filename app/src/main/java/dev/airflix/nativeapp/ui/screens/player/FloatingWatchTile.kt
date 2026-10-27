package dev.airflix.nativeapp.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.*
import androidx.media3.common.Player
import dev.airflix.nativeapp.R
import kotlin.math.roundToInt

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun BoxWithConstraintsScope.floatingWatchTile(
    mini: Boolean, transition: Float, portrait: Float, tucked: Int, tuck: (Int) -> Unit,
): Modifier {
    val density = LocalDensity.current
    val tile = minOf(184.dp, maxWidth - 32.dp)
    val height = tile * 9f / 16f
    val top = WindowInsets.statusBarsIgnoringVisibility.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 68.dp
    val right = with(density) { (maxWidth - tile - 16.dp).toPx() }
    val floor = with(density) { (maxHeight - height - bottom).coerceAtLeast(top).toPx() }
    val ceiling = with(density) { top.toPx() }
    val width = with(density) { tile.toPx() }
    val screen = constraints.maxWidth.toFloat()
    val tab = with(density) { 32.dp.toPx() }
    var x by remember(right) { mutableFloatStateOf(right) }
    var y by remember(floor) { mutableFloatStateOf(floor) }
    val shownX = when (tucked) { -1 -> 0f; 1 -> screen - tab; else -> x }
    val targetWidth = if (tucked == 0) tile else 32.dp
    val targetHeight = if (tucked == 0) height else 52.dp
    val expandedHeight = maxHeight
    return Modifier.absoluteOffset {
            IntOffset((shownX * transition).roundToInt(), (y * transition).roundToInt())
        }
        .size(androidx.compose.ui.unit.lerp(maxWidth, targetWidth, transition),
            androidx.compose.ui.unit.lerp(expandedHeight, targetHeight, transition))
        .pointerInput(right, floor, mini, tucked) {
            if (!mini || tucked != 0) return@pointerInput
            detectDragGestures(
                onDragEnd = {
                    val edge = when {
                        x < tab -> -1
                        x + width > screen - tab -> 1
                        else -> 0
                    }
                    x = x.coerceIn(0f, screen - width)
                    tuck(edge)
                },
                onDragCancel = { x = x.coerceIn(0f, screen - width) },
            ) { change, delta ->
                change.consume()
                x = (x + delta.x).coerceIn(tab - width, screen - tab)
                y = (y + delta.y).coerceIn(ceiling, floor)
            }
        }
}

@Composable
internal fun MiniWatchControls(
    player: Player?, playing: Boolean, time: Long, length: Long, expand: () -> Unit, close: () -> Unit,
) {
    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(.16f), Color.Transparent, Color.Black.copy(.44f))))
        .clickable(onClickLabel = "Expand player", onClick = expand)) {
        Box(Modifier.align(Alignment.TopStart).padding(4.dp)) {
            WatchIcon(if (playing) R.drawable.flow_pause else R.drawable.flow_play,
                if (playing) "Pause" else "Play", 36, enabled = player != null) {
                player?.let { if (it.playWhenReady) it.pause() else it.play() }
            }
        }
        Box(Modifier.align(Alignment.TopEnd).padding(4.dp)) {
            WatchIcon(R.drawable.provider_close, "Close player", 36, click = close)
        }
        Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 5.dp), horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            ToolPill("−10", "Back 10 seconds") { if (player?.isCurrentMediaItemSeekable == true) player.seekTo((player.currentPosition - 10000).coerceAtLeast(0)) }
            ToolPill("+10", "Forward 10 seconds") { if (player?.isCurrentMediaItemSeekable == true) player.seekTo((player.currentPosition + 10000).coerceAtMost(length.takeIf { it > 0 } ?: Long.MAX_VALUE)) }
        }
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(2.dp).background(Color.White.copy(.36f))) {
            if (length > 0) Spacer(Modifier.fillMaxHeight().fillMaxWidth((time.toFloat() / length).coerceIn(0f, 1f)).background(Color.White))
        }
    }
}
