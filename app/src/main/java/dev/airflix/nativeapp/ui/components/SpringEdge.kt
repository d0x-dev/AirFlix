package dev.airflix.nativeapp.ui.screens

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.*
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.abs

@Composable
internal fun Modifier.springEdge(horizontal: Boolean = false): Modifier {
    val scope = rememberCoroutineScope()
    val limit = with(LocalDensity.current) { 112.dp.toPx() }
    var offset by remember { mutableFloatStateOf(0f) }
    val connection = remember(horizontal, limit) {
        object : NestedScrollConnection {
            var recovery: Job? = null
            fun component(value: Offset) = if (horizontal) value.x else value.y
            fun vector(value: Float) = if (horizontal) Offset(value, 0f) else Offset(0f, value)
            fun release(velocity: Float) {
                if (offset == 0f || recovery?.isActive == true) return
                recovery = scope.launch {
                    animate(offset, 0f, velocity.coerceIn(-350f, 350f),
                        spring(dampingRatio = .58f, stiffness = 85f)) { value, _ -> offset = value }
                }
            }
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val delta = component(available)
                if (source != NestedScrollSource.UserInput || delta == 0f) return Offset.Zero
                recovery?.cancel()
                if (delta * offset >= 0f) return Offset.Zero
                val used = delta.coerceIn(-abs(offset), abs(offset))
                offset += used
                return vector(used)
            }
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                val delta = component(available)
                if (source != NestedScrollSource.UserInput || delta == 0f) return Offset.Zero
                offset = (offset + delta * .55f / (1f + abs(offset) / limit)).coerceIn(-limit, limit)
                return vector(delta)
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (offset == 0f) return Velocity.Zero
                val speed = if (horizontal) available.x else available.y
                release(speed * .12f)
                return if (horizontal) Velocity(speed, 0f) else Velocity(0f, speed)
            }
            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                val speed = if (horizontal) available.x else available.y
                if (offset == 0f) offset = (speed * .035f).coerceIn(-limit / 3, limit / 3)
                release(speed * .1f)
                return Velocity.Zero
            }
        }
    }
    return clipToBounds().nestedScroll(connection).graphicsLayer {
        if (horizontal) translationX = offset else translationY = offset
    }
}
