package com.opus.music.party

import android.content.Context
import android.net.wifi.WifiManager
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.toSong
import com.opus.music.network.Song
import com.opus.music.player.EngineHolder
import com.opus.music.player.PlayerManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.net.ServerSocket

/** Data about one queue entry, as seen by a guest. */
data class GuestQueueEntry(
    val id: String,
    val title: String,
    val artist: String?,
    val votes: Int,
    val votedByMe: Boolean,
    val addedByMe: Boolean,
    /** Display name of whoever added it ("Auto-DJ" for top-ups). */
    val byName: String? = null,
    val autoDj: Boolean = false
)

/** One song that has played during this party (Phase H5). */
data class PlayedEntry(
    val id: String,
    val title: String,
    val artist: String?,
    val byName: String?
)

/**
 * Host-side party state. Singleton: one session at a time.
 * The embedded web server (PartyServer) calls into this from its own
 * threads; all PlayerManager calls are marshalled to the main thread.
 *
 * Phase H (1.4.0): guests are identified by a token (cookie/localStorage,
 * IP fallback) instead of raw IP, so a Wi-Fi blip no longer loses a
 * guest's votes, adds or name. Plus recommendations, Auto-DJ,
 * played-tonight history, join-by-code and reactions.
 */
object PartySession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _active = MutableStateFlow(false)
    val active: StateFlow<Boolean> = _active.asStateFlow()

    private val _url = MutableStateFlow<String?>(null)
    val url: StateFlow<String?> = _url.asStateFlow()

    /** Bumped whenever queue/votes change so the UI refreshes. */
    private val _version = MutableStateFlow(0)
    val version: StateFlow<Int> = _version.asStateFlow()

    val policy = PartyPolicy()
    private var server: PartyServer? = null
    // Accessed from NanoHTTPD server threads as well as the main thread:
    // concurrent collections keep guest actions race-free. Keys are guest
    // TOKENS since 1.4.0 (IP only as a fallback when a client sends none).
    private val guests = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
    private val guestNames = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val addedBy = java.util.concurrent.ConcurrentHashMap<String, String>() // songId -> guest key
    private val searchCache =
        java.util.concurrent.ConcurrentHashMap<String, List<Song>>() // guest key -> last results
    /** Every song the session has seen (searches, suggestions, queue) —
     * lets /api/add resolve ids that didn't come from this guest's search. */
    private val knownSongs = java.util.concurrent.ConcurrentHashMap<String, Song>()
    private val similarCache = java.util.concurrent.ConcurrentHashMap<String, List<Song>>()

    // ---- Phase H state ----
    @Volatile var partyName: String = "Outro Party"
    @Volatile var partyCode: String = ""
        private set
    @Volatile var autoDjEnabled: Boolean = true
    @Volatile var autoDjThreshold: Int = 3
    private val played = java.util.Collections.synchronizedList(mutableListOf<PlayedEntry>())
    private val reactions = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>()
    @Volatile private var reactionSongId: String? = null
    @Volatile var lastReactionAt: Long = 0L
        private set
    @Volatile private var lastPlayedId: String? = null
    private val autoDjBusy = java.util.concurrent.atomic.AtomicBoolean(false)
    @Volatile private var poolCache: List<Song> = emptyList()
    @Volatile private var poolCacheAt: Long = 0L
    private var observerJob: kotlinx.coroutines.Job? = null

    fun guestCount(): Int = guests.size

    fun displayName(key: String): String = when {
        key == AUTODJ_KEY -> "Auto-DJ"
        key == HOST_KEY -> "Host"
        else -> guestNames[key]?.takeIf { it.isNotBlank() } ?: "Guest"
    }

    fun setGuestName(key: String, name: String) {
        val clean = name.trim().take(24)
        if (clean.isNotEmpty()) {
            guestNames[key] = clean
            bump()
        }
    }

    fun wifiIp(ctx: Context): String? {
        return try {
            @Suppress("DEPRECATION")
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            val ip = wm.connectionInfo.ipAddress
            if (ip == 0) null
            else "${ip and 0xff}.${ip shr 8 and 0xff}.${ip shr 16 and 0xff}.${ip shr 24 and 0xff}"
        } catch (_: Exception) { null }
    }

    private fun freePort(): Int {
        return try {
            ServerSocket(0).use { it.localPort }
        } catch (_: Exception) { 8080 }
    }

    /** Start hosting. Returns the guest URL, or null on failure. */
    fun start(ctx: Context, maxAddsPerGuest: Int, votingEnabled: Boolean): String? {
        if (_active.value) return _url.value
        return try {
            val ip = wifiIp(ctx) ?: return null
            val port = freePort()
            policy.maxAddsPerGuest = maxAddsPerGuest.coerceIn(0, 20)
            policy.votingEnabled = votingEnabled
            partyCode = (1000..9999).random().toString()
            played.clear()
            reactions.clear()
            reactionSongId = null
            lastPlayedId = PlayerManager.currentSongId.value
            val srv = PartyServer(port, this)
            srv.start()
            server = srv
            val u = "http://$ip:$port/"
            _url.value = u
            _active.value = true
            startObservers()
            bump()
            u
        } catch (e: Exception) {
            try { server?.stop() } catch (_: Exception) { }
            server = null
            null
        }
    }

    fun stop() {
        // The song playing as the party ends still counts as played.
        recordPlayed(PlayerManager.currentSongId.value)
        observerJob?.cancel()
        observerJob = null
        try { server?.stop() } catch (_: Exception) { }
        server = null
        _active.value = false
        _url.value = null
        guests.clear()
        guestNames.clear()
        addedBy.clear()
        searchCache.clear()
        knownSongs.clear()
        similarCache.clear()
        poolCache = emptyList()
        policy.reset()
        bump()
    }

    private fun bump() { _version.value = _version.value + 1 }

    internal fun noteGuest(key: String) {
        if (guests.size < 200 && guests.add(key)) bump()
    }

    // ---------------- observers: history, reactions reset, Auto-DJ ----------------

    private fun startObservers() {
        observerJob?.cancel()
        observerJob = scope.launch {
            combine(PlayerManager.currentSongId, PlayerManager.queueSongs) { id, q -> id to q }
                .collect { (id, q) ->
                    q.forEach { knownSongs[it.id] = it }
                    if (id != lastPlayedId) {
                        recordPlayed(lastPlayedId)
                        lastPlayedId = id
                        // Reactions belong to the song that earned them.
                        if (reactionSongId != id) {
                            reactions.clear()
                            reactionSongId = id
                        }
                        bump()
                    }
                    maybeAutoDj()
                }
        }
    }

    /** Append [songId] to tonight's history if it played during the party. */
    private fun recordPlayed(songId: String?) {
        if (songId == null || !_active.value) return
        val song = knownSongs[songId]
            ?: PlayerManager.queueSongs.value.firstOrNull { it.id == songId }
            ?: return
        synchronized(played) {
            if (played.lastOrNull()?.id == songId) return
            played.add(
                PlayedEntry(
                    id = song.id,
                    title = song.title,
                    artist = song.artist,
                    byName = addedBy[song.id]?.let { displayName(it) }
                )
            )
        }
    }

    fun playedSnapshot(): List<PlayedEntry> = synchronized(played) { played.toList() }

    // ---------------- reactions (H7) ----------------

    /** @return the new count for [kind] on the current song. */
    fun react(kind: String, guestKey: String): Int {
        if (!_active.value) return 0
        noteGuest(guestKey)
        val k = if (kind == "fire") "fire" else "heart"
        val cur = PlayerManager.currentSongId.value
        if (reactionSongId != cur) {
            reactions.clear()
            reactionSongId = cur
        }
        val n = reactions.getOrPut(k) { java.util.concurrent.atomic.AtomicInteger(0) }
            .incrementAndGet()
        lastReactionAt = System.currentTimeMillis()
        bump()
        return n
    }

    fun reactionCount(kind: String): Int = reactions[kind]?.get() ?: 0

    // ---------------- guest actions (called from server threads) ----------------

    /** @return ok | limit | voted (duplicate became a vote) | notfound | inactive */
    fun addSong(songId: String, guestKey: String): String {
        if (!_active.value) return "inactive"
        noteGuest(guestKey)
        val song: Song = findSong(songId, guestKey) ?: return "notfound"
        // Duplicate merge (H4): an add for an already-queued song becomes
        // the guest's vote for it — no duplicate, no add consumed.
        if (PlayerManager.queueSongs.value.any { it.id == songId }) {
            policy.castVote(songId, guestKey)
            scope.launch { reorderByVotes(); bump() }
            return "voted"
        }
        // Atomic check-and-count so two simultaneous adds can't exceed the limit.
        if (!policy.tryAdd(guestKey)) return "limit"
        addedBy[songId] = guestKey
        knownSongs[songId] = song
        scope.launch {
            try {
                EngineHolder.crossfade?.abortXfade()
                PlayerManager.addToQueue(song, Graph.downloads)
            } catch (_: Exception) { }
            reorderByVotes()
            bump()
        }
        return "ok"
    }

    /** Host-side add (suggestions panel): no limit, badged as Host. */
    fun hostAdd(song: Song) {
        if (!_active.value) return
        if (PlayerManager.queueSongs.value.any { it.id == song.id }) return
        addedBy[song.id] = HOST_KEY
        knownSongs[song.id] = song
        scope.launch {
            try {
                EngineHolder.crossfade?.abortXfade()
                PlayerManager.addToQueue(song, Graph.downloads)
            } catch (_: Exception) { }
            reorderByVotes()
            bump()
        }
    }

    /** Host removes one upcoming entry (incl. Auto-DJ top-ups). */
    fun hostRemove(songId: String) {
        val idx = PlayerManager.queueSongs.value.indexOfFirst { it.id == songId }
        if (idx < 0) return
        scope.launch {
            try { PlayerManager.removeAt(idx) } catch (_: Exception) { }
            bump()
        }
    }

    private fun findSong(songId: String, guestKey: String): Song? {
        // 1) current queue (fast, no network)
        PlayerManager.queueSongs.value.firstOrNull { it.id == songId }?.let { return it }
        // 2) anything the session has seen (suggestions, any guest's search)
        knownSongs[songId]?.let { return it }
        // 3) this guest's recent search results
        searchCache[guestKey]?.firstOrNull { it.id == songId }?.let { return it }
        // 4) any cached search results
        searchCache.values.firstNotNullOfOrNull { list -> list.firstOrNull { it.id == songId } }
            ?.let { return it }
        return null
    }

    /** Toggle a vote. Returns Pair(votedNow, totalVotes). */
    fun vote(songId: String, guestKey: String): Pair<Boolean, Int> {
        if (!_active.value) return false to 0
        noteGuest(guestKey)
        val voted = policy.toggleVote(songId, guestKey)
        scope.launch { reorderByVotes(); bump() }
        return voted to policy.voteCount(songId)
    }

    /** Most-voted songs bubble to play next (host keeps skip control). */
    fun reorderByVotes() {
        if (!policy.votingEnabled || !_active.value) return
        try {
            val songs = PlayerManager.queueSongs.value
            if (songs.size < 2) return
            val curId = PlayerManager.currentSongId.value
            val curIdx = songs.indexOfFirst { it.id == curId }.coerceAtLeast(0)
            val tail = songs.drop(curIdx + 1)
            if (tail.isEmpty()) return
            val ordered = policy.orderByVotes(tail.map { it.id })
            val byId = tail.associateBy { it.id }
            val newTail = ordered.mapNotNull { byId[it] }
            if (newTail.map { it.id } != tail.map { it.id }) {
                PlayerManager.reorderUpcoming(newTail.map { it.id })
            }
        } catch (_: Exception) { }
        bump()
    }

    fun queueFor(guestKey: String): List<GuestQueueEntry> {
        val songs = PlayerManager.queueSongs.value
        val curId = PlayerManager.currentSongId.value
        val curIdx = songs.indexOfFirst { it.id == curId }.coerceAtLeast(0)
        return songs.drop(curIdx + 1).map { s ->
            val by = addedBy[s.id]
            GuestQueueEntry(
                id = s.id,
                title = s.title,
                artist = s.artist,
                votes = policy.voteCount(s.id),
                votedByMe = policy.hasVoted(s.id, guestKey),
                addedByMe = by == guestKey,
                byName = by?.let { displayName(it) },
                autoDj = by == AUTODJ_KEY
            )
        }
    }

    fun nowPlaying(): Song? {
        val id = PlayerManager.currentSongId.value ?: return null
        return PlayerManager.queueSongs.value.firstOrNull { it.id == id }
            ?.also { knownSongs[it.id] = it }
    }

    /** (positionMs, durationMs) for the guest page's progress bar. */
    fun progressMs(): Pair<Long, Long> {
        return try {
            if (com.opus.music.cast.CastManager.isCasting) {
                val np = nowPlaying()
                com.opus.music.cast.CastManager.positionEstimateMs().coerceAtLeast(0) to
                    ((np?.duration ?: 0) * 1000L)
            } else {
                val c = PlayerManager.controller.value
                val pos = try { c?.currentPosition ?: 0L } catch (_: Exception) { 0L }
                val dur = try { c?.duration ?: 0L } catch (_: Exception) { 0L }
                pos.coerceAtLeast(0) to dur.coerceAtLeast(0)
            }
        } catch (_: Exception) { 0L to 0L }
    }

    private val searchSemaphore = java.util.concurrent.Semaphore(2)
    private val searchHits = java.util.concurrent.ConcurrentHashMap<String, MutableList<Long>>()
    fun search(q: String, guestKey: String): List<Song> {
        if (q.isBlank() || q.length > 80) return emptyList()
        // Bound search (S1): max 30/min per guest, max 2 concurrent.
        val now = System.currentTimeMillis()
        val hits = searchHits.getOrPut(guestKey) { java.util.Collections.synchronizedList(mutableListOf()) }
        synchronized(hits) { hits.removeAll { now - it > 60_000 }; if (hits.size >= 30) return emptyList(); hits.add(now) }
        if (!searchSemaphore.tryAcquire()) return emptyList()
        try { return searchInner(q, guestKey) } finally { searchSemaphore.release() }
    }
    private fun searchInner(q: String, guestKey: String): List<Song> {
        return try {
            runBlocking {
                val r = Session.music?.search(q) ?: return@runBlocking emptyList()
                val songs = r.song ?: emptyList()
                val albums = r.album ?: emptyList()
                // Also expand matching albums into their songs (one level).
                val out = songs.toMutableList()
                for (a in albums.take(3)) {
                    try {
                        out.addAll(Session.music?.album(a.id)?.song ?: emptyList())
                    } catch (_: Exception) { }
                    if (out.size >= 30) break
                }
                out.take(30)
            }.also { results ->
                searchCache[guestKey] = results
                results.forEach { if (knownSongs.size < 2000) knownSongs[it.id] = it }
            }
        } catch (_: Exception) { emptyList() }
    }

    // ---------------- recommendations (H1) + Auto-DJ (H2) ----------------

    /**
     * The "Suggested for this party" pool: similar songs to what's
     * playing/queued (cached per song id for the session), more by
     * tonight's artists, the host's starred and most-played starters.
     * Queued and already-played songs are excluded.
     */
    fun recommendations(): List<Song> {
        if (!_active.value) return emptyList()
        val now = System.currentTimeMillis()
        if (poolCache.isNotEmpty() && now - poolCacheAt < 60_000) return poolCache
        return try {
            runBlocking {
                val music = Session.music ?: return@runBlocking emptyList()
                val queue = PlayerManager.queueSongs.value
                val curId = PlayerManager.currentSongId.value
                val curIdx = queue.indexOfFirst { it.id == curId }.coerceAtLeast(0)
                val upcoming = queue.drop(curIdx + 1)
                val playedIds = synchronized(played) { played.map { it.id }.toSet() }
                val exclude = queue.map { it.id }.toSet() + playedIds
                val out = LinkedHashMap<String, Song>()
                fun offer(songs: List<Song>) {
                    for (s in songs) {
                        if (s.id !in exclude && s.id !in out) out[s.id] = s
                        if (out.size >= 16) return
                    }
                }
                // (a) similar to the playing song + recent queue picks
                val seeds = (listOfNotNull(curId) + upcoming.take(3).map { it.id }).distinct()
                for (seed in seeds.take(3)) {
                    val sim = similarCache[seed] ?: try {
                        music.similarSongs(seed, 20)
                    } catch (_: Exception) { emptyList() }
                        .also { similarCache[seed] = it }
                    offer(sim)
                    if (out.size >= 10) break
                }
                // (b) more by artists already in tonight's queue
                val artists = (queue.mapNotNull { it.artist } + synchronized(played) {
                    played.mapNotNull { it.artist }
                }).distinct().take(2)
                for (artist in artists) {
                    try {
                        val r = music.search(artist)
                        offer((r.song ?: emptyList()).filter {
                            it.artist?.equals(artist, ignoreCase = true) == true
                        }.take(5))
                    } catch (_: Exception) { }
                }
                // (c) host's starred + most-played party starters
                try { offer(music.starred().song.shuffled().take(6)) } catch (_: Exception) { }
                try {
                    offer(Graph.stats.topPlayed(8).map { it.meta.toSong() })
                } catch (_: Exception) { }
                out.values.take(12).toList()
            }.also { pool ->
                pool.forEach { knownSongs[it.id] = it }
                poolCache = pool
                poolCacheAt = System.currentTimeMillis()
            }
        } catch (_: Exception) { emptyList() }
    }

    /** Upcoming entries added by real guests (not host, not Auto-DJ). */
    private fun guestUpcomingCount(): Int {
        val songs = PlayerManager.queueSongs.value
        val curId = PlayerManager.currentSongId.value
        val curIdx = songs.indexOfFirst { it.id == curId }.coerceAtLeast(0)
        return songs.drop(curIdx + 1).count {
            val by = addedBy[it.id]
            by != null && by != AUTODJ_KEY && by != HOST_KEY
        }
    }

    private fun upcomingCount(): Int {
        val songs = PlayerManager.queueSongs.value
        val curId = PlayerManager.currentSongId.value
        val curIdx = songs.indexOfFirst { it.id == curId }.coerceAtLeast(0)
        return (songs.size - curIdx - 1).coerceAtLeast(0)
    }

    /**
     * Auto-DJ: when guest picks run below the threshold, top the queue
     * back up to the threshold from the recommendation pool. Auto-DJ
     * entries go through the exact same queue path as guest adds.
     */
    private fun maybeAutoDj() {
        if (!_active.value || !autoDjEnabled) return
        val need = autoDjShortfall(upcomingCount(), guestUpcomingCount(), autoDjThreshold, true)
        if (need <= 0) return
        if (!autoDjBusy.compareAndSet(false, true)) return
        scope.launch {
            try {
                val pool = recommendations()
                val queued = PlayerManager.queueSongs.value.map { it.id }.toSet()
                val picks = pool.filter { it.id !in queued }.take(need)
                for (song in picks) {
                    addedBy[song.id] = AUTODJ_KEY
                    knownSongs[song.id] = song
                    try {
                        EngineHolder.crossfade?.abortXfade()
                        PlayerManager.addToQueue(song, Graph.downloads)
                    } catch (_: Exception) { }
                }
                if (picks.isNotEmpty()) {
                    reorderByVotes()
                    bump()
                }
            } catch (_: Exception) { }
            autoDjBusy.set(false)
        }
    }

    // ---------------- host utilities (H5/H8) ----------------

    /** Remove every upcoming entry, keeping the playing song. */
    fun clearUpcoming() {
        scope.launch {
            try {
                val songs = PlayerManager.queueSongs.value
                val curId = PlayerManager.currentSongId.value
                val curIdx = songs.indexOfFirst { it.id == curId }.coerceAtLeast(0)
                for (i in songs.indices.reversed()) {
                    if (i > curIdx) {
                        try { PlayerManager.removeAt(i) } catch (_: Exception) { }
                    }
                }
            } catch (_: Exception) { }
            bump()
        }
    }

    /** Save tonight (played + still queued) as a server playlist. */
    suspend fun saveAsPlaylist(): Boolean {
        return try {
            val api = Session.client?.api() ?: return false
            val ids = LinkedHashSet<String>()
            synchronized(played) { played.forEach { ids.add(it.id) } }
            PlayerManager.queueSongs.value.forEach { ids.add(it.id) }
            if (ids.isEmpty()) return false
            val name = partyName + " — " +
                java.text.SimpleDateFormat("MMM d", java.util.Locale.US)
                    .format(java.util.Date())
            val res = api.createPlaylist(name, ids.toList())
            res.response.status == "ok"
        } catch (_: Exception) { false }
    }

    const val AUTODJ_KEY = "autodj"
    const val HOST_KEY = "host"
}
