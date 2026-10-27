package dev.airflix.nativeapp.ui.screens

import android.graphics.Bitmap
import android.graphics.RuntimeShader
import android.graphics.drawable.BitmapDrawable
import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.sqrt

internal data class SynopsisPalette(val wash: Color, val accent: Color, val topShade: Float)

@Composable
internal fun rememberSynopsisPalette(artwork: String, background: Color): SynopsisPalette {
    val context = LocalContext.current
    val fallback = remember(background) { SynopsisPalette(background, Color.White, .26f) }
    val sampled by produceState(fallback, artwork, background) {
        value = fallback
        if (artwork.isBlank()) return@produceState
        val request = ImageRequest.Builder(context).data(artwork).size(96).allowHardware(false).build()
        val result = context.imageLoader.execute(request) as? SuccessResult ?: return@produceState
        val bitmap = (result.drawable as? BitmapDrawable)?.bitmap ?: return@produceState
        value = withContext(Dispatchers.Default) { synopsisColors(bitmap) }
    }
    val wash by animateColorAsState(sampled.wash, tween(260), label = "Synopsis background")
    val accent by animateColorAsState(sampled.accent, tween(260), label = "Synopsis accent")
    return SynopsisPalette(wash, accent, sampled.topShade)
}

private fun synopsisColors(bitmap: Bitmap): SynopsisPalette {
    val width = bitmap.width
    val height = bitmap.height
    val pixels = IntArray(width * height)
    bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
    val hsl = FloatArray(3)
    var red = 0f
    var green = 0f
    var blue = 0f
    var bottomCount = 0
    var topLight = 0f
    var topCount = 0
    val buckets = HashMap<Int, Int>()
    for (index in pixels.indices) {
        val pixel = pixels[index]
        if (android.graphics.Color.alpha(pixel) < 128) continue
        val y = index / width
        val color = Color(pixel)
        if (y >= height * .82f) {
            red += color.red
            green += color.green
            blue += color.blue
            bottomCount++
        }
        if (y < height * .12f) {
            topLight += color.luminance()
            topCount++
        }
        // Quantize nearby colors so a single saturated pixel cannot pick the button tint.
        val swatch = pixel and 0x00F0F0F0
        buckets[swatch] = (buckets[swatch] ?: 0) + 1
    }
    val bandSize = bottomCount.coerceAtLeast(1)
    val edge = Color(red / bandSize, green / bandSize, blue / bandSize)
    androidx.core.graphics.ColorUtils.colorToHSL(edge.toArgb(), hsl)
    val wash = Color.hsl(hsl[0], hsl[1].coerceAtMost(.58f), hsl[2].coerceIn(.14f, .24f))
    val key = buckets.maxByOrNull { (swatch, count) ->
        androidx.core.graphics.ColorUtils.colorToHSL(swatch or 0xFF000000.toInt(), hsl)
        val luminanceWeight = 1f - kotlin.math.abs(hsl[2] - .54f)
        hsl[1] * sqrt(count.toFloat()) * luminanceWeight
    }?.key
    val accent = if (key == null) {
        Color.White
    } else {
        androidx.core.graphics.ColorUtils.colorToHSL(key or 0xFF000000.toInt(), hsl)
        if (hsl[1] < .17f) Color.White else Color.hsl(hsl[0], hsl[1].coerceAtLeast(.55f), hsl[2].coerceIn(.62f, .78f))
    }
    val shade = .16f + .49f * (topLight / topCount.coerceAtLeast(1))
    return SynopsisPalette(wash, accent, shade.coerceIn(.16f, .65f))
}

@Composable
internal fun SynopsisGlassSurface(
    backdrop: GraphicsLayer?,
    origin: Offset,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val tint = if (backdrop == null) Color(0xBA18181B) else Color(0x66121212)
    Box(
        modifier.clip(CircleShape).border(
            .5.dp,
            Brush.linearGradient(listOf(Color.White.copy(.35f), Color.White.copy(.07f), Color.White.copy(.24f))),
            CircleShape,
        ),
        contentAlignment = Alignment.Center,
    ) {
        if (backdrop != null) BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = true)
        Box(
            Modifier.matchParentSize().background(tint).background(
                Brush.verticalGradient(listOf(Color.White.copy(.12f), Color.Transparent, Color.Black.copy(.12f))),
            ),
        )
        content()
    }
}

@Composable
internal fun SynopsisTopFade(
    backdrop: GraphicsLayer?,
    origin: Offset,
    wash: Color,
    modifier: Modifier,
) {
    Box(
        modifier.graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
            val fade = Brush.verticalGradient(0f to Color.Black, .74f to Color.Black, 1f to Color.Transparent)
            onDrawWithContent {
                drawContent()
                drawRect(fade, blendMode = BlendMode.DstIn)
            }
        },
    ) {
        if (backdrop != null) BackdropSample(backdrop, origin, Modifier.matchParentSize(), lens = false)
        Box(Modifier.matchParentSize().background(wash.copy(alpha = if (backdrop == null) .96f else .82f)))
    }
}

@Composable
internal fun BackdropSample(layer: GraphicsLayer, origin: Offset, modifier: Modifier, lens: Boolean = true) {
    var position by remember { mutableStateOf(Offset.Zero) }
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    val density = LocalDensity.current.density
    val effect = remember(bounds, density, lens) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) null else {
            val radius = (if (lens) 8f else 24f) * density
            val blur = android.graphics.RenderEffect.createBlurEffect(radius, radius, android.graphics.Shader.TileMode.CLAMP)
            if (lens && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && bounds.width > 0 && bounds.height > 0) {
                val shader = RuntimeShader(synopsisLensShader)
                shader.setFloatUniform("extent", bounds.width.toFloat(), bounds.height.toFloat())
                shader.setFloatUniform("strength", 3f * density)
                val refract = android.graphics.RenderEffect.createRuntimeShaderEffect(shader, "content")
                android.graphics.RenderEffect.createChainEffect(refract, blur).asComposeRenderEffect()
            } else blur.asComposeRenderEffect()
        }
    }
    Canvas(
        modifier.onGloballyPositioned { position = it.positionInRoot() }
            .onSizeChanged { bounds = it }
            .graphicsLayer { renderEffect = effect },
    ) {
        val offset = position - origin
        translate(-offset.x, -offset.y) { drawLayer(layer) }
    }
}

// The capsule's rounded edges bend the underlying image while its center stays aligned.
private const val synopsisLensShader = """
    uniform shader content;
    uniform float2 extent;
    uniform float strength;

    half4 main(float2 p) {
        float r = min(extent.x, extent.y) * 0.5;
        float2 centered = p - extent * 0.5;
        float halfStraight = max(0.0, extent.x * 0.5 - r);
        float nearest = clamp(centered.x, -halfStraight, halfStraight);
        float2 radial = float2(centered.x - nearest, centered.y);
        float distance = length(radial);
        float rim = smoothstep(r * 0.52, r, distance);
        float2 shift = radial / max(distance, 0.01) * strength * rim * rim;
        float2 lo = float2(0.0);
        float2 hi = extent - float2(1.0);
        half4 mid = content.eval(clamp(p - shift, lo, hi));
        half4 red = content.eval(clamp(p - shift * 1.2, lo, hi));
        half4 blue = content.eval(clamp(p - shift * 0.8, lo, hi));
        return half4(red.r, mid.g, blue.b, mid.a);
    }
"""
