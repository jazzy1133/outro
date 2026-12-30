// JVM tests for the artwork-palette accent picking (Phase D7):
// ui/ArtworkPalette.kt's PaletteMath. Pure math over packed ARGB ints.
// Run: kotlinc unit_tests_palette.kt ../app/src/main/java/com/opus/music/ui/ArtworkPalette.kt -include-runtime -d pal.jar && java -jar pal.jar
import com.opus.music.ui.PaletteMath

private var pass = 0
private var fail = 0
private fun check(name: String, cond: Boolean) {
    if (cond) { pass++; println("PASS  $name") }
    else { fail++; println("FAIL  $name") }
}

private fun argb(r: Int, g: Int, b: Int): Int =
    (0xFF shl 24) or (r shl 16) or (g shl 8) or b

fun main() {
    // A field of deep purple yields a purple-ish accent.
    run {
        val px = IntArray(64) { argb(70, 30, 120) }
        val a = PaletteMath.accent(px)
        check("purple field -> accent found", a != null)
        if (a != null) {
            val r = (a shr 16) and 0xFF
            val b = a and 0xFF
            check("accent stays purple (b > r)", b > r)
        }
    }
    // Pure grey yields nothing (achromatic).
    run {
        val px = IntArray(64) { argb(120, 120, 120) }
        check("grey field -> null", PaletteMath.accent(px) == null)
    }
    // Empty input yields nothing.
    run {
        check("empty -> null", PaletteMath.accent(IntArray(0)) == null)
    }
    // Transparent pixels are ignored; the coloured minority still wins.
    run {
        val transparent = 0x00000000
        val px = IntArray(64) { i ->
            if (i < 48) transparent else argb(200, 60, 40)
        }
        val a = PaletteMath.accent(px)
        check("transparent ignored, red found", a != null)
        if (a != null) {
            val r = (a shr 16) and 0xFF
            val g = (a shr 8) and 0xFF
            check("accent is red-dominant", r > g + 40)
        }
    }
    // Near-black saturated pixels are lifted into the usable band:
    // the accent must be visibly brighter than the source.
    run {
        val px = IntArray(64) { argb(25, 5, 40) }
        val a = PaletteMath.accent(px)
        check("dark purple -> accent found", a != null)
        if (a != null) {
            val lum = 0.299 * ((a shr 16) and 0xFF) +
                0.587 * ((a shr 8) and 0xFF) + 0.114 * (a and 0xFF)
            check("dark source lifted (lum > 50)", lum > 50)
        }
    }
    // The dominant colour wins over a loud minority.
    run {
        val px = IntArray(100) { i ->
            if (i < 80) argb(30, 90, 160) else argb(255, 80, 0)
        }
        val a = PaletteMath.accent(px)
        check("majority blue -> accent found", a != null)
        if (a != null) {
            val bch = a and 0xFF
            val rch = (a shr 16) and 0xFF
            check("majority wins (blue dominant)", bch > rch)
        }
    }
    // Fully desaturated bright image: no accent (UI keeps its default).
    run {
        val px = IntArray(64) { argb(240, 240, 240) }
        check("white field -> null", PaletteMath.accent(px) == null)
    }

    // --- 1.4.7-test2 dull-accent fixtures (device screenshots) ---
    fun hsl(argb: Int): Triple<Float, Float, Float> {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val mx = maxOf(r, g, b); val mn = minOf(r, g, b)
        val l = (mx + mn) / 2f; val d = mx - mn
        val s = if (d == 0f) 0f
            else if (l > 0.5f) d / (2f - mx - mn) else d / (mx + mn)
        var h = 0f
        if (d != 0f) {
            h = when (mx) {
                r -> 60f * (((g - b) / d) % 6f)
                g -> 60f * ((b - r) / d + 2f)
                else -> 60f * ((r - g) / d + 4f)
            }
            if (h < 0f) h += 360f
        }
        return Triple(h, s, l)
    }
    fun vividCheck(name: String, src: Int, hueLo: Float, hueHi: Float,
                   whiteIcon: Boolean) {
        val a = PaletteMath.accent(IntArray(64) { src })
        check("$name -> accent found", a != null)
        if (a == null) return
        val (h, s, l) = hsl(a)
        check("$name vivid (S>=0.53, L 0.48..0.64)",
            s >= 0.53f && l in 0.48f..0.64f)
        check("$name hue kept ($hueLo..$hueHi)", h in hueLo..hueHi)
        val icon = PaletteMath.iconOn(a)
        check("$name icon " + if (whiteIcon) "white" else "dark ink",
            icon == if (whiteIcon) 0xFFFFFFFF.toInt() else 0xFF1A1206.toInt())
        // vividify is idempotent on an already-vivid accent
        check("$name vividify idempotent", PaletteMath.vividify(a) == a)
    }
    // Salok Mahala 9: deep navy artwork -> vivid blue, white icon
    vividCheck("dark blue", argb(16, 24, 120), 215f, 260f, true)
    // Tasveeran: dull muted purple -> vivid violet, white icon
    vividCheck("dull purple", argb(96, 64, 110), 255f, 310f, true)
    // Nazar: bright brass already in window -> unchanged-ish, dark icon
    run {
        val brass = argb(232, 176, 75)
        val a = PaletteMath.accent(IntArray(64) { brass })
        check("bright brass -> accent found", a != null)
        if (a != null) {
            val dr = kotlin.math.abs(((a shr 16) and 0xFF) - 232)
            val dg = kotlin.math.abs(((a shr 8) and 0xFF) - 176)
            val db = kotlin.math.abs((a and 0xFF) - 75)
            check("bright brass unchanged-ish", dr <= 3 && dg <= 3 && db <= 3)
            check("bright brass icon dark ink",
                PaletteMath.iconOn(a) == 0xFF1A1206.toInt())
        }
    }
    // Too muted / near-black-muted -> null, UI falls back to brass
    check("muted grey-blue -> null (brass fallback)",
        PaletteMath.accent(IntArray(64) { argb(70, 74, 82) }) == null)
    check("near-black muted -> null (brass fallback)",
        PaletteMath.accent(IntArray(64) { argb(20, 18, 28) }) == null)

    // Hero play fill (test4): stronger floor S>=0.75, L 0.50..0.58.
    // Jogi orange-brown and Caramel pale brass both rendered dull as
    // the big filled circle under the shared vivid window.
    run {
        for ((name, src) in listOf(
            "jogi orange-brown" to argb(150, 84, 52),
            "caramel pale brass" to argb(214, 178, 120),
            "dark blue" to argb(16, 24, 120)
        )) {
            val a = PaletteMath.accent(IntArray(64) { src })
            check("$name hero accent found", a != null)
            if (a != null) {
                val (_, s, l) = hsl(PaletteMath.heroAccent(a))
                check("$name hero vivid (S>=0.73, L 0.48..0.60)",
                    s >= 0.73f && l in 0.48f..0.60f)
                check("$name hero idempotent",
                    PaletteMath.heroAccent(PaletteMath.heroAccent(a)) ==
                        PaletteMath.heroAccent(a))
            }
        }
    }

    println("---")
    println("$pass passed, $fail failed")
    if (fail > 0) kotlin.system.exitProcess(1)
}
