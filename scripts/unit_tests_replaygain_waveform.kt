// Pure-JVM tests for ReplayGainMath + WaveformMath (Phases F1/F2).
// NOTE: ReplayGainInfo lives in network/Models.kt (kotlinx-serialized);
// this test compiles Models.kt's ReplayGainInfo only via a stub below if
// the real file is not on the compile line — the runner compiles the two
// math files + Models.kt together, so no stub is needed there.
import com.opus.music.network.ReplayGainInfo
import com.opus.music.player.ReplayGainMath
import com.opus.music.player.WaveformMath
import kotlin.math.abs

var failures = 0
fun check(name: String, cond: Boolean) {
    if (cond) println("PASS: $name") else { println("FAIL: $name"); failures++ }
}
fun near(a: Float, b: Float, eps: Float = 0.01f) = abs(a - b) <= eps

fun main() {
    // --- ReplayGain ---
    check("no info -> unity", ReplayGainMath.linearGain(null, "track") == 1f)
    check("off -> unity", ReplayGainMath.linearGain(ReplayGainInfo(trackGain = -8.0), "off") == 1f)
    check("-6.02 dB halves (no peak, attenuate ok)",
        near(ReplayGainMath.linearGain(ReplayGainInfo(trackGain = -6.02), "track"), 0.5f, 0.02f))
    check("+6 dB without peak clamps to unity (attenuate-only)",
        ReplayGainMath.linearGain(ReplayGainInfo(trackGain = 6.0), "track") == 1f)
    check("+6 dB with peak 0.5 allows full boost",
        near(ReplayGainMath.linearGain(ReplayGainInfo(trackGain = 6.0, trackPeak = 0.5), "track"), 1.995f, 0.03f))
    check("+12 dB with peak 0.9 clamps to 1/peak",
        near(ReplayGainMath.linearGain(ReplayGainInfo(trackGain = 12.0, trackPeak = 0.9), "track"), 1.111f, 0.02f))
    check("album mode prefers albumGain",
        near(ReplayGainMath.linearGain(ReplayGainInfo(trackGain = 0.0, albumGain = -6.02), "album"), 0.5f, 0.02f))
    check("album mode falls back to trackGain",
        near(ReplayGainMath.linearGain(ReplayGainInfo(trackGain = -6.02), "album"), 0.5f, 0.02f))
    check("track mode falls back to albumGain",
        near(ReplayGainMath.linearGain(ReplayGainInfo(albumGain = -6.02), "track"), 0.5f, 0.02f))
    check("extreme cut floors at 0.05",
        ReplayGainMath.linearGain(ReplayGainInfo(trackGain = -60.0), "track") == 0.05f)

    // --- Waveform ---
    val silence = FloatArray(44100)
    check("silence -> zero buckets", WaveformMath.buckets(silence, 10).all { it == 0f })
    val loud = FloatArray(44100) { 0.8f }
    val lb = WaveformMath.buckets(loud, 10)
    check("constant loud -> all buckets 1", lb.all { near(it, 1f) })
    val half = FloatArray(44100) { i -> if (i < 22050) 0.9f else 0.09f }
    val hb = WaveformMath.buckets(half, 2)
    check("quiet half normalizes to ~0.1", near(hb[1], 0.1f, 0.02f) && near(hb[0], 1f))
    check("empty samples -> zero buckets", WaveformMath.buckets(FloatArray(0), 5).size == 5)
    val rt = WaveformMath.decode(WaveformMath.encode(lb))
    check("encode/decode round-trips", rt.size == lb.size && rt.indices.all { near(rt[it], lb[it], 0.002f) })
    check("decode garbage -> empty", WaveformMath.decode("").isEmpty())

    if (failures > 0) { println("$failures FAILURES"); kotlin.system.exitProcess(1) }
    println("ALL REPLAYGAIN + WAVEFORM CHECKS PASSED")
}
