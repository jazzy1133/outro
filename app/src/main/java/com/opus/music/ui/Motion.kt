package com.opus.music.ui

import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.opus.music.Graph

/**
 * Single source for the reduce-motion decision (Phase D7): the in-app
 * setting OR the system animator scale being off. Consulted by the
 * splash, the player morph, the palette scale and the visualizer so
 * they all honour the same switch.
 */
object Motion {
    fun reduceMotion(): Boolean {
        val pref = try { Graph.settings.isReduceMotion() } catch (_: Exception) { false }
        if (pref) return true
        // System "Remove animations" / animator duration scale 0.
        return try { !ValueAnimator.areAnimatorsEnabled() } catch (_: Exception) { false }
    }
}

@Composable
fun rememberReduceMotion(): Boolean {
    LocalContext.current // ensure a context exists in composition
    return remember { Motion.reduceMotion() }
}
