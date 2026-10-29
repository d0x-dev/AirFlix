package dev.airflix.nativeapp.ui.screens

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathOperation
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin

internal data class WelcomeAmbientFrame(
    val baseColor: Color,
    val centerWash: Color,
    val topRightGlow: Color,
    val bottomLeftGlow: Color,
    val bottomRightGlow: Color,
    val lightFactor: Float,
)

/**
 * Curated dark -> light -> dark keyframe cycle from iTune's ambient splash/welcome system.
 */
internal val WelcomeAmbientKeyframes = listOf(
    WelcomeAmbientFrame(
        baseColor = Color(0xFF0A031D),
        centerWash = Color(0xFF280659),
        topRightGlow = Color(0xFFFF0080),
        bottomLeftGlow = Color(0xFFFF8800),
        bottomRightGlow = Color(0xFF130533),
        lightFactor = 0.0f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFF030304),
        centerWash = Color(0xFF140204),
        topRightGlow = Color(0xFFDF0024),
        bottomLeftGlow = Color(0xFFCE001E),
        bottomRightGlow = Color(0xFF040406),
        lightFactor = 0.0f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFF020309),
        centerWash = Color(0xFF040B22),
        topRightGlow = Color(0xFF0047FF),
        bottomLeftGlow = Color(0xFF0043FF),
        bottomRightGlow = Color(0xFF02050E),
        lightFactor = 0.0f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFF63264D),
        centerWash = Color(0xFF532149),
        topRightGlow = Color(0xFFFF629C),
        bottomLeftGlow = Color(0xFFFFB26B),
        bottomRightGlow = Color(0xFF663D7F),
        lightFactor = 0.44f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFFFFFDFD),
        centerWash = Color(0xFFFFF6F9),
        topRightGlow = Color(0xFFFF9BBE),
        bottomLeftGlow = Color(0xFFFFDF9B),
        bottomRightGlow = Color(0xFFFFF2F7),
        lightFactor = 1.0f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFFFFFFFF),
        centerWash = Color(0xFFFDFBFF),
        topRightGlow = Color(0xFFFF96BE),
        bottomLeftGlow = Color(0xFFFFE3A2),
        bottomRightGlow = Color(0xFFD6C3FF),
        lightFactor = 1.0f,
    ),
    WelcomeAmbientFrame(
        baseColor = Color(0xFF281040),
        centerWash = Color(0xFF331350),
        topRightGlow = Color(0xFFFF3A88),
        bottomLeftGlow = Color(0xFFFF9A38),
        bottomRightGlow = Color(0xFF231144),
        lightFactor = 0.24f,
    ),
)

internal fun sampleWelcomeAmbientFrame(progress: Float): WelcomeAmbientFrame {
    val wrapped = ((progress % 1f) + 1f) % 1f
    val count = WelcomeAmbientKeyframes.size
    val scaled = wrapped * count
    val index = scaled.toInt().coerceIn(0, count - 1)
    val nextIndex = (index + 1) % count
    val rawT = scaled - index
    val smoothT = (0.5f - 0.5f * cos(rawT * PI.toFloat())).coerceIn(0f, 1f)

    val from = WelcomeAmbientKeyframes[index]
    val to = WelcomeAmbientKeyframes[nextIndex]
    return WelcomeAmbientFrame(
        baseColor = lerp(from.baseColor, to.baseColor, smoothT),
        centerWash = lerp(from.centerWash, to.centerWash, smoothT),
        topRightGlow = lerp(from.topRightGlow, to.topRightGlow, smoothT),
        bottomLeftGlow = lerp(from.bottomLeftGlow, to.bottomLeftGlow, smoothT),
        bottomRightGlow = lerp(from.bottomRightGlow, to.bottomRightGlow, smoothT),
        lightFactor = from.lightFactor + (to.lightFactor - from.lightFactor) * smoothT,
    )
}

@Composable
internal fun WelcomeMeshBackground(
    ambient: WelcomeAmbientFrame,
    orbitPhaseA: Float,
    orbitPhaseB: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val maxDim = max(w, h)

        drawRect(color = ambient.baseColor)

        val driftX = sin(orbitPhaseA) * (w * 0.055f)
        val driftY = cos(orbitPhaseB) * (h * 0.045f)
        val radiusScaleA = 1f + 0.07f * sin(orbitPhaseB)
        val radiusScaleB = 1f + 0.07f * cos(orbitPhaseA)

        drawRect(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to ambient.centerWash.copy(alpha = 0.58f),
                    0.55f to ambient.centerWash.copy(alpha = 0.22f),
                    1.0f to Color.Transparent,
                ),
                center = Offset(w * 0.50f + driftX * 0.6f, h * 0.48f - driftY * 0.6f),
                radius = maxDim * 0.85f,
            ),
        )

        val brCenter = Offset(w * 0.92f - driftX * 0.5f, h * 0.90f + driftY * 0.5f)
        val brRadius = w * 1.10f * radiusScaleB
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to ambient.bottomRightGlow.copy(alpha = 0.72f),
                    0.45f to ambient.bottomRightGlow.copy(alpha = 0.30f),
                    1.0f to Color.Transparent,
                ),
                center = brCenter,
                radius = brRadius,
            ),
            radius = brRadius,
            center = brCenter,
        )

        val trCenter = Offset(w * 0.94f + driftX, h * 0.04f + driftY)
        val trRadius = max(w * 1.18f, h * 0.52f) * radiusScaleA
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to ambient.topRightGlow.copy(alpha = 0.96f),
                    0.34f to ambient.topRightGlow.copy(alpha = 0.62f),
                    0.68f to ambient.topRightGlow.copy(alpha = 0.20f),
                    1.0f to Color.Transparent,
                ),
                center = trCenter,
                radius = trRadius,
            ),
            radius = trRadius,
            center = trCenter,
        )

        val blCenter = Offset(w * 0.04f - driftX, h * 0.96f - driftY)
        val blRadius = max(w * 1.12f, h * 0.50f) * radiusScaleB
        drawCircle(
            brush = Brush.radialGradient(
                colorStops = arrayOf(
                    0.0f to ambient.bottomLeftGlow.copy(alpha = 0.96f),
                    0.34f to ambient.bottomLeftGlow.copy(alpha = 0.60f),
                    0.68f to ambient.bottomLeftGlow.copy(alpha = 0.18f),
                    1.0f to Color.Transparent,
                ),
                center = blCenter,
                radius = blRadius,
            ),
            radius = blRadius,
            center = blCenter,
        )
    }
}

private val NetflixRibbonEase = CubicBezierEasing(0.22f, 1.0f, 0.36f, 1.0f)
private val NetflixTriangleEase = CubicBezierEasing(0.34f, 1.28f, 0.64f, 1.0f)
private val NetflixZoomEase = CubicBezierEasing(0.60f, 0.0f, 0.85f, 0.25f)

/**
 * AirFlix Netflix-inspired animated "A" Splash Screen with iTune's morphing ambient mesh background.
 *
 * Drawing sequence matching `airflix_icon.png`:
 * 1. Left sloped ribbon sweeps smoothly upward from bottom-left base to the flat top peak.
 * 2. Right sloped ribbon folds over the apex with a 3D origami crease shadow and sweeps downward to bottom-right.
 * 3. Inner rounded Play triangle emerges inside the arch in glowing crimson red.
 * 4. Diagonal crimson gloss sheen sweeps across the emblem, then zooms and dissolves cleanly into Home.
 */
@Composable
internal fun AirFlixSplashScreen(
    onRevealUnderlay: () -> Unit = {},
    onSplashFinished: () -> Unit = {},
    modifier: Modifier = Modifier,
) {
    val leg1Progress = remember { Animatable(0f) }
    val leg2Progress = remember { Animatable(0f) }
    val playProgress = remember { Animatable(0f) }
    val sheenProgress = remember { Animatable(-0.35f) }
    val emblemBreathScale = remember { Animatable(1f) }
    val exitZoomScale = remember { Animatable(1f) }
    val emblemAlpha = remember { Animatable(1f) }
    val backgroundAlpha = remember { Animatable(1f) }

    val infiniteTransition = rememberInfiniteTransition(label = "airflixSplashMeshLoop")
    val colorProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 12_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "splashAmbientCycle",
    )
    val orbitPhaseA by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 10_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "splashOrbitPhaseA",
    )
    val orbitPhaseB by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = (2f * PI).toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 14_000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart,
        ),
        label = "splashOrbitPhaseB",
    )

    val ambient = sampleWelcomeAmbientFrame(colorProgress)
    val contrastT = ((ambient.lightFactor - 0.50f) / 0.28f).coerceIn(0f, 1f)
    val inkFactor = contrastT * contrastT * (3f - 2f * contrastT)
    SplashSystemBarsSync(isLightBackground = inkFactor > 0.5f && backgroundAlpha.value > 0.45f)

    LaunchedEffect(Unit) {
        delay(120L)

        // Step 1: Left ribbon glides smoothly bottom-left -> top peak
        val leg1Job = launch {
            leg1Progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 680, easing = NetflixRibbonEase),
            )
        }

        // Overlap at ~70% of leg 1 for uninterrupted fluid momentum around the top fold
        delay(470L)
        val leg2Job = launch {
            leg2Progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 700, easing = NetflixRibbonEase),
            )
        }

        // Step 3: Inner rounded play triangle blooms into the arch as leg 2 settles
        delay(440L)
        val playJob = launch {
            playProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 480, easing = NetflixTriangleEase),
            )
        }

        // Subtle Netflix-style slow scale-up breath while emblem forms
        val breathJob = launch {
            emblemBreathScale.animateTo(
                targetValue = 1.06f,
                animationSpec = tween(durationMillis = 1250, easing = FastOutSlowInEasing),
            )
        }

        leg1Job.join()
        leg2Job.join()
        playJob.join()

        // Step 4: Crisp crimson sheen sweep across completed emblem
        sheenProgress.animateTo(
            targetValue = 1.4f,
            animationSpec = tween(durationMillis = 520, easing = FastOutSlowInEasing),
        )
        breathJob.join()

        delay(160L)

        // Step 5: Reveal underlay & silky Netflix cinema zoom-through dissolve
        onRevealUnderlay()
        val zoomJob = launch {
            exitZoomScale.animateTo(
                targetValue = 2.65f,
                animationSpec = tween(durationMillis = 560, easing = NetflixZoomEase),
            )
        }
        val logoFadeJob = launch {
            delay(80L)
            emblemAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 460, easing = FastOutSlowInEasing),
            )
        }
        val bgFadeJob = launch {
            backgroundAlpha.animateTo(
                targetValue = 0f,
                animationSpec = tween(durationMillis = 560, easing = FastOutSlowInEasing),
            )
        }

        zoomJob.join()
        logoFadeJob.join()
        bgFadeJob.join()
        onSplashFinished()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(Unit) {},
        contentAlignment = Alignment.Center,
    ) {
        WelcomeMeshBackground(
            ambient = ambient,
            orbitPhaseA = orbitPhaseA,
            orbitPhaseB = orbitPhaseB,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = backgroundAlpha.value },
        )

        val totalScale = emblemBreathScale.value * exitZoomScale.value
        Box(
            modifier = Modifier
                .size(width = 148.dp, height = 152.dp)
                .graphicsLayer {
                    scaleX = totalScale
                    scaleY = totalScale
                    alpha = emblemAlpha.value
                },
            contentAlignment = Alignment.Center,
        ) {
            NetflixStyleAirFlixEmblem(
                leg1 = leg1Progress.value,
                leg2 = leg2Progress.value,
                play = playProgress.value,
                sheen = sheenProgress.value,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

@Composable
private fun NetflixStyleAirFlixEmblem(
    leg1: Float,
    leg2: Float,
    play: Float,
    sheen: Float,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Subtle atmospheric crimson glow behind the "A"
        val glowAlpha = ((leg1 * 0.45f) + (leg2 * 0.35f) + (play * 0.20f)).coerceIn(0f, 1f)
        if (glowAlpha > 0.01f) {
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFE50914).copy(alpha = 0.24f * glowAlpha),
                        0.55f to Color(0xFF9B0007).copy(alpha = 0.08f * glowAlpha),
                        1.0f to Color.Transparent,
                    ),
                    center = Offset(w * 0.5f, h * 0.55f),
                    radius = max(w, h) * 0.85f,
                ),
                radius = max(w, h) * 0.85f,
                center = Offset(w * 0.5f, h * 0.55f),
            )
        }

        // 1. Left sloped ribbon path (bottom-left -> flat top peak)
        val t1 = leg1.coerceIn(0f, 1f)
        val leftLegPath = if (t1 > 0.002f) {
            val curTopY = h * (1f - t1)
            val curTopLeftX = 0.375f * w * t1
            val curTopRightX = (0.248f + (0.625f - 0.248f) * t1) * w
            Path().apply {
                moveTo(0f, h)
                lineTo(0.248f * w, h)
                lineTo(curTopRightX, curTopY)
                lineTo(curTopLeftX, curTopY)
                close()
            }
        } else null

        if (leftLegPath != null) {
            // Soft ambient drop shadow behind left leg
            drawShadowPath(leftLegPath, offset = Offset(0f, 3.dp.toPx()), alpha = 0.38f * t1)
            drawPath(
                path = leftLegPath,
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFEE0613),
                        0.52f to Color(0xFFC80108),
                        1.0f to Color(0xFF9E0106),
                    ),
                    start = Offset(0.50f * w, 0f),
                    end = Offset(0.12f * w, h),
                ),
            )
        }

        // 2. Right sloped ribbon path (flat top peak -> bottom-right foot, overlapping fold)
        val t2 = leg2.coerceIn(0f, 1f)
        val rightLegPath = if (t2 > 0.002f) {
            val curBotY = h * t2
            val curBotLeftX = (0.375f + (0.752f - 0.375f) * t2) * w
            val curBotRightX = (0.625f + (1.000f - 0.625f) * t2) * w
            Path().apply {
                moveTo(0.375f * w, 0f)
                lineTo(0.625f * w, 0f)
                lineTo(curBotRightX, curBotY)
                lineTo(curBotLeftX, curBotY)
                close()
            }
        } else null

        if (leftLegPath != null && t2 > 0.02f) {
            // 3D origami fold shadow cast onto the upper left leg underneath the unfolding right leg
            val shadowFade = ((t2 - 0.02f) / 0.25f).coerceIn(0f, 1f)
            val foldLimitPath = Path().apply {
                addRect(androidx.compose.ui.geometry.Rect(0f, 0f, w, h * t2.coerceAtLeast(0.05f)))
            }
            val shadowClip = Path().apply {
                op(leftLegPath, foldLimitPath, PathOperation.Intersect)
            }
            clipPath(shadowClip) {
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Black.copy(alpha = 0.72f * shadowFade),
                            0.45f to Color.Black.copy(alpha = 0.26f * shadowFade),
                            1.0f to Color.Transparent,
                        ),
                        start = Offset(0.455f * w, 0.165f * h),
                        end = Offset(0.310f * w, 0.225f * h),
                    ),
                )
            }
        }

        if (rightLegPath != null) {
            drawShadowPath(rightLegPath, offset = Offset(-1.5.dp.toPx(), 3.dp.toPx()), alpha = 0.44f * t2)
            drawPath(
                path = rightLegPath,
                brush = Brush.linearGradient(
                    colorStops = arrayOf(
                        0.0f to Color(0xFFF70B18),
                        0.45f to Color(0xFFDC030C),
                        1.0f to Color(0xFFAB0106),
                    ),
                    start = Offset(0.48f * w, 0f),
                    end = Offset(0.90f * w, h),
                ),
            )
            // Subtle crisp highlight along the upper fold crest
            val foldHighlightAlpha = (1f - (t2 * 0.25f)).coerceIn(0.25f, 0.55f)
            drawLine(
                color = Color(0xFFFF6B73).copy(alpha = foldHighlightAlpha * t2.coerceAtLeast(0.4f)),
                start = Offset(0.376f * w, 0.5.dp.toPx()),
                end = Offset(0.624f * w, 0.5.dp.toPx()),
                strokeWidth = 1.dp.toPx(),
            )
        }

        // 3. Inner rounded Play Triangle inside the "A" hollow
        val pPlay = play.coerceIn(0f, 1.15f)
        val playTrianglePath = if (pPlay > 0.01f) {
            buildRoundedTrianglePath(
                top = Offset(0.425f * w, 0.675f * h),
                right = Offset(0.625f * w, 0.790f * h),
                bottom = Offset(0.425f * w, 0.905f * h),
                cornerRadius = 0.024f * w,
            )
        } else null

        if (playTrianglePath != null) {
            val pivot = Offset(0.492f * w, 0.790f * h)
            val s = 0.30f + 0.70f * pPlay
            val a = (pPlay * 1.45f).coerceIn(0f, 1f)
            scale(scaleX = s, scaleY = s, pivot = pivot) {
                drawShadowPath(playTrianglePath, offset = Offset(0f, 2.dp.toPx()), alpha = 0.45f * a)
                drawPath(
                    path = playTrianglePath,
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color(0xFFF30A17).copy(alpha = a),
                            0.6f to Color(0xFFCA0107).copy(alpha = a),
                            1.0f to Color(0xFF9E0106).copy(alpha = a),
                        ),
                        start = Offset(0.425f * w, 0.675f * h),
                        end = Offset(0.625f * w, 0.905f * h),
                    ),
                )
            }
        }

        // 4. Diagonal Netflix gloss light sweep across the completed emblem
        if (sheen in -0.30f..1.35f) {
            val fullEmblem = Path().apply {
                leftLegPath?.let { op(this, it, PathOperation.Union) }
                rightLegPath?.let { op(this, it, PathOperation.Union) }
                playTrianglePath?.let { op(this, it, PathOperation.Union) }
            }
            val sweepX = sheen * w
            clipPath(fullEmblem) {
                drawRect(
                    brush = Brush.linearGradient(
                        colorStops = arrayOf(
                            0.0f to Color.Transparent,
                            0.42f to Color.White.copy(alpha = 0.10f),
                            0.50f to Color.White.copy(alpha = 0.28f),
                            0.58f to Color.White.copy(alpha = 0.10f),
                            1.0f to Color.Transparent,
                        ),
                        start = Offset(sweepX - 0.35f * w, 0f),
                        end = Offset(sweepX + 0.35f * w, h),
                    ),
                    blendMode = BlendMode.SrcOver,
                )
            }
        }
    }
}

private fun DrawScope.drawShadowPath(path: Path, offset: Offset, alpha: Float) {
    if (alpha <= 0.01f) return
    drawContext.canvas.save()
    drawContext.canvas.translate(offset.x, offset.y)
    drawPath(path = path, color = Color.Black.copy(alpha = alpha))
    drawContext.canvas.restore()
}

private fun buildRoundedTrianglePath(
    top: Offset,
    right: Offset,
    bottom: Offset,
    cornerRadius: Float,
): Path {
    val pts = listOf(top, right, bottom)
    return Path().apply {
        for (i in pts.indices) {
            val prev = pts[(i + pts.size - 1) % pts.size]
            val curr = pts[i]
            val next = pts[(i + 1) % pts.size]

            val dx1 = prev.x - curr.x
            val dy1 = prev.y - curr.y
            val len1 = hypot(dx1, dy1).coerceAtLeast(1f)

            val dx2 = next.x - curr.x
            val dy2 = next.y - curr.y
            val len2 = hypot(dx2, dy2).coerceAtLeast(1f)

            val r = minOf(cornerRadius, len1 * 0.4f, len2 * 0.4f)
            val start = Offset(curr.x + dx1 * (r / len1), curr.y + dy1 * (r / len1))
            val end = Offset(curr.x + dx2 * (r / len2), curr.y + dy2 * (r / len2))

            if (i == 0) moveTo(start.x, start.y) else lineTo(start.x, start.y)
            quadraticTo(curr.x, curr.y, end.x, end.y)
        }
        close()
    }
}

@Composable
private fun SplashSystemBarsSync(isLightBackground: Boolean) {
    val view = LocalView.current
    val activity = remember(view) { view.context.findSplashActivity() }

    LaunchedEffect(activity, isLightBackground) {
        val window = activity?.window ?: return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(window, view)
        controller.isAppearanceLightStatusBars = isLightBackground
        controller.isAppearanceLightNavigationBars = isLightBackground
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = false
            controller.isAppearanceLightNavigationBars = false
        }
    }
}

private tailrec fun Context.findSplashActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findSplashActivity()
    else -> null
}
