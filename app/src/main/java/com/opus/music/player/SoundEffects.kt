package com.opus.music.player

import android.media.audiofx.LoudnessEnhancer
import androidx.media3.exoplayer.ExoPlayer

/**
 * Volume boost via [LoudnessEnhancer] on the player's audio session.
 * Gain is in millibels (1 dB = 100 mB), 0 = off. Everything fails
 * gracefully: if the device can't do it, playback continues untouched.
 */
class VolumeBoostController {

    private var enhancer: LoudnessEnhancer? = null
    private var sessionId: Int = 0
    private var player: ExoPlayer? = null
    var gainMb: Int = 0
        private set

    @Synchronized
    fun bind(p: ExoPlayer, gainMb: Int) {
        player = p
        this.gainMb = gainMb.coerceIn(0, MAX_BOOST_MB)
        apply()
    }

    @Synchronized
    fun setGain(mb: Int) {
        gainMb = mb.coerceIn(0, MAX_BOOST_MB)
        apply()
    }

    @Synchronized
    fun apply() {
        val p = player ?: return
        val sid = try {
            p.audioSessionId
        } catch (_: Exception) {
            0
        }
        if (sid == 0 || gainMb <= 0) {
            releaseFx()
            return
        }
        if (enhancer != null && sid == sessionId) return
        releaseFx()
        try {
            val e = LoudnessEnhancer(sid)
            e.setTargetGain(gainMb)
            e.enabled = true
            enhancer = e
            sessionId = sid
        } catch (_: Exception) {
            enhancer = null
            sessionId = 0
        }
    }

    @Synchronized
    fun release() {
        releaseFx()
        player = null
    }

    private fun releaseFx() {
        try {
            enhancer?.release()
        } catch (_: Exception) {
        }
        enhancer = null
        sessionId = 0
    }

    companion object {
        /** +10 dB max boost. */
        const val MAX_BOOST_MB = 1000
    }
}

/**
 * Simple 3-band compressor via [DynamicsProcessing] on the player's audio
 * session. Three presets; everything fails gracefully on devices without
 * support.
 */
class CompressorController {

    private var dp: Any? = null // DynamicsProcessing, API28+ only (S10)
    private var sessionId: Int = 0
    private var player: ExoPlayer? = null
    var preset: Int = PRESET_OFF
        private set

    @Synchronized
    fun bind(p: ExoPlayer, preset: Int) {
        player = p
        this.preset = preset.coerceIn(PRESET_OFF, PRESET_FIRM)
        apply()
    }

    @Synchronized
    fun setPreset(preset: Int) {
        this.preset = preset.coerceIn(PRESET_OFF, PRESET_FIRM)
        apply()
    }

    @Synchronized
    fun apply() {
        val p = player ?: return
        val sid = try {
            p.audioSessionId
        } catch (_: Exception) {
            0
        }
        if (android.os.Build.VERSION.SDK_INT < 28) { releaseFx(); return }
        if (sid == 0 || preset == PRESET_OFF) {
            releaseFx()
            return
        }
        if (dp != null && sid == sessionId) return
        releaseFx()
        try {
            dp = CompressorApi28.create(sid, preset)
            sessionId = sid
        } catch (_: Throwable) {
            dp = null
            sessionId = 0
        }
    }

    @Synchronized
    fun release() {
        releaseFx()
        player = null
    }

    private fun releaseFx() {
        try { if (android.os.Build.VERSION.SDK_INT >= 28) CompressorApi28.release(dp) } catch (_: Throwable) {}
        dp = null
        sessionId = 0
    }
    companion object {
        const val PRESET_OFF = 0
        const val PRESET_GENTLE = 1
        const val PRESET_FIRM = 2
        val PRESET_NAMES = listOf("Off", "Gentle", "Firm")
    }
}

/** Isolated so API 26/27 never load DynamicsProcessing (added API 28). Only called when SDK>=28. */
@androidx.annotation.RequiresApi(28)
private object CompressorApi28 {
    fun create(sid: Int, preset: Int): Any {
        val (attack, release, ratio, threshold, makeup) = when (preset) {
            CompressorController.PRESET_FIRM -> floatArrayOf(3f, 80f, 4f, -18f, 4f)
            else -> floatArrayOf(10f, 120f, 2f, -24f, 2f)
        }
        val cutoffs = floatArrayOf(250f, 2000f, 20000f)
        val mbc = android.media.audiofx.DynamicsProcessing.Mbc(true, true, 3)
        for (i in 0 until 3) {
            mbc.setBand(i, android.media.audiofx.DynamicsProcessing.MbcBand(
                true, attack, release, ratio, threshold, 12f, -90f, 1f, 0f, makeup, cutoffs[i]))
        }
        val cfg = android.media.audiofx.DynamicsProcessing.Config.Builder(
            android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            2, false, 0, true, 3, false, 0, false
        ).setMbcAllChannelsTo(mbc).build()
        val effect = android.media.audiofx.DynamicsProcessing(0, sid, cfg)
        effect.enabled = true
        return effect
    }
    fun release(dp: Any?) { try { (dp as? android.media.audiofx.DynamicsProcessing)?.release() } catch (_: Throwable) {} }
}
