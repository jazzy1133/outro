package com.opus.music.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sin

/**
 * The approved Outro splash (demo v3), rebuilt as code layers over
 * pre-rendered bitmaps composited from the 1C icon art with the demo's
 * own math (scripts/make_splash_assets.py — the art is never redrawn).
 *
 * One timeline, ~2.0 s, play-once:
 *   the disc makes exactly one 360° ease-out-quint revolution landing
 *   OUTRO at the top; the letter zone dims as the spin lands; each
 *   letter's ring-sector panel then powers on O→U→T→R→O with a flash;
 *   a uniform ring bloom rises and decays; one soft diagonal sheen
 *   sweeps the disc; the centre note pulses last; the final frame is
 *   the exact original icon.
 */
private const val DUR = 2.0f // seconds (demo 3.2 s compressed ×0.62)

private fun clamp01(x: Float) = x.coerceIn(0f, 1f)
private fun ss(x: Float): Float {
    val t = clamp01(x)
    return t * t * (3f - 2f * t)
}
private fun easeOutQuint(x: Float): Float {
    val t = clamp01(x)
    return 1f - (1f - t).pow(5)
}
/** Demo flash envelope: fast smoothstep rise to 35%, exponential decay. */
private fun bump(x: Float): Float {
    if (x <= 0f || x >= 1f) return 0f
    return if (x <= 0.35f) ss(x / 0.35f)
    else exp(-2.6f * (x - 0.35f) / 0.65f)
}

// Resource NAMES, resolved at runtime: the manual pipeline never puts
// the app's generated R class on the Kotlin classpath (app code has
// never referenced R), so drawable ids are looked up via getIdentifier
// once and cached.
private object SplashArt {
    private val cache = HashMap<String, Int>()
    fun id(ctx: android.content.Context, name: String): Int =
        cache.getOrPut(name) {
            ctx.resources.getIdentifier(name, "drawable", ctx.packageName)
        }
}

private val LETTER_DIM = listOf(
    "splash_dim_o1", "splash_dim_u", "splash_dim_t", "splash_dim_r", "splash_dim_o2"
)
private val LETTER_BRIGHT = listOf(
    "splash_bright_o1", "splash_bright_u", "splash_bright_t",
    "splash_bright_r", "splash_bright_o2"
)
// Letter panel reveal starts (demo 1.34 + i*0.15, compressed ×0.62).
private val REVEALS = floatArrayOf(0.83f, 0.923f, 1.016f, 1.109f, 1.202f)

/** Pure rendering of the animation at [progress] 0..1 (square canvas). */
@Composable
fun SplashAnimation(progress: Float, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val t = progress * DUR
    val spin = 360f * easeOutQuint(t / 0.65f)
    // Fixed light: in 0.12–0.43, out 1.21–1.61.
    val sheenEnv = ss((t - 0.12f) / 0.31f) * (1f - ss((t - 1.21f) / 0.40f))
    // Letter zone dims as the spin lands (0.61–0.68).
    val dimEnv = ss((t - 0.61f) / 0.07f)
    // Uniform ring bloom (wide + core), peaks ~0.90, gone by 1.43/1.71.
    val bloomWide = ss((t - 0.68f) / 0.22f) * (1f - ss((t - 1.05f) / 0.38f))
    val bloomCore = ss((t - 0.71f) / 0.19f) * (1f - ss((t - 1.25f) / 0.46f))
    // One diagonal sheen sweep, 1.24–1.63.
    val sweepT = clamp01((t - 1.24f) / 0.39f)
    val sweepEnv = if (t < 1.24f || t > 1.63f) 0f else sin(PI * sweepT).toFloat()
    // Centre-note pulse last, 1.43–1.77.
    val noteEnv = bump((t - 1.43f) / 0.34f)

    BoxWithConstraints(modifier) {
        val w = maxWidth
        // Disc geometry in canvas fractions (assets are 960px squares).
        val discD = w * (762f / 960f)
        val discLeft = w * (99f / 960f)
        val discTop = w * (102f / 960f)
        // Ring panel crops: box (252,255,456) of 960.
        val ringSize = w * (456f / 960f)
        val ringLeft = w * (252f / 960f)
        val ringTop = w * (255f / 960f)

        Image(painterResource(SplashArt.id(ctx, "splash_bg")), null,
            Modifier.fillMaxSize(), contentScale = ContentScale.FillBounds)
        // The spinning disc (exactly one turn, ease-out quint).
        Image(painterResource(SplashArt.id(ctx, "splash_disc")), null,
            Modifier.fillMaxSize().graphicsLayer { rotationZ = spin },
            contentScale = ContentScale.FillBounds)
        // Fixed light, clipped to the disc by its baked alpha.
        if (sheenEnv > 0.01f) {
            Image(painterResource(SplashArt.id(ctx, "splash_sheen")), null,
                Modifier.fillMaxSize().graphicsLayer { alpha = 0.55f * sheenEnv },
                contentScale = ContentScale.FillBounds)
        }
        // Diagonal sheen sweep (synthetic light, same treatment as demo).
        if (sweepEnv > 0.01f) {
            Box(
                Modifier
                    .offset(x = discLeft, y = discTop)
                    .size(discD)
                    .clip(CircleShape)
            ) {
                Box(
                    Modifier
                        .offset(x = w * (-0.85f + 1.7f * sweepT))
                        .size(width = w * 0.55f, height = discD)
                        .graphicsLayer { alpha = 0.30f * sweepEnv; rotationZ = -25f }
                        .background(
                            Brush.horizontalGradient(
                                listOf(Color.Transparent, Color(0xFFFFF3D0), Color.Transparent)
                            )
                        )
                )
            }
        }
        // Letter panels: dim (until revealed) then a power-on flash.
        LETTER_DIM.forEachIndexed { i, dimRes ->
            val revealed = t >= REVEALS[i]
            if (!revealed && dimEnv > 0.01f) {
                Image(painterResource(SplashArt.id(ctx, dimRes)), null,
                    Modifier.offset(x = ringLeft, y = ringTop).size(ringSize)
                        .graphicsLayer { alpha = dimEnv },
                    contentScale = ContentScale.FillBounds)
            }
            if (revealed) {
                val flash = bump((t - REVEALS[i]) / 0.21f)
                if (flash > 0.01f) {
                    Image(painterResource(SplashArt.id(ctx, LETTER_BRIGHT[i])), null,
                        Modifier.offset(x = ringLeft, y = ringTop).size(ringSize)
                            .graphicsLayer { alpha = flash },
                        contentScale = ContentScale.FillBounds)
                }
            }
        }
        // Uniform ring bloom.
        if (bloomWide > 0.01f) {
            Image(painterResource(SplashArt.id(ctx, "splash_bloom_wide")), null,
                Modifier.fillMaxSize().graphicsLayer { alpha = bloomWide },
                contentScale = ContentScale.FillBounds)
        }
        if (bloomCore > 0.01f) {
            Image(painterResource(SplashArt.id(ctx, "splash_bloom_core")), null,
                Modifier.fillMaxSize().graphicsLayer { alpha = bloomCore },
                contentScale = ContentScale.FillBounds)
        }
        // Centre-note pulse.
        if (noteEnv > 0.01f) {
            Image(painterResource(SplashArt.id(ctx, "splash_note")), null,
                Modifier.fillMaxSize().graphicsLayer { alpha = noteEnv },
                contentScale = ContentScale.FillBounds)
        }
    }
}

/**
 * Cold-start splash overlay: plays once over the brand background,
 * tap skips. With reduce-motion it shows the finished icon briefly
 * (a plain hold) instead of the animation.
 */
@Composable
fun SplashScreen(onFinished: () -> Unit) {
    val reduce = rememberReduceMotion()
    val progress = remember { Animatable(0f) }
    var finished by remember { mutableStateOf(false) }
    fun finish() {
        if (!finished) {
            finished = true
            onFinished()
        }
    }
    LaunchedEffect(Unit) {
        if (reduce) {
            progress.snapTo(1f)
            kotlinx.coroutines.delay(600)
        } else {
            // Same approved timeline, compressed to ~1.1 s so the app
            // is interactive sooner (P11). Tap still skips.
            progress.animateTo(1f, tween(1100, easing = LinearEasing))
        }
        finish()
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xFF100A31))
            .semantics { contentDescription = "Outro" }
            .clickable { finish() },
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints {
            val side = minOf(maxWidth, maxHeight) * 0.82f
            SplashAnimation(progress.value, Modifier.size(side))
        }
    }
}
