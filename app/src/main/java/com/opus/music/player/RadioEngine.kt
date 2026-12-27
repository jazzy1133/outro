package com.opus.music.player

import com.opus.music.Session
import com.opus.music.data.toSong
import com.opus.music.network.Song

/**
 * Song/artist radio + keep-playing-similar source. Similar-songs needs
 * server similarity data (Navidrome + Last.fm); when that is empty the
 * radio still works from genre, then same-artist search, then random —
 * never a dead button.
 */
object RadioEngine {

    /** Pure pick: dedupe, drop excluded/seed, cap. Mirrored in harness. */
    fun pick(candidates: List<Song>, excludeIds: Set<String>, limit: Int): List<Song> {
        val seen = HashSet(excludeIds)
        val out = ArrayList<Song>()
        for (s in candidates) {
            if (s.id.isBlank() || s.id.startsWith("radio:")) continue
            if (seen.add(s.id)) out.add(s)
            if (out.size >= limit.coerceAtLeast(0)) break
        }
        return out
    }

    suspend fun similarTo(seed: Song, excludeIds: Set<String>, limit: Int = 20): List<Song> {
        val music = Session.music ?: return emptyList()
        val exclude = excludeIds + seed.id
        try {
            // Sonic similarity when the server offers it; editorial
            // similar-songs otherwise. Either way the fallbacks below
            // guarantee the radio is never empty.
            val similar = if (music.hasSonicSimilarity()) {
                try { music.sonicSimilar(seed.id, 50) }
                catch (_: Exception) { music.similarSongs(seed.id, 50) }
            } else music.similarSongs(seed.id, 50)
            val picked = pick(similar, exclude, limit)
            if (picked.size >= minOf(5, limit)) return picked
            // Top up from genre/artist below, keeping similar first.
            val extra = ArrayList<Song>()
            seed.genre?.takeIf { it.isNotBlank() }?.let { g ->
                try { extra += music.songsByGenre(g, 50).shuffled() } catch (_: Exception) { }
            }
            seed.artist?.takeIf { it.isNotBlank() }?.let { a ->
                try {
                    extra += music.search(a).song
                        .filter { it.artist.equals(a, ignoreCase = true) }
                        .shuffled()
                } catch (_: Exception) { }
            }
            if (picked.isEmpty() && extra.isEmpty()) {
                try { extra += music.randomSongs(50) } catch (_: Exception) { }
            }
            return pick(picked + extra, exclude, limit)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            return try { pick(music.randomSongs(50), exclude, limit) }
            catch (_: Exception) { emptyList() }
        }
    }

    /** Radio queue: seed first, then similar. */
    suspend fun radioQueue(seed: Song, limit: Int = 30): List<Song> =
        listOf(seed) + similarTo(seed, setOf(seed.id), limit)

    /** Artist radio: same-artist songs shuffled (autoplay mode). */
    suspend fun artistRadio(seed: Song, excludeIds: Set<String>, limit: Int = 20): List<Song> {
        val music = Session.music ?: return emptyList()
        val artist = seed.artist?.takeIf { it.isNotBlank() } ?: return similarTo(seed, excludeIds, limit)
        return try {
            val mine = music.search(artist).song
                .filter { it.artist.equals(artist, ignoreCase = true) }.shuffled()
            val picked = pick(mine, excludeIds + seed.id, limit)
            if (picked.size >= minOf(5, limit)) picked
            else pick(picked + similarTo(seed, excludeIds + picked.map { it.id }, limit), excludeIds + seed.id, limit)
        } catch (_: Exception) { similarTo(seed, excludeIds, limit) }
    }

    /** Library radio: random songs (autoplay mode). */
    suspend fun libraryRadio(excludeIds: Set<String>, limit: Int = 20): List<Song> {
        val music = Session.music ?: return emptyList()
        return try { pick(music.randomSongs(50).shuffled(), excludeIds, limit) }
        catch (_: Exception) { emptyList() }
    }

    /**
     * Home stations: endless-feeling one-tap queues from existing
     * endpoints + local stats. Every station falls back to random
     * songs rather than playing nothing.
     */
    suspend fun station(kind: String): List<Song> {
        val music = Session.music ?: return emptyList()
        val songs = try {
            when (kind) {
                "loved" -> music.starred().song.shuffled()
                "heavy" -> com.opus.music.Graph.stats.topPlayed(50)
                    .map { it.meta.toSong() }.shuffled()
                "deep" -> com.opus.music.Graph.stats.allCandidates()
                    .filter { it.playCount in 1..2 }
                    .map { it.meta.toSong() }.shuffled()
                "time" -> music.randomSongs(100)
                    .sortedWith(compareBy<Song> { it.year ?: 9999 }.thenBy { it.title.lowercase() })
                "album" -> {
                    val albums = music.albumList("random", 1)
                    val first = albums.firstOrNull()
                    if (first == null) emptyList() else music.album(first.id).song
                }
                else -> music.randomSongs(50).shuffled() // library
            }
        } catch (_: Exception) { emptyList() }
        val picked = pick(songs, emptySet(), 50)
        if (picked.isNotEmpty()) return picked
        return try { pick(music.randomSongs(50), emptySet(), 50) }
        catch (_: Exception) { emptyList() }
    }
}
