package com.opus.music.player

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Waveform contour math (pure, JVM-tested): turns decoded PCM into a
 * fixed number of peak buckets for the waveform seekbar / ambient
 * visualizer. Buckets are RMS-based (perceived loudness tracks RMS
 * better than raw peak) and normalized so the loudest bucket is 1.
 */
object WaveformMath {
    const val BUCKETS = 120

    /**
     * @param samples mono PCM samples in -1..1
     * @return [buckets] values in 0..1 (all-zero input -> all zeros)
     */
    fun buckets(samples: FloatArray, buckets: Int = BUCKETS): FloatArray {
        if (buckets <= 0) return FloatArray(0)
        val out = FloatArray(buckets)
        if (samples.isEmpty()) return out
        val per = samples.size.toFloat() / buckets
        var max = 0f
        for (b in 0 until buckets) {
            val start = (b * per).toInt()
            val end = minOf(samples.size, ((b + 1) * per).toInt().coerceAtLeast(start + 1))
            var sum = 0.0
            var n = 0
            for (i in start until end) {
                val v = samples[i]
                sum += v * v
                n++
            }
            val rms = if (n > 0) sqrt(sum / n).toFloat() else 0f
            out[b] = rms
            if (rms > max) max = rms
        }
        if (max > 0f) {
            for (b in 0 until buckets) out[b] = (out[b] / max).coerceIn(0f, 1f)
        }
        return out
    }

    /** Peak-absolute variant kept for tests/comparison. */
    fun peakBuckets(samples: FloatArray, buckets: Int = BUCKETS): FloatArray {
        if (buckets <= 0) return FloatArray(0)
        val out = FloatArray(buckets)
        if (samples.isEmpty()) return out
        val per = samples.size.toFloat() / buckets
        var max = 0f
        for (b in 0 until buckets) {
            val start = (b * per).toInt()
            val end = minOf(samples.size, ((b + 1) * per).toInt().coerceAtLeast(start + 1))
            var peak = 0f
            for (i in start until end) peak = maxOf(peak, abs(samples[i]))
            out[b] = peak
            if (peak > max) max = peak
        }
        if (max > 0f) for (b in 0 until buckets) out[b] = out[b] / max
        return out
    }

    fun encode(peaks: FloatArray): String =
        peaks.joinToString(",") { (it * 1000).toInt().toString() }

    fun decode(s: String): FloatArray {
        if (s.isBlank()) return FloatArray(0)
        return try {
            val parts = s.split(",")
            FloatArray(parts.size) { (parts[it].toIntOrNull() ?: 0) / 1000f }
        } catch (_: Exception) { FloatArray(0) }
    }
}
