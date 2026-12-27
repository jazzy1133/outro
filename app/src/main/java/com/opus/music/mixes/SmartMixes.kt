package com.opus.music.mixes

import com.opus.music.data.MixCandidate
import com.opus.music.data.SongMeta
import kotlin.math.min
import kotlin.random.Random

/**
 * Pure smart-mix builders over local listening stats.
 * Unit-testable on the JVM; UI-agnostic.
 */
object SmartMixes {

    /** "Heavy Rotation": most-played songs, most-played first. */
    fun heavyRotation(candidates: List<MixCandidate>, limit: Int): List<SongMeta> =
        candidates.sortedWith(
            compareByDescending<MixCandidate> { it.playCount }
                .thenBy { it.meta.title.lowercase() }
        ).take(limit.coerceAtLeast(0)).map { it.meta }

    /**
     * "Forgotten Favorites": starred songs the user barely plays anymore.
     * Starred songs with the LOWEST play counts come first.
     */
    fun forgottenFavorites(
        candidates: List<MixCandidate>,
        starredIds: Set<String>,
        limit: Int
    ): List<SongMeta> =
        candidates
            .filter { it.meta.id in starredIds }
            .sortedWith(
                compareBy<MixCandidate> { it.playCount }
                    .thenBy { it.meta.title.lowercase() }
            )
            .take(limit.coerceAtLeast(0))
            .map { it.meta }

    /**
     * "Daily Mix": a deterministic-per-day shuffle weighted toward favorites.
     * Starred songs are 3x more likely to be picked. Same seed (day) -> same mix.
     */
    fun dailyMix(
        candidates: List<MixCandidate>,
        starredIds: Set<String>,
        limit: Int,
        seed: Long = System.currentTimeMillis() / 86_400_000L
    ): List<SongMeta> {
        if (candidates.isEmpty() || limit <= 0) return emptyList()
        val rng = Random(seed)
        // Weighted pool: starred entries appear 3x.
        val pool = ArrayList<MixCandidate>(candidates.size * 2)
        for (c in candidates) {
            pool.add(c)
            if (c.meta.id in starredIds) { pool.add(c); pool.add(c) }
            repeat(min(c.playCount, 5)) { pool.add(c) }
            // Ratings weight the mix: 5 stars is much likelier than 1.
            repeat(c.rating.coerceIn(0, 5)) { pool.add(c) }
        }
        val picked = LinkedHashSet<String>()
        val out = ArrayList<SongMeta>(limit)
        var guard = 0
        while (out.size < limit && guard++ < pool.size * 4) {
            val c = pool[rng.nextInt(pool.size)]
            if (picked.add(c.meta.id)) out.add(c.meta)
        }
        return out
    }

    // ---- 1.4.5 preset smart playlists (no rule builder) ----

    private fun distinctById(list: List<MixCandidate>): List<MixCandidate> {
        val seen = HashSet<String>(); val out = ArrayList<MixCandidate>()
        for (c in list) if (seen.add(c.meta.id)) out.add(c)
        return out
    }

    /**
     * "Loved, left behind": starred songs not played in [days] days
     * (never played counts). Oldest last-play first.
     */
    fun lovedNotPlayed(
        candidates: List<MixCandidate>, starredIds: Set<String>,
        limit: Int, nowMs: Long, days: Int = 45
    ): List<SongMeta> {
        val cutoff = nowMs - days.coerceAtLeast(1) * 86_400_000L
        return distinctById(candidates)
            .filter { it.meta.id in starredIds && it.lastPlayedMs < cutoff }
            .sortedWith(compareBy<MixCandidate> { it.lastPlayedMs }
                .thenBy { it.playCount }.thenBy { it.meta.title.lowercase() })
            .take(limit.coerceAtLeast(0)).map { it.meta }
    }

    /** "New favorites": starred within [days] days, newest star first. */
    fun newFavorites(
        candidates: List<MixCandidate>, limit: Int, nowMs: Long, days: Int = 30
    ): List<SongMeta> {
        val cutoff = nowMs - days.coerceAtLeast(1) * 86_400_000L
        return distinctById(candidates)
            .filter { it.starredAtMs >= cutoff && it.starredAtMs > 0 }
            .sortedWith(compareByDescending<MixCandidate> { it.starredAtMs }
                .thenBy { it.meta.title.lowercase() })
            .take(limit.coerceAtLeast(0)).map { it.meta }
    }

    /** "On repeat": played recently AND often — recent plays weighted by count. */
    fun onRepeat(candidates: List<MixCandidate>, limit: Int, nowMs: Long): List<SongMeta> {
        val cutoff = nowMs - 30L * 86_400_000L
        return distinctById(candidates)
            .filter { it.lastPlayedMs >= cutoff && it.playCount >= 2 }
            .sortedWith(compareByDescending<MixCandidate> { it.playCount }
                .thenByDescending { it.lastPlayedMs }
                .thenBy { it.meta.title.lowercase() })
            .take(limit.coerceAtLeast(0)).map { it.meta }
    }

    /** "Deep cuts": played once or twice, not starred — rediscovery. */
    fun deepCuts(
        candidates: List<MixCandidate>, starredIds: Set<String>, limit: Int, seed: Long
    ): List<SongMeta> {
        val pool = distinctById(candidates)
            .filter { it.meta.id !in starredIds && it.playCount in 1..2 }
            .sortedBy { it.meta.id }
        if (pool.isEmpty() || limit <= 0) return emptyList()
        return pool.shuffled(Random(seed)).take(limit).map { it.meta }
    }

    /**
     * "On this day": songs played on this calendar day in earlier
     * months/years. Pure: history is (meta, playedAtMs) pairs.
     */
    fun onThisDay(
        history: List<Pair<SongMeta, Long>>, limit: Int, nowMs: Long
    ): List<SongMeta> {
        if (limit <= 0) return emptyList()
        val now = java.util.Calendar.getInstance().apply { timeInMillis = nowMs }
        val month = now.get(java.util.Calendar.MONTH)
        val day = now.get(java.util.Calendar.DAY_OF_MONTH)
        val todayStart = now.apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0)
            set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val seen = HashSet<String>()
        val out = ArrayList<SongMeta>()
        for ((meta, at) in history.sortedByDescending { it.second }) {
            if (at >= todayStart) continue
            val cal = java.util.Calendar.getInstance().apply { timeInMillis = at }
            if (cal.get(java.util.Calendar.MONTH) == month &&
                cal.get(java.util.Calendar.DAY_OF_MONTH) == day &&
                seen.add(meta.id)
            ) {
                out.add(meta)
                if (out.size >= limit) break
            }
        }
        return out
    }

    /** Parse a Subsonic starred timestamp (ISO-8601) to epoch ms; 0 if unknown. */
    fun parseStarredAt(raw: String?): Long {
        if (raw.isNullOrBlank()) return 0L
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd HH:mm:ss"
        )
        for (pat in patterns) {
            try {
                val fmt = java.text.SimpleDateFormat(pat, java.util.Locale.US)
                fmt.timeZone = java.util.TimeZone.getTimeZone("UTC")
                return fmt.parse(raw.trim())?.time ?: continue
            } catch (_: Exception) { }
        }
        return 0L
    }
}
