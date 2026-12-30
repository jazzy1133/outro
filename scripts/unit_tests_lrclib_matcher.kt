import com.opus.music.lyrics.LrclibMatcher

/**
 * JVM self-tests for the LRCLIB /api/search fallback matcher (1.4.0):
 * cleaning (feat./brackets), primary artist, duration gating and
 * candidate scoring — the pieces that decide whether a search result
 * is really the same song (a wrong pick would show another song's
 * lyrics, worse than none).
 */
var failures = 0

fun check(name: String, cond: Boolean) {
    if (cond) println("PASS: $name") else {
        println("FAIL: $name")
        failures++
    }
}

fun cand(title: String, artist: String, dur: Double?, synced: Boolean = true) =
    LrclibMatcher.Candidate(title, artist, dur, synced)

fun main() {
    // --- cleaning ---
    check("cleanTitle strips (feat. ...)", LrclibMatcher.cleanTitle("Song (feat. Someone)") == "Song")
    check("cleanTitle strips [Ft. ...]", LrclibMatcher.cleanTitle("Song [Ft. X]") == "Song")
    check("cleanTitle strips trailing feat.", LrclibMatcher.cleanTitle("Song feat. Someone") == "Song")
    check("cleanTitle strips (Remix)", LrclibMatcher.cleanTitle("Song (Remix)") == "Song")
    check("cleanTitle keeps plain title", LrclibMatcher.cleanTitle("Plain Song") == "Plain Song")
    check("primaryArtist takes first of &", LrclibMatcher.primaryArtist("A & B") == "A")
    check("primaryArtist strips feat.", LrclibMatcher.primaryArtist("A feat. B") == "A")
    check("normalize folds case/punct", LrclibMatcher.normalize("Hello,  World!") == "hello world")

    // --- duration gating ---
    val farOff = cand("Song", "Artist", 400.0)
    check("duration off by >15s is rejected",
        LrclibMatcher.score("Song", "Artist", 200, farOff) == -1)
    val noSync = cand("Song", "Artist", 200.0, synced = false)
    check("candidate without synced lyrics is rejected",
        LrclibMatcher.score("Song", "Artist", 200, noSync) == -1)

    // --- scoring / picking ---
    val exact = cand("Song", "Artist", 201.0)
    val sameTitleWrongArtist = cand("Song", "Someone Else", 200.0)
    val idx = LrclibMatcher.pickBest("Song", "Artist", 200, listOf(sameTitleWrongArtist, exact))
    check("exact match wins over same-title wrong-artist", idx == 1)

    val decorated = LrclibMatcher.pickBest(
        "Song (feat. Guest)", "Artist feat. Guest", 200,
        listOf(cand("Song", "Artist", 199.0)),
    )
    check("decorated Navidrome metadata matches clean LRCLIB entry", decorated == 0)

    val allForeign = LrclibMatcher.pickBest(
        "My Song", "My Artist", 200,
        listOf(cand("Other Song", "Other Artist", 90.0), cand("Third Song", "Third Artist", 320.0)),
    )
    check("no plausible candidate -> -1 (no wrong lyrics)", allForeign == -1)

    val radioEdit = LrclibMatcher.pickBest(
        "Song", "Artist", 213,
        listOf(cand("Song", "Artist", 205.0), cand("Song", "Artist", 214.0)),
    )
    check("closest duration wins among same title/artist", radioEdit == 1)

    val unknownDur = LrclibMatcher.pickBest(
        "Song", "Artist", 0,
        listOf(cand("Song", "Artist", null)),
    )
    check("unknown durations still allow an exact title/artist match", unknownDur == 0)

    if (failures > 0) {
        println("RESULT: $failures FAILURES")
        kotlin.system.exitProcess(1)
    }
    println("ALL LRCLIB MATCHER CHECKS PASSED")
}
