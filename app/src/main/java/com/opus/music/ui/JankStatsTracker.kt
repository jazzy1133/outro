package com.opus.music.ui

import android.app.Activity
import android.content.Context
import androidx.metrics.performance.JankStats
import com.opus.music.Graph

/**
 * JankStats wiring (Phase C3), behind the `jank_stats` settings flag
 * (default off). While enabled it counts UI frames for the activity
 * window and remembers a per-session summary (frames / jank frames /
 * worst frame ms) in prefs, shown in Settings. There is no emulator in
 * this environment, so before/after numbers can only come from the
 * user's device — the plumbing is what's shipped here.
 */
object JankStatsTracker {
    private var jankStats: JankStats? = null
    @Volatile private var frames = 0L
    @Volatile private var jank = 0L
    @Volatile private var worstMs = 0L

    fun startIfEnabled(activity: Activity) {
        val enabled = try { Graph.settings.isJankStatsEnabled() } catch (_: Exception) { false }
        if (!enabled || jankStats != null) return
        try {
            frames = 0; jank = 0; worstMs = 0
            val js = JankStats.createAndTrack(activity.window) { frameData ->
                try {
                    frames++
                    if (frameData.isJank) jank++
                    val ms = frameData.frameDurationUiNanos / 1_000_000
                    if (ms > worstMs) worstMs = ms
                } catch (_: Exception) { }
            }
            js.isTrackingEnabled = true
            jankStats = js
        } catch (_: Exception) {
            jankStats = null
        }
    }

    /** Persist the session summary and stop tracking (activity pause). */
    fun stopAndSave(context: Context) {
        val js = jankStats ?: return
        try { js.isTrackingEnabled = false } catch (_: Exception) { }
        jankStats = null
        if (frames > 0) {
            try {
                Graph.settings.saveJankSummary(frames, jank, worstMs)
            } catch (_: Exception) { }
        }
    }
}
