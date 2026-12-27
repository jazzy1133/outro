package com.opus.music.player

import com.opus.music.network.ReplayGainInfo
import kotlin.math.pow

/**
 * ReplayGain math (pure, JVM-tested). Converts a track's ReplayGain
 * metadata (OpenSubsonic `replayGain` object on the song) into a linear
 * gain factor for the player volume product.
 *
 * Rules:
 *  - mode "off" (or no data) -> 1.0 (no change).
 *  - mode "album" prefers albumGain, falls back to trackGain;
 *    mode "track" the reverse.
 *  - Peak-aware: the linear gain never exceeds 1/peak, so a positive
 *    gain can't clip a track whose peak is known. Without peak data
 *    the gain is attenuate-only (capped at 1.0) — boosting blind is
 *    how you get distortion.
 */
object ReplayGainMath {
    const val MODE_OFF = "off"
    const val MODE_TRACK = "track"
    const val MODE_ALBUM = "album"

    fun linearGain(info: ReplayGainInfo?, mode: String): Float {
        if (info == null || mode == MODE_OFF) return 1f
        val db = when (mode) {
            MODE_ALBUM -> info.albumGain ?: info.trackGain
            else -> info.trackGain ?: info.albumGain
        } ?: return 1f
        var linear = 10.0.pow(db / 20.0)
        val peak = when (mode) {
            MODE_ALBUM -> info.albumPeak ?: info.trackPeak
            else -> info.trackPeak ?: info.albumPeak
        }
        linear = if (peak != null && peak > 0.0) {
            minOf(linear, 1.0 / peak)
        } else {
            minOf(linear, 1.0)
        }
        return linear.toFloat().coerceIn(0.05f, 4f)
    }
}
