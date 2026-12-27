package com.opus.music.lyrics

/**
 * Pure matching logic for the LRCLIB /api/search fallback (no Android
 * or network dependencies — unit-testable on the JVM).
 *
 * Why this exists: the exact /api/get lookup needs artist + track +
 * album + duration to match LRCLIB's record exactly, and real-world
 * Navidrome metadata often differs (feat. tags, bracketed suffixes,
 * romanised vs native-script titles, duration off by a few seconds).
 * The search fallback casts a wider net and scores the candidates so
 * a *wrong* song's lyrics are never picked: a candidate must clear
 * [MIN_SCORE] and, when both durations are known, be within
 * [MAX_DURATION_DIFF_SEC] of the track's duration — or
 * [EXACT_MATCH_MAX_DURATION_DIFF_SEC] when title and artist both match
 * exactly after normalisation (a same-song rip with a long intro/outro
 * should not be rejected on duration alone).
 *
 * Transliteration fallback: when the wanted and candidate titles share
 * no script at all (e.g. romanised Punjabi vs Gurmukhi), title text
 * comparison is meaningless, so the candidate is judged on artist +
 * duration only — and then only with an exact-normalised artist and a
 * duration within [TRANSLITERATION_MAX_DURATION_DIFF_SEC].
 */
object LrclibMatcher {

    /** One /api/search candidate, reduced to what scoring needs. */
    data class Candidate(
        val trackName: String,
        val artistName: String,
        val durationSec: Double?,
        val hasSynced: Boolean,
        /** Plain (unsynced) lyrics available. Plain-only candidates are
         * acceptable but penalised ([PLAIN_ONLY_PENALTY]) so a synced
         * candidate always wins when one exists. */
        val hasPlain: Boolean = false,
    )

    const val MAX_DURATION_DIFF_SEC = 15.0
    const val EXACT_MATCH_MAX_DURATION_DIFF_SEC = 25.0
    const val TRANSLITERATION_MAX_DURATION_DIFF_SEC = 3.0
    const val PLAIN_ONLY_PENALTY = 30
    const val MIN_SCORE = 60

    private val featRegex = Regex(
        """\s*[\(\[][^\)\]]*(feat\.?|ft\.?|featuring)[^\)\]]*[\)\]]""",
        RegexOption.IGNORE_CASE,
    )
    private val bracketRegex = Regex("""\s*[\(\[][^\)\]]*[\)\]]""")
    private val featTailRegex = Regex(
        """\s+(feat\.?|ft\.?|featuring)\s+.*$""",
        RegexOption.IGNORE_CASE,
    )
    private val nonWordRegex = Regex("""[^\p{L}\p{N}]+""")

    /** Title with feat./bracket decoration removed (for search queries). */
    fun cleanTitle(title: String): String {
        var t = title.replace(featRegex, "")
        t = t.replace(bracketRegex, "")
        t = t.replace(featTailRegex, "")
        return t.trim().ifEmpty { title.trim() }
    }

    /** Artist reduced to the primary name (before feat./&/,/x separators). */
    fun primaryArtist(artist: String): String {
        var a = artist.replace(featTailRegex, "")
        a = a.split("&", ",", " x ", " X ", " and ").firstOrNull()?.trim().orEmpty()
        return a.ifEmpty { artist.trim() }
    }

    /** Lowercase, punctuation-free form for comparisons. */
    fun normalize(s: String): String =
        s.lowercase().replace(nonWordRegex, " ").trim().replace(Regex("\\s+"), " ")

    private fun tokens(s: String): Set<String> =
        normalize(s).split(" ").filter { it.isNotEmpty() }.toSet()

    private fun textScore(want: String, got: String, exactPts: Int, containsPts: Int): Int {
        val w = normalize(want)
        val g = normalize(got)
        if (w.isEmpty() || g.isEmpty()) return 0
        if (w == g) return exactPts
        if (w in g || g in w) return containsPts
        val wt = tokens(want)
        val gt = tokens(got)
        if (wt.isEmpty() || gt.isEmpty()) return 0
        val jaccard = wt.intersect(gt).size.toDouble() / wt.union(gt).size.toDouble()
        return (jaccard * containsPts).toInt()
    }

    /** Exact match after normalisation (cleaned title / primary artist,
     * so feat./bracket decoration does not break exactness). */
    private fun exactTitle(wantTitle: String, c: Candidate): Boolean {
        val w = normalize(cleanTitle(wantTitle))
        val g = normalize(cleanTitle(c.trackName))
        return w.isNotEmpty() && w == g
    }

    private fun exactArtist(wantArtist: String, c: Candidate): Boolean {
        val w = normalize(primaryArtist(wantArtist))
        val g = normalize(primaryArtist(c.artistName))
        return w.isNotEmpty() && w == g
    }

    /** Unicode scripts used by the letters in [s] (COMMON/INHERITED/
     * UNKNOWN excluded — punctuation and digits carry no script). */
    private fun scriptsOf(s: String): Set<java.lang.Character.UnicodeScript> {
        val out = mutableSetOf<java.lang.Character.UnicodeScript>()
        for (ch in s) {
            if (!ch.isLetter()) continue
            val script = try {
                java.lang.Character.UnicodeScript.of(ch.code)
            } catch (_: Exception) { null } ?: continue
            if (script != java.lang.Character.UnicodeScript.COMMON &&
                script != java.lang.Character.UnicodeScript.INHERITED &&
                script != java.lang.Character.UnicodeScript.UNKNOWN
            ) out += script
        }
        return out
    }

    /** True when both titles use letters but share no script at all —
     * the romanised-vs-native-script case, where title comparison can
     * only ever score ~0. */
    private fun noSharedScript(wantTitle: String, c: Candidate): Boolean {
        val w = scriptsOf(cleanTitle(wantTitle))
        val g = scriptsOf(cleanTitle(c.trackName))
        return w.isNotEmpty() && g.isNotEmpty() && w.intersect(g).isEmpty()
    }

    /**
     * Score [c] against the wanted track. -1 = hard reject (duration
     * too far off, or nothing usable). Higher is better.
     */
    fun score(wantTitle: String, wantArtist: String, wantDurationSec: Int, c: Candidate): Int {
        if (!c.hasSynced && !c.hasPlain) return -1
        val durationDiff: Double? =
            if (wantDurationSec > 0 && c.durationSec != null && c.durationSec > 0)
                kotlin.math.abs(c.durationSec - wantDurationSec)
            else null

        // Transliteration fallback: titles in disjoint scripts cannot
        // be compared as text, so require the two signals that survive
        // transliteration — exact artist and near-exact duration.
        if (noSharedScript(wantTitle, c)) {
            if (!exactArtist(wantArtist, c)) return -1
            if (durationDiff == null ||
                durationDiff > TRANSLITERATION_MAX_DURATION_DIFF_SEC
            ) return -1
            var s = (100 - (durationDiff * 4).toInt()) + 30 // duration + exact artist
            if (!c.hasSynced) s -= PLAIN_ONLY_PENALTY
            return s
        }

        var s = 0
        if (durationDiff != null) {
            val gate = if (exactTitle(wantTitle, c) && exactArtist(wantArtist, c))
                EXACT_MATCH_MAX_DURATION_DIFF_SEC
            else MAX_DURATION_DIFF_SEC
            if (durationDiff > gate) return -1
            s += 100 - (durationDiff * 4).toInt()
        } else {
            s += 40 // duration unknown on one side: neutral-ish base
        }
        // A decorated Navidrome title should still match a clean LRCLIB
        // title at full marks, so the title score is the better of the
        // raw and cleaned comparisons.
        val titleScore = maxOf(
            textScore(wantTitle, c.trackName, exactPts = 40, containsPts = 24),
            textScore(cleanTitle(wantTitle), c.trackName, exactPts = 40, containsPts = 24),
        )
        s += titleScore
        s += textScore(wantArtist, c.artistName, exactPts = 30, containsPts = 18)
        if (!c.hasSynced) s -= PLAIN_ONLY_PENALTY
        return s
    }

    /** Index of the best acceptable candidate, or -1 when none qualify. */
    fun pickBest(
        wantTitle: String,
        wantArtist: String,
        wantDurationSec: Int,
        candidates: List<Candidate>,
    ): Int {
        var bestIdx = -1
        var bestScore = MIN_SCORE - 1
        candidates.forEachIndexed { i, c ->
            val sc = score(wantTitle, wantArtist, wantDurationSec, c)
            if (sc > bestScore) {
                bestScore = sc
                bestIdx = i
            }
        }
        return bestIdx
    }
}
