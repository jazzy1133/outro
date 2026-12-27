package com.opus.music.data

import android.content.Context
import android.net.Uri
import com.opus.music.network.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

@Serializable
data class DownloadInfo(
    val id: String,
    val title: String,
    val artist: String? = null,
    val album: String? = null,
    val coverArt: String? = null,
    val duration: Int = 0,
    val fileName: String = "",
    /** True only for auto-download-on-play. Pre-1.4.3 entries default false = manual, never cap-evicted. */
    val auto: Boolean = false,
    /** Keep-downloaded pin: never cap-evicted (album/playlist/favorites). */
    val pinned: Boolean = false,
    val downloadedAt: Long = 0L,
    val sizeBytes: Long = 0L
)

/**
 * Simple offline store: audio files in app-private storage + a JSON index.
 *
 * Integrity/concurrency rules (audit F3):
 * - Downloads land in `<id>.part` first, are size-verified against the
 *   response content length when the server sends one, and only then
 *   renamed to the final filename. A failed/interrupted download deletes
 *   its `.part`, so a truncated file can never masquerade as a download.
 *   Stale `.part` files (left by a process death) are swept in [list].
 * - A per-id [Mutex] serialises concurrent downloads of the same song
 *   (menu + NowPlaying + auto-download-on-play); the second caller
 *   early-returns the existing [DownloadInfo] instead of re-downloading.
 * - The index is cached in memory after a single load; [localUri],
 *   [info] and [isDownloaded] never re-read/re-parse it from disk.
 *   Index writes are atomic (tmp file + rename). A corrupt index is
 *   renamed aside (`downloads.json.bad-<ts>`) and rebuilt by scanning
 *   the offline files, instead of being silently treated as empty and
 *   then overwritten — which used to orphan every download.
 */
class DownloadRepository(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http = OkHttpClient()

    /** Guards [cachedIndex] and index persistence. Held only for short
     * in-memory/file operations, never across network IO. */
    private val indexLock = Any()

    /** In-memory index, loaded from disk exactly once (null = not yet). */
    @Volatile
    private var cachedIndex: MutableMap<String, DownloadInfo>? = null

    /** One mutex per song id ever downloaded this process. Entries are
     * deliberately not evicted: removing one while another coroutine is
     * queued on it would let a second mutex for the same id be created
     * and break mutual exclusion. The map stays tiny (one small object
     * per downloaded song). */
    private val downloadLocks = ConcurrentHashMap<String, Mutex>()

    private val _activeDownloads = MutableStateFlow<Set<String>>(emptySet())

    /** Ids with a download currently in flight, for UI in-progress state. */
    val activeDownloads: StateFlow<Set<String>> = _activeDownloads.asStateFlow()
    private val _downloadProgress = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** Download fraction 0..1 per song id (1.4.8-test download ring);
     * absent when the server gave no content length. */
    val downloadProgress: StateFlow<Map<String, Float>> = _downloadProgress.asStateFlow()
    private val _downloadedIds = MutableStateFlow<Set<String>>(emptySet())
    /** Downloaded ids as state (R3): rows collect once, no per-row produceState. */
    val downloadedIds: StateFlow<Set<String>> = _downloadedIds.asStateFlow()
    private val downloadSemaphore = kotlinx.coroutines.sync.Semaphore(3)
    @Volatile private var artIdsCache: MutableSet<String>? = null
    private fun artDir(): File = File(dir(), "art").apply { mkdirs() }
    private fun artFile(coverArtId: String): File =
        File(artDir(), DownloadPolicy.safeId(coverArtId) + ".jpg")
    private fun artIds(): MutableSet<String> {
        artIdsCache?.let { return it }
        return synchronized(indexLock) {
            artIdsCache ?: run {
                val set = mutableSetOf<String>()
                try {
                    artDir().listFiles()?.forEach { f ->
                        if (f.isFile && f.name.endsWith(".jpg") && f.length() > 0)
                            set.add(f.name.removeSuffix(".jpg"))
                    }
                } catch (_: Exception) { }
                set.also { artIdsCache = it }
            }
        }
    }
    /** Local cached cover-art file for offline display, or null. */
    fun cachedArtFile(coverArtId: String?): File? {
        if (coverArtId.isNullOrBlank()) return null
        val key = DownloadPolicy.safeId(coverArtId)
        if (key !in artIds()) return null
        val f = artFile(coverArtId)
        return if (f.exists() && f.length() > 0) f else null
    }
    /** Best-effort cover-art cache fill (called after a song download). */
    fun cacheArt(coverArtId: String?, artUrl: String?) {
        if (coverArtId.isNullOrBlank() || artUrl.isNullOrBlank()) return
        if (cachedArtFile(coverArtId) != null) return
        try {
            val req = Request.Builder().url(artUrl).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return
                val bytes = resp.body?.bytes() ?: return
                if (bytes.size < 100 || bytes.size > 2_000_000) return
                val head = bytes.take(16).toByteArray().decodeToString()
                if (head.trimStart().startsWith("<") || head.trimStart().startsWith("{")) return
                val tmp = File(artDir(), DownloadPolicy.safeId(coverArtId) + ".tmp")
                tmp.writeBytes(bytes)
                val target = artFile(coverArtId)
                if (target.exists()) target.delete()
                if (tmp.renameTo(target)) {
                    synchronized(indexLock) { artIds().add(DownloadPolicy.safeId(coverArtId)) }
                } else tmp.delete()
            }
        } catch (_: Exception) { }
    }
    private fun publishIds() { try { _downloadedIds.value = synchronized(indexLock){ index().keys.toSet() } } catch (_: Exception) {} }

    private fun dir(): File = File(context.filesDir, "offline").apply { mkdirs() }
    private fun indexFile(): File = File(dir(), "downloads.json")

    /**
     * The cached index, loading it from disk on first use. The returned
     * map is the live cache: callers must hold [indexLock] while touching
     * it (all internal callers do).
     */
    private fun index(): MutableMap<String, DownloadInfo> {
        cachedIndex?.let { return it }
        return synchronized(indexLock) {
            cachedIndex ?: loadIndexFromDisk().also { cachedIndex = it; _downloadedIds.value = it.keys.toSet() }
        }
    }

    /** First load only; caller holds [indexLock]. */
    private fun loadIndexFromDisk(): MutableMap<String, DownloadInfo> {
        val f = indexFile()
        if (!f.exists()) {
            // No index but audio files present (index lost/deleted):
            // recover them rather than pretending nothing is downloaded.
            val rebuilt = rebuildIndexFromFiles()
            if (rebuilt.isNotEmpty()) writeIndexLocked(rebuilt)
            return rebuilt
        }
        return try {
            json.decodeFromString(
                MapSerializer(String.serializer(), DownloadInfo.serializer()),
                f.readText()
            ).toMutableMap()
        } catch (e: Exception) {
            // Corrupt index: keep it for forensics, rebuild from the
            // files on disk, and persist the rebuilt index. Returning
            // empty here (the old behaviour) meant the next write wiped
            // every download's entry while the files stayed orphaned.
            try {
                f.renameTo(File(dir(), "downloads.json.bad-${System.currentTimeMillis()}"))
            } catch (_: Exception) { }
            val rebuilt = rebuildIndexFromFiles()
            writeIndexLocked(rebuilt)
            rebuilt
        }
    }

    /** Index rebuilt by scanning offline audio files. Metadata beyond
     * the id is unrecoverable from a filename, so title falls back to
     * the id. Caller holds [indexLock]. */
    private fun rebuildIndexFromFiles(): MutableMap<String, DownloadInfo> {
        val out = mutableMapOf<String, DownloadInfo>()
        val files = try { dir().listFiles() } catch (_: Exception) { null } ?: return out
        for (file in files) {
            if (!file.isFile) continue
            val name = file.name
            if (name.startsWith("downloads.json") || name.endsWith(".part")) continue
            val id = name.substringBeforeLast('.', name)
            if (id.isBlank()) continue
            out[id] = DownloadInfo(id = id, title = id, fileName = name)
        }
        return out
    }

    /** Atomic index write: tmp file + rename, so a crash mid-write
     * leaves the previous index intact. Caller holds [indexLock]. */
    private fun writeIndexLocked(map: Map<String, DownloadInfo>) {
        val target = indexFile()
        val tmp = File(dir(), "downloads.json.tmp")
        tmp.writeText(
            json.encodeToString(MapSerializer(String.serializer(), DownloadInfo.serializer()), map)
        )
        if (!tmp.renameTo(target)) {
            // Same-directory rename should not fail; if it does (odd FS),
            // fall back to replacing the target explicitly.
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.delete()
                throw IllegalStateException("Could not persist downloads index")
            }
        }
    }

    suspend fun list(): List<DownloadInfo> = withContext(Dispatchers.IO) {
        sweepStaleParts()
        synchronized(indexLock) {
            index().values.sortedBy { it.title.lowercase() }
        }
    }

    /** Delete `.part` files not belonging to a download in flight
     * (leftovers from a process death mid-download). */
    private fun sweepStaleParts() {
        val files = try { dir().listFiles() } catch (_: Exception) { null } ?: return
        for (file in files) {
            if (!file.isFile || !file.name.endsWith(".part")) continue
            val id = file.name.removeSuffix(".part")
            // Live check (not a snapshot): an id is added to
            // activeDownloads before its .part is created, so any .part
            // visible in the listing above is already marked active.
            if (id !in _activeDownloads.value && _activeDownloads.value.none { DownloadPolicy.safeId(it) == id }) {
                try { file.delete() } catch (_: Exception) { }
            }
        }
    }

    suspend fun isDownloaded(id: String): Boolean {
        val info = synchronized(indexLock) { index()[id] } ?: return false
        return File(dir(), info.fileName).exists()
    }

    /** Local file URI if this song is downloaded, else null. Reads the
     * in-memory index only (after the one-time first load). */
    fun localUri(id: String): Uri? {
        val info = synchronized(indexLock) { index()[id] } ?: return null
        val f = File(dir(), info.fileName)
        return if (f.exists()) Uri.fromFile(f) else null
    }

    fun info(id: String): DownloadInfo? = synchronized(indexLock) { index()[id] }

    private fun fileNameFor(song: Song): String = DownloadPolicy.fileName(song.id, song.suffix)

    suspend fun download(song: Song, streamUrl: String, auto: Boolean = false, capBytes: Long = -1L, pinned: Boolean = false): DownloadInfo {
        downloadSemaphore.acquire()
        try { return downloadLocked(song, streamUrl, auto, capBytes, pinned) } finally { downloadSemaphore.release() }
    }
    private suspend fun downloadLocked(song: Song, streamUrl: String, auto: Boolean, capBytes: Long, pinned: Boolean = false): DownloadInfo {
        // Serialise per song: concurrent callers queue here, and all
        // but the first early-return the finished download below.
        val lock = downloadLocks.putIfAbsent(song.id, Mutex()) ?: downloadLocks.getValue(song.id)
        return lock.withLock {
            synchronized(indexLock) { index()[song.id] }?.let { existing ->
                if (File(dir(), existing.fileName).exists()) {
                    // Already downloaded: a pin request still applies.
                    if (pinned && !existing.pinned) setPinnedLocked(setOf(song.id), true)
                    cacheArtFor(song)
                    return@withLock synchronized(indexLock) { index()[song.id] } ?: existing
                }
            }
            _activeDownloads.update { it + song.id }
            try {
                withContext(Dispatchers.IO) { downloadToFile(song, streamUrl, auto, capBytes, pinned) }
            } finally {
                _activeDownloads.update { it - song.id }
                _downloadProgress.update { it - song.id }
            }
        }
    }

    /** Network + file work for [download]; runs under the per-id lock. */
    private fun cacheArtFor(song: Song) {
        try {
            val url = com.opus.music.Session.client?.coverArtUrl(song.coverArt, 384)
            cacheArt(song.coverArt, url)
        } catch (_: Exception) { }
    }
    private fun downloadToFile(song: Song, streamUrl: String, auto: Boolean = false, capBytes: Long = -1L, pinned: Boolean = false): DownloadInfo {
        val finalName = fileNameFor(song)
        val part = File(dir(), "${DownloadPolicy.safeId(song.id)}.part")
        val out = File(dir(), finalName)
        // Canonical path must stay inside offline/ (S4 traversal).
        require(out.canonicalPath.startsWith(dir().canonicalPath + File.separator)) { "Invalid download path" }
        try {
            val req = Request.Builder().url(streamUrl).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw Exception("Download failed: HTTP ${resp.code}")
                val body = resp.body ?: throw Exception("Empty download")
                val expected = body.contentLength()
                // Free-space + cap pre-checks (S2).
                val free = try { android.os.StatFs(dir().absolutePath).availableBytes } catch (_: Exception) { Long.MAX_VALUE }
                if (expected > 0 && free < expected + 5_000_000L) throw Exception("Not enough free space to download")
                if (free < 20_000_000L) throw Exception("Not enough free space to download")
                if (auto && capBytes > 0 && expected > capBytes) throw Exception("Song is larger than your auto-download limit")
                body.byteStream().use { input ->
                    part.outputStream().use { output ->
                        // Buffered copy publishing progress for the
                        // download ring; throttled to whole percents
                        // so the flow doesn't churn per chunk.
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        var lastPct = -1
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            if (expected > 0) {
                                val pct = (done * 100 / expected).toInt()
                                if (pct != lastPct) {
                                    lastPct = pct
                                    _downloadProgress.update {
                                        it + (song.id to (done.toFloat() / expected).coerceIn(0f, 1f))
                                    }
                                }
                            }
                        }
                    }
                }
                val header = try { part.inputStream().use { it.readNBytes(64) } } catch (_: Exception) { ByteArray(0) }
                val err = DownloadPolicy.validate(resp.header("Content-Type"), part.length(), expected, header)
                if (err != null) throw Exception(err)
            }
            if (out.exists()) out.delete()
            if (!part.renameTo(out)) throw Exception("Could not finish download")
        } catch (e: Throwable) {
            try { part.delete() } catch (_: Exception) { }
            throw e
        }
        val info = DownloadInfo(
            id = song.id, title = song.title, artist = song.artist, album = song.album,
            coverArt = song.coverArt, duration = song.duration, fileName = finalName,
            auto = auto, pinned = pinned,
            downloadedAt = System.currentTimeMillis(), sizeBytes = out.length()
        )
        synchronized(indexLock) {
            val idx = index(); val prev = idx[song.id]
            idx[song.id] = info
            try { writeIndexLocked(idx) } catch (e: Exception) {
                if (prev == null) idx.remove(song.id) else idx[song.id] = prev
                try { out.delete() } catch (_: Exception) {}
                throw e
            }
        }
        publishIds()
        cacheArtFor(song)
        if (auto && capBytes > 0) enforceCap(capBytes, keepId = song.id)
        return info
    }

    /** Evict oldest auto-downloads until under cap. Manual never touched. */
    fun enforceCap(capBytes: Long, keepId: String? = null) {
        if (capBytes <= 0) return
        val entries = synchronized(indexLock) {
            index().values.map { info ->
                val sz = if (info.sizeBytes > 0) info.sizeBytes else File(dir(), info.fileName).length()
                DownloadPolicy.CapEntry(info.id, sz, info.downloadedAt, info.auto, info.pinned)
            }
        }
        for (id in DownloadPolicy.evictions(entries, capBytes, keepId)) {
            try {
                synchronized(indexLock) {
                    val idx = index(); idx[id]?.let { File(dir(), it.fileName).delete() }; idx.remove(id); writeIndexLocked(idx)
                }
            } catch (_: Exception) {}
        }
        publishIds()
    }
    fun autoBytes(): Long = synchronized(indexLock) {
        index().values.filter { it.auto }.sumOf { if (it.sizeBytes > 0) it.sizeBytes else File(dir(), it.fileName).length() }
    }

    suspend fun delete(id: String) {
        // Take the per-id lock so a delete cannot race an in-flight
        // download of the same song (which would resurrect the entry).
        val lock = downloadLocks.putIfAbsent(id, Mutex()) ?: downloadLocks.getValue(id)
        lock.withLock {
            withContext(Dispatchers.IO) {
                synchronized(indexLock) {
                    val idx = index()
                    idx[id]?.let { File(dir(), it.fileName).delete() }
                    File(dir(), "${DownloadPolicy.safeId(id)}.part").delete()
                    idx.remove(id)
                    writeIndexLocked(idx)
                }
                publishIds()
            }
        }
    }

    private fun setPinnedLocked(ids: Set<String>, pinned: Boolean) {
        synchronized(indexLock) {
            val idx = index(); var changed = false
            for (id in ids) {
                val cur = idx[id] ?: continue
                if (cur.pinned != pinned) { idx[id] = cur.copy(pinned = pinned); changed = true }
            }
            if (changed) writeIndexLocked(idx)
        }
    }
    /** Pin/unpin already-downloaded songs. Unpin never deletes files. */
    fun setPinned(ids: Set<String>, pinned: Boolean) {
        try { setPinnedLocked(ids, pinned) } catch (_: Exception) { }
    }
    fun pinnedIds(): Set<String> = synchronized(indexLock) {
        index().values.filter { it.pinned }.map { it.id }.toSet()
    }
    /** Delete every download + cached art (Settings clear, confirmed). */
    suspend fun clearAll() {
        withContext(Dispatchers.IO) {
            synchronized(indexLock) {
                val idx = index()
                for (info in idx.values) {
                    try { File(dir(), info.fileName).delete() } catch (_: Exception) { }
                }
                idx.clear()
                try { writeIndexLocked(idx) } catch (_: Exception) { }
                try { artDir().listFiles()?.forEach { it.delete() } } catch (_: Exception) { }
                artIdsCache = mutableSetOf()
                try {
                    dir().listFiles()?.filter { it.name.endsWith(".part") }
                        ?.forEach { it.delete() }
                } catch (_: Exception) { }
            }
            publishIds()
        }
    }
    suspend fun totalBytes(): Long = withContext(Dispatchers.IO) {
        dir().walkTopDown()
            .filter {
                it.isFile &&
                    !it.name.startsWith("downloads.json") &&
                    !it.name.endsWith(".part")
            }
            .sumOf { it.length() }
    }
}
