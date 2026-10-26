package dev.airflix.nativeapp.ui.screens

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.airflix.nativeapp.R

private val pressEasing = CubicBezierEasing(.23f, 1f, .32f, 1f)

@Composable
internal fun Modifier.pressFeedback(source: MutableInteractionSource): Modifier {
    val down by source.collectIsPressedAsState()
    val scale = animateFloatAsState(if (down) .97f else 1f,
        animationSpec = tween(if (down) 100 else 150, easing = pressEasing), label = "Press")
    return graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

internal fun Modifier.pressAction(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    pressFeedback(source).clickable(interactionSource = source, indication = ripple(),
        enabled = enabled, role = Role.Button, onClick = onClick)
}

@Composable
internal fun AirAction(@DrawableRes icon: Int, label: String, onClick: () -> Unit,
    modifier: Modifier = Modifier, selected: Boolean = false, enabled: Boolean = true, overlay: Boolean = false) {
    val source = remember { MutableInteractionSource() }
    IconButton(onClick, modifier.size(48.dp), enabled = enabled, interactionSource = source) {
        Box(Modifier.pressFeedback(source).size(38.dp).clip(CircleShape)
            .background(when { selected -> Color.White; overlay -> Color.Black.copy(.68f); else -> AirFlixSurface })
            .border(1.dp, AirFlixEdge, CircleShape), contentAlignment = Alignment.Center) {
            Icon(painterResource(icon), label, Modifier.size(19.dp),
                tint = if (selected) Color.Black else Color.White.copy(if (enabled) 1f else .36f))
        }
    }
}

@Composable
internal fun PageHeader(title: String, back: (() -> Unit)? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(start = if (back == null) 20.dp else 10.dp, end = 14.dp, top = 8.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (back != null) AirAction(R.drawable.provider_back, "Back", back)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
            color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis)
        action?.invoke()
    }
}

@Composable
internal fun LibraryEmptyState(
    @DrawableRes icon: Int,
    title: String,
    hint: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(56.dp).background(AirFlixSurface, AirFlixCardShape)
                .border(1.dp, AirFlixEdge, AirFlixCardShape), contentAlignment = Alignment.Center) {
                Icon(painterResource(icon), null, Modifier.size(24.dp), tint = AirFlixMuted)
            }
            Text(title, Modifier.padding(top = 16.dp), style = MaterialTheme.typography.titleMedium,
                textAlign = TextAlign.Center)
            Text(hint, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center, color = AirFlixMuted)
            if (action != null) {
                Spacer(Modifier.height(14.dp))
                action()
            }
        }
    }
}
