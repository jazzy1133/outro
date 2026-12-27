package com.opus.music.ui

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import coil.Coil
import coil.request.ImageRequest
import coil.request.SuccessResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Artwork colour accents (Phase D6). PaletteMath is pure (JVM-tested):
 * it finds the dominant COLOURFUL colour of a bitmap's pixels and
 * normalizes it into a usable accent range. ArtworkPalette does the
 * Coil fetch at thumbnail size and caches per URL.
 */
object PaletteMath {
    /**
     * @param pixels ARGB ints
     * @return an RGB accent colour (alpha forced opaque), or null when
     * the image has no usable colour (all grey/black/white).
     */
    fun accent(pixels: IntArray): Int? {
        if (pixels.isEmpty()) return null
        // 4 bits/channel buckets; weight colourful pixels higher so a
        // mostly-grey cover with one strong colour still accents it.
        val counts = FloatArray(4096)
        val sumR = FloatArray(4096)
        val sumG = FloatArray(4096)
        val sumB = FloatArray(4096)
        for (p in pixels) {
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            val mx = max(r, max(g, b))
            val mn = min(r, min(g, b))
            if (mx < 24 || mx > 245 && mn > 220) continue // near-black / blown white
            val sat = if (mx == 0) 0f else (mx - mn).toFloat() / mx
            val w = 0.25f + sat * 2f
            val idx = ((r shr 4) shl 8) or ((g shr 4) shl 4) or (b shr 4)
            counts[idx] += w
            sumR[idx] += r * w
            sumG[idx] += g * w
            sumB[idx] += b * w
        }
        var best = -1
        var bestW = 0f
        for (i in counts.indices) {
            if (counts[i] > bestW) { bestW = counts[i]; best = i }
        }
        if (best < 0 || bestW <= 0f) return null
        val r = (sumR[best] / counts[best]).toInt()
        val g = (sumG[best] / counts[best]).toInt()
        val b = (sumB[best] / counts[best]).toInt()
        // If even the winning bucket is essentially achromatic, the
        // image has no usable colour — return null rather than letting
        // normalize() invent a hue from grey.
        val wmx = max(r, max(g, b))
        val wmn = min(r, min(g, b))
        val wsat = if (wmx == 0) 0f else (wmx - wmn).toFloat() / wmx
        // Too muted (or near-black AND muted) to vividify honestly:
        // return null so the UI falls back to the theme brass instead
        // of inventing a dull tint (1.4.7-test2 dull-accent fix).
        if (wsat < 0.15f) return null
        if (wmx < 36 && wsat < 0.40f) return null
        return normalize(r, g, b)
    }

    /** Push a colour into a VIVID accent window: saturation >= 0.55,
     * lightness clamped to 0.50..0.62. The old window (S>=0.35,
     * L 0.32..0.62) let dark/muted artwork (deep blue, dull purple)
     * through nearly unchanged, and blending over the dark surface
     * darkened it further — the 1.4.7-test dull play button. A
     * colour already inside the window (bright brass) is unchanged. */
    fun normalize(r: Int, g: Int, b: Int, minSat: Float = 0.55f,
        lightMin: Float = 0.50f, lightMax: Float = 0.62f): Int {
        var rf = r / 255f
        var gf = g / 255f
        var bf = b / 255f
        val mx = max(rf, max(gf, bf))
        val mn = min(rf, min(gf, bf))
        val l = (mx + mn) / 2f
        val d = mx - mn
        val s = if (d == 0f) 0f else if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        // Hue (degrees)
        var h = 0f
        if (d != 0f) {
            h = when (mx) {
                rf -> 60f * (((gf - bf) / d) % 6f)
                gf -> 60f * ((bf - rf) / d + 2f)
                else -> 60f * ((rf - gf) / d + 4f)
            }
            if (h < 0f) h += 360f
        }
        val ns = max(s, minSat)
        val nl = l.coerceIn(lightMin, lightMax)
        // HSV-ish rebuild via HSL
        val c = (1f - abs(2f * nl - 1f)) * ns
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = nl - c / 2f
        val (rr, gg, bb) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val ri = ((rr + m) * 255).roundToInt().coerceIn(0, 255)
        val gi = ((gg + m) * 255).roundToInt().coerceIn(0, 255)
        val bi = ((bb + m) * 255).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    /** Re-clamp an already-extracted accent into the vivid window.
     * Defence in depth for any path that blends/tints the accent
     * before display, so it can never render dull again. */
    fun vividify(argb: Int): Int = normalize(
        (argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF
    )

    /** Hero play-button fill (1.4.7-test4): stronger floor than the
     * shared accent — S>=0.75, L 0.50..0.58. The shared window still
     * rendered flat orange-brown / pale brass as a big filled circle
     * on device; seek/waveform keep the calmer vividify window. */
    fun heroAccent(argb: Int): Int = normalize(
        (argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF,
        minSat = 0.75f, lightMin = 0.50f, lightMax = 0.58f
    )

    /** WCAG relative luminance (linearized sRGB), 0..1. */
    fun relativeLuminance(argb: Int): Float {
        fun lin(c: Int): Float {
            val v = c / 255f
            return if (v <= 0.04045f) v / 12.92f
            else Math.pow(((v + 0.055f) / 1.055f).toDouble(), 2.4).toFloat()
        }
        return 0.2126f * lin((argb shr 16) and 0xFF) +
            0.7152f * lin((argb shr 8) and 0xFF) +
            0.0722f * lin(argb and 0xFF)
    }

    /** Icon colour with the better contrast on [argb]: white on dark
     * fills (vivid blue/purple), dark ink on bright fills (brass).
     * The old fixed dark ink was near-invisible on dark accents. */
    fun iconOn(argb: Int): Int {
        val lum = relativeLuminance(argb)
        val contrastWhite = 1.05f / (lum + 0.05f)
        val contrastInk = (lum + 0.05f) / 0.055f
        return if (contrastWhite >= contrastInk) 0xFFFFFFFF.toInt()
        else 0xFF1A1206.toInt()
    }
}

object ArtworkPalette {
    private val cache = android.util.LruCache<String, Int>(24)

    suspend fun accent(context: Context, url: String): Int? {
        cache.get(url)?.let { return it }
        return try {
            // Coil singleton: shares the memory/disk cache with the UI's
            // AsyncImages instead of a throwaway loader per call.
            val loader = Coil.imageLoader(context)
            val req = ImageRequest.Builder(context)
                .data(url)
                .size(48, 48)
                .allowHardware(false)
                .build()
            val result = loader.execute(req)
            val bmp = (result as? SuccessResult)?.drawable as? android.graphics.drawable.BitmapDrawable
                ?: return null
            val bitmap: Bitmap = bmp.bitmap ?: return null
            val w = bitmap.width
            val h = bitmap.height
            val pixels = IntArray(w * h)
            bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
            PaletteMath.accent(pixels)?.also { cache.put(url, it) }
        } catch (_: Exception) { null }
    }
}

/** Accent colour for [url]'s artwork, or null until/unless extracted. */
@Composable
fun rememberArtworkAccent(url: String?): State<Int?> {
    val ctx = LocalContext.current
    return produceState<Int?>(initialValue = null, url) {
        value = if (url.isNullOrBlank()) null
        else ArtworkPalette.accent(ctx.applicationContext, url)
    }
}

/** Blend an accent with a base colour, then re-clamp into the vivid
 * window. The plain 60%-over-dark-surface blend was half the dull
 * play-button bug: it dragged an already-dark accent darker. Any
 * caller still blending now gets a vivid result regardless. */
fun blendAccent(accent: Int, base: Color, accentWeight: Float = 0.6f): Color {
    val a = Color(accent)
    val blended = Color(
        red = a.red * accentWeight + base.red * (1f - accentWeight),
        green = a.green * accentWeight + base.green * (1f - accentWeight),
        blue = a.blue * accentWeight + base.blue * (1f - accentWeight),
        alpha = 1f
    )
    return Color(PaletteMath.vividify(
        (0xFF shl 24) or ((blended.red * 255).toInt() shl 16) or
            ((blended.green * 255).toInt() shl 8) or
            (blended.blue * 255).toInt()
    ))
}
