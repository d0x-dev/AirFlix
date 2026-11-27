package dev.airflix.nativeapp.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

internal enum class WatchDrag { Video, Title, ExitPortrait }

@Stable
internal class WatchMotion(private val scope: CoroutineScope) {
    // -1 is portrait fullscreen, 0 is the watch page and 1 is the floating tile.
    var position by mutableFloatStateOf(0f)
        private set
    var settled by mutableIntStateOf(0)
        private set
    private var animation: Job? = null

    fun drag(value: Float) {
        animation?.cancel()
        position = value.coerceIn(-1f, 1f)
    }

    fun settle(destination: Int, velocity: Float = 0f) {
        animation?.cancel()
        settled = destination
        animation = scope.launch {
            animate(
                initialValue = position,
                targetValue = destination.toFloat(),
                initialVelocity = velocity,
                animationSpec = spring(dampingRatio = 0.82f, stiffness = 380f),
            ) { value, _ ->
                position = value.coerceIn(-1f, 1f)
            }
        }
    }
}

// This receiver stays at window size while the video and title underneath the finger move.
@Composable
internal fun Modifier.followWatchDrag(
    motion: WatchMotion,
    hit: (Offset) -> WatchDrag?,
    travel: (WatchDrag) -> Float,
    landscape: () -> Unit,
): Modifier {
    val hitNow by rememberUpdatedState(hit)
    val travelNow by rememberUpdatedState(travel)
    val landscapeNow by rememberUpdatedState(landscape)
    return pointerInput(motion) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            val kind = hitNow(down.position) ?: return@awaitEachGesture
            val range = travelNow(kind).coerceAtLeast(1f)
            val start = motion.position
            var captured = false
            var dy = 0f
            val velocity = VelocityTracker()
            velocity.addPosition(down.uptimeMillis, down.position)
            try {
                while (true) {
                    val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                    val change = event.changes.firstOrNull { it.id == down.id } ?: break
                    if (event.changes.count { it.pressed } > 1) break
                    dy = change.position.y - down.position.y
                    velocity.addPosition(change.uptimeMillis, change.position)

                    if (!change.pressed) {
                        if (captured) {
                            val vy = velocity.calculateVelocity().y
                            when (kind) {
                                WatchDrag.Video -> {
                                    val target = if (vy > 400f || motion.position > 0.18f || dy > 50.dp.toPx()) 1 else 0
                                    motion.settle(target, vy / range)
                                    if (dy < -60.dp.toPx() && start == 0f) landscapeNow()
                                }
                                WatchDrag.Title -> {
                                    val target = if (abs(vy) > 350f || motion.position < -0.15f || abs(dy) > 40.dp.toPx()) -1 else 0
                                    motion.settle(target, vy / range)
                                }
                                WatchDrag.ExitPortrait -> {
                                    val target = if (vy > 350f || motion.position > -0.85f || dy > 40.dp.toPx()) 0 else -1
                                    motion.settle(target, vy / range)
                                }
                            }
                            captured = false
                        }
                        break
                    }

                    if (!captured) {
                        val dx = abs(change.position.x - down.position.x)
                        if (dx > viewConfiguration.touchSlop && dx > abs(dy)) break
                        if (abs(dy) <= viewConfiguration.touchSlop) continue

                        when (kind) {
                            WatchDrag.Video -> {
                                if (dy > 0 || dy < -viewConfiguration.touchSlop) {
                                    captured = true
                                    change.consume()
                                }
                            }
                            WatchDrag.Title -> {
                                // Swiping DOWN (or UP) from title enters portrait fullscreen
                                if (abs(dy) > viewConfiguration.touchSlop) {
                                    captured = true
                                    change.consume()
                                }
                            }
                            WatchDrag.ExitPortrait -> {
                                // Dragging DOWN exits portrait fullscreen
                                if (dy > viewConfiguration.touchSlop) {
                                    captured = true
                                    change.consume()
                                }
                            }
                        }
                    }

                    if (captured) {
                        change.consume()
                        val currentFraction = when (kind) {
                            WatchDrag.Video -> (start + dy / range).coerceIn(0f, 1f)
                            WatchDrag.Title -> (start - abs(dy) / range).coerceIn(-1f, 0f)
                            WatchDrag.ExitPortrait -> (start + dy / range).coerceIn(-1f, 0f)
                        }
                        motion.drag(currentFraction)
                    }
                }
            } finally {
                if (captured) {
                    val vy = velocity.calculateVelocity().y
                    when (kind) {
                        WatchDrag.Video -> {
                            val target = if (vy > 400f || motion.position > 0.18f) 1 else 0
                            motion.settle(target, vy / range)
                        }
                        WatchDrag.Title -> {
                            val target = if (abs(vy) > 350f || motion.position < -0.15f) -1 else 0
                            motion.settle(target, vy / range)
                        }
                        WatchDrag.ExitPortrait -> {
                            val target = if (vy > 350f || motion.position > -0.85f) 0 else -1
                            motion.settle(target, vy / range)
                        }
                    }
                }
            }
        }
    }
}
