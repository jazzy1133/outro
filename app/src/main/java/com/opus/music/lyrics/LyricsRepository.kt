package com.opus.music.lyrics

import android.content.Context
import com.opus.music.network.Song
import com.opus.music.network.SubsonicApi
import java.io.File
import java.net.URLEncoder
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request

/** One manual-search candidate the user can pick. */
data class LyricsCandidate(
    val title: String,
    val artist: String,
    val album: String?,
    val durationSec: Int,
    val synced: Boolean,
    val plainText: String?,
    val syncedText: String?
)

/** Where synced lyrics came from. */
data class LyricsData(
    val lines: List<LyricLine>,
    val plainText: String?,
    val synced: Boolean,
    val source: String
)

@Serializable
private data class LrclibResult(
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
    val instrumental: Boolean = false
)

@Serializable
private data class LrclibSearchResult(
    val trackName: String? = null,
    val artistName: String? = null,
    val albumName: String? = null,
    val duration: Double? = null,
    val plainLyrics: String? = null,
    val syncedLyrics: String? = null,
    val instrumental: Boolean = false
)

/**
 * Synced lyrics via LRCLIB (free, no key): exact /api/get first, then an
 * /api/search fallback scored by [LrclibMatcher] (the exact lookup 404s
 * on any metadata mismatch — feat. tags, romanised titles, durations off
 * by seconds), falling back to the server's getLyrics (Navidrome:
 * embedded tags + external files).
 *
 * Caching: synced results are cached on disk permanently. Plain and
 * "none" results are cached with a TTL ([PLAIN_TTL_MS]) — before 1.4.0
 * a plain result was cached forever, so a song whose synced lyrics were
 * added to LRCLIB later (or missed by the exact lookup) never retried.
 * In memory, entries are timestamped in a bounded access-order LRU;
 * "none"/plain mem entries expire after [MEM_TTL_MS] so a transient
 * failure (or LRCLIB gaining the song) is retried without an app
 * restart, instead of "none" sticking for the process lifetime.
 */
class LyricsRepository(
    private val context: Context,
    private val api: () -> SubsonicApi?
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()
    private data class MemEntry(val data: LyricsData, val storedAt: Long)

    /** Access-order LRU, capped at [MEM_CAP]. All access synchronised
     * on the map itself (getLyrics runs on IO, possibly concurrently). */
    private val mem = object : LinkedHashMap<String, MemEntry>(16, 0.75f, true) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, MemEntry>?
        ): Boolean = size > MEM_CAP
    }

    private fun memGet(id: String): LyricsData? = synchronized(mem) {
        val entry = mem[id] ?: return null
        val expired = !entry.data.synced &&
            System.currentTimeMillis() - entry.storedAt > MEM_TTL_MS
        if (expired) {
            mem.remove(id)
            null
        } else entry.data
    }

    private fun memPut(id: String, data: LyricsData) {
        synchronized(mem) { mem[id] = MemEntry(data, System.currentTimeMillis()) }
    }

    private fun cacheFile(songId: String): File {
        val dir = File(context.cacheDir, "lyrics").also { it.mkdirs() }
        val safe = songId.replace(Regex("[^A-Za-z0-9_-]"), "_").take(80)
        return File(dir, "$safe.json")
    }

    suspend fun getLyrics(song: Song): LyricsData = withContext(Dispatchers.IO) {
        memGet(song.id)?.let { return@withContext it }
        readDisk(song.id)?.let { memPut(song.id, it); return@withContext it }

        // 1. LRCLIB exact lookup.
        val lrclib = fetchLrclib(song)
        if (lrclib != null) {
            val lines = lrclib.syncedLyrics?.let { LrcParser.parse(it) }.orEmpty()
            if (lines.isNotEmpty()) {
                val data = LyricsData(lines, lrclib.plainLyrics, true, "lrclib")
                store(song.id, data); return@withContext data
            }
        }

        // 2. LRCLIB search fallback: the exact lookup misses whenever the
        // server's metadata differs from LRCLIB's record. Search with the
        // raw and cleaned title/artist and keep the best candidate. A
        // synced search hit wins outright; a plain-only search hit is
        // kept as a fallback but does not beat plain lyrics from the
        // exact lookup (step 3), which is authoritative for this song.
        val searched = searchLrclib(song)
        if (searched != null && searched.synced) {
            store(song.id, searched); return@withContext searched
        }

        // 3. Plain lyrics from the exact lookup (TTL-cached).
        if (lrclib != null && !lrclib.plainLyrics.isNullOrBlank()) {
            val data = LyricsData(emptyList(), lrclib.plainLyrics, false, "lrclib")
            store(song.id, data); return@withContext data
        }

        // 3b. Plain-only best search candidate (TTL-cached via store).
        if (searched != null) {
            store(song.id, searched); return@withContext searched
        }

        // 4. Server getLyrics fallback (plain text).
        try {
            val res = api()?.getLyrics(song.artist, song.title)
            val text = res?.response?.lyrics?.value?.trim()?.takeIf { it.isNotEmpty() }
            if (text != null) {
                val data = if (LrcParser.looksSynced(text))
                    LyricsData(LrcParser.parse(text), null, true, "server")
                else
                    LyricsData(emptyList(), text, false, "server")
                store(song.id, data); return@withContext data
            }
        } catch (_: Exception) { }

        val none = LyricsData(emptyList(), null, false, "none")
        memPut(song.id, none)
        none
    }

    /**
     * /api/search with raw + cleaned title/artist variants; returns the
     * best-scoring candidate as [LyricsData] — synced when one qualifies,
     * otherwise the best plain-only candidate as plain lyrics — or null.
     * At most two HTTP queries per song.
     */
    private fun searchLrclib(song: Song): LyricsData? {
        val title = song.title
        val artist = song.artist ?: ""
        val variants = listOf(
            title to artist,
            LrclibMatcher.cleanTitle(title) to LrclibMatcher.primaryArtist(artist),
        ).distinct()
        var best: LrclibSearchResult? = null
        var bestScore = LrclibMatcher.MIN_SCORE - 1
        for ((qTitle, qArtist) in variants) {
            val results = fetchLrclibSearch(qTitle, qArtist) ?: continue
            val mapped = results.map { r ->
                LrclibMatcher.Candidate(
                    trackName = r.trackName ?: "",
                    artistName = r.artistName ?: "",
                    durationSec = r.duration,
                    hasSynced = !r.syncedLyrics.isNullOrBlank(),
                    hasPlain = !r.plainLyrics.isNullOrBlank(),
                )
            }
            val idx = LrclibMatcher.pickBest(title, artist, song.duration, mapped)
            if (idx >= 0) {
                val sc = LrclibMatcher.score(title, artist, song.duration, mapped[idx])
                if (sc > bestScore) {
                    bestScore = sc
                    best = results[idx]
                }
            }
            // A near-perfect match won't be beaten by another variant.
            if (bestScore >= 160) break
        }
        val chosen = best ?: return null
        val lines = chosen.syncedLyrics?.let { LrcParser.parse(it) }.orEmpty()
        if (lines.isNotEmpty()) {
            return LyricsData(lines, chosen.plainLyrics, true, "lrclib-search")
        }
        // Plain-only best candidate: plain lyrics beat no lyrics. The
        // matcher already penalised plain-only candidates, so reaching
        // here means no synced candidate qualified.
        if (!chosen.plainLyrics.isNullOrBlank()) {
            return LyricsData(emptyList(), chosen.plainLyrics, false, "lrclib-search")
        }
        return null
    }

    private fun fetchLrclibSearch(track: String, artist: String): List<LrclibSearchResult>? {
        return try {
            val q = "track_name=${enc(track)}&artist_name=${enc(artist)}"
            val req = Request.Builder()
                .url("https://lrclib.net/api/search?$q")
                .header("User-Agent", "Outro/1.4 (https://github.com/jazzy1133/outro)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                json.decodeFromString(
                    kotlinx.serialization.builtins.ListSerializer(LrclibSearchResult.serializer()),
                    body,
                )
            }
        } catch (_: Exception) { null }
    }

    private fun fetchLrclib(song: Song): LrclibResult? {
        return try {
            val q = buildString {
                append("artist_name=").append(enc(song.artist ?: ""))
                append("&track_name=").append(enc(song.title))
                append("&album_name=").append(enc(song.album ?: ""))
                if (song.duration > 0) append("&duration=").append(song.duration)
            }
            val req = Request.Builder()
                .url("https://lrclib.net/api/get?$q")
                .header("User-Agent", "Outro/1.4 (https://github.com/jazzy1133/outro)")
                .build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return null
                val body = resp.body?.string() ?: return null
                json.decodeFromString(LrclibResult.serializer(), body)
            }
        } catch (_: Exception) { null }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    @Serializable
    private data class DiskEntry(
        val lines: List<DiskLine> = emptyList(),
        val plainText: String? = null,
        val synced: Boolean = false,
        val source: String = "",
        /** When this entry was stored (epoch ms). 0 = written by a
         * pre-TTL version; non-synced legacy entries count as expired
         * so they are re-fetched once. */
        val storedAt: Long = 0
    )

    @Serializable
    private data class DiskLine(val t: Long, val x: String)

    private fun store(id: String, data: LyricsData) {
        memPut(id, data)
        try {
            val disk = DiskEntry(
                data.lines.map { DiskLine(it.timeMs, it.text) },
                data.plainText, data.synced, data.source,
                storedAt = System.currentTimeMillis()
            )
            cacheFile(id).writeText(json.encodeToString(DiskEntry.serializer(), disk))
        } catch (_: Exception) { }
    }

    private fun readDisk(id: String): LyricsData? {
        return try {
            val f = cacheFile(id)
            if (!f.exists()) return null
            val disk = json.decodeFromString(DiskEntry.serializer(), f.readText())
            if (!disk.synced && disk.source != "manual") {
                // Plain results expire: LRCLIB may gain synced lyrics for
                // the song later, and an exact-lookup miss may be fixed
                // by the search fallback on the next attempt.
                val age = System.currentTimeMillis() - disk.storedAt
                if (disk.storedAt == 0L || age > PLAIN_TTL_MS) {
                    try { f.delete() } catch (_: Exception) { }
                    return null
                }
            }
            LyricsData(disk.lines.map { LyricLine(it.t, it.x) }, disk.plainText, disk.synced, disk.source)
        } catch (_: Exception) { null }
    }

    // ---- Manual search + offset (1.4.5) ----
    private val offsetPrefs by lazy {
        context.getSharedPreferences("opus_lyrics_offsets", Context.MODE_PRIVATE)
    }

    /** Per-song sync offset ms, clamped ±10 s. Positive = lyrics later. */
    fun offsetMs(songId: String): Long = try {
        offsetPrefs.getLong("off_$songId", 0L).coerceIn(-10_000L, 10_000L)
    } catch (_: Exception) { 0L }

    fun setOffsetMs(songId: String, offsetMs: Long) {
        try {
            offsetPrefs.edit()
                .putLong("off_$songId", offsetMs.coerceIn(-10_000L, 10_000L)).apply()
        } catch (_: Exception) { }
    }

    /** Free-text LRCLIB search for the manual picker. */
    suspend fun searchCandidates(title: String, artist: String): List<LyricsCandidate> =
        withContext(Dispatchers.IO) {
            val results = fetchLrclibSearch(title.trim(), artist.trim()).orEmpty()
            results.filter { !it.syncedLyrics.isNullOrBlank() || !it.plainLyrics.isNullOrBlank() }
                .take(20)
                .map { r ->
                    LyricsCandidate(
                        title = r.trackName ?: title,
                        artist = r.artistName ?: artist,
                        album = r.albumName,
                        durationSec = r.duration?.toInt() ?: 0,
                        synced = !r.syncedLyrics.isNullOrBlank(),
                        plainText = r.plainLyrics,
                        syncedText = r.syncedLyrics
                    )
                }
                .sortedByDescending { it.synced }
        }

    /** Store a user-picked candidate as this song's lyrics (manual wins). */
    fun applyManual(songId: String, candidate: LyricsCandidate): LyricsData {
        val lines = candidate.syncedText?.let { LrcParser.parse(it) }.orEmpty()
        val data = if (lines.isNotEmpty())
            LyricsData(lines, candidate.plainText, true, "manual")
        else
            LyricsData(emptyList(), candidate.plainText, false, "manual")
        store(songId, data)
        return data
    }

    /** Forget cached lyrics so the next open re-fetches automatically. */
    fun clearCached(songId: String) {
        synchronized(mem) { mem.remove(songId) }
        try { cacheFile(songId).delete() } catch (_: Exception) { }
    }

    companion object {
        /** How long a plain (unsynced) lyrics result stays cached on disk: 7 days. */
        const val PLAIN_TTL_MS = 7L * 24 * 60 * 60 * 1000

        /** How long a "none"/plain result stays in memory before the
         * next request retries the network: 30 minutes. (Synced mem
         * entries do not expire; the disk copy is permanent anyway.
         * A plain result re-read from disk after mem expiry is still
         * bounded by [PLAIN_TTL_MS] on disk.) */
        const val MEM_TTL_MS = 30L * 60 * 1000

        /** Max in-memory entries (access-order LRU). */
        const val MEM_CAP = 100
    }
}
