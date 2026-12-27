package com.opus.music.data

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex

/**
 * Offline write-back queue (Phase F3). Scrobbles and star/unstar used
 * to be fire-and-forget: offline, they were silently dropped. Now a
 * failed call lands here (SharedPreferences JSON, same storage style
 * as the rest of the app) and is flushed, in order, when the server is
 * reachable again.
 *
 * The state machine is a pure class ([Outbox]) so the merge rules are
 * JVM-testable: stars are latest-wins per song; scrobbles append
 * (capped); a flush stops at the first failure and keeps the rest.
 */
@Serializable
data class PendingScrobble(val id: String, val elapsedMs: Long, val atMs: Long)

@Serializable
data class PendingStar(val id: String, val starred: Boolean)

@Serializable
data class OutboxState(
    val scrobbles: List<PendingScrobble> = emptyList(),
    val stars: List<PendingStar> = emptyList()
)

class Outbox(state: OutboxState = OutboxState()) {
    var state: OutboxState = state
        private set

    val isEmpty: Boolean get() = state.scrobbles.isEmpty() && state.stars.isEmpty()

    fun enqueueScrobble(id: String, elapsedMs: Long, atMs: Long) {
        val next = state.scrobbles + PendingScrobble(id, elapsedMs, atMs)
        state = state.copy(scrobbles = next.takeLast(MAX_SCROBBLES))
    }

    /** Latest star intent for a song wins (star then unstar offline =
     * just the unstar). */
    fun enqueueStar(id: String, starred: Boolean) {
        val next = state.stars.filterNot { it.id == id } + PendingStar(id, starred)
        state = state.copy(stars = next)
    }

    fun dropScrobble(op: PendingScrobble) {
        state = state.copy(scrobbles = state.scrobbles - op)
    }

    fun dropStar(op: PendingStar) {
        state = state.copy(stars = state.stars - op)
    }

    companion object {
        const val MAX_SCROBBLES = 200
    }
}

class WriteBackQueue(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("opus_outbox", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    /** Single lock around every load-modify-save. Enqueues used to
     * mutate+save outside the lock while flush saved its stale snapshot
     * at the end, so an op enqueued during a flush was overwritten and
     * lost. Network IO in [flush] happens outside this lock; only the
     * snapshot and the final merge hold it. */
    private val lock = Any()

    /** One flush at a time; overlapping triggers (connectivity callback,
     * resume, post-scrobble) collapse instead of double-delivering. */
    private val flushMutex = Mutex()

    /** Caller must hold [lock]. */
    private fun loadLocked(): Outbox {
        val raw = try { prefs.getString(KEY, null) } catch (_: Exception) { null }
        val st = if (raw.isNullOrBlank()) OutboxState()
        else try { json.decodeFromString<OutboxState>(raw) } catch (_: Exception) { OutboxState() }
        return Outbox(st)
    }

    /** Caller must hold [lock]. */
    private fun saveLocked(outbox: Outbox) {
        try {
            prefs.edit()
                .putString(KEY, json.encodeToString(OutboxState.serializer(), outbox.state))
                .apply()
        } catch (_: Exception) { }
    }

    /** [startedAtEpochMs] is the wall-clock epoch ms playback started (S6).
     * Subsonic scrobble time= is epoch ms; previously elapsed was sent (1970). */
    fun enqueueScrobble(id: String, startedAtEpochMs: Long) {
        synchronized(lock) {
            val ob = loadLocked()
            ob.enqueueScrobble(id, startedAtEpochMs, startedAtEpochMs)
            saveLocked(ob)
        }
    }
    fun clearAll() { synchronized(lock) { saveLocked(Outbox()) } }

    fun enqueueStar(id: String, starred: Boolean) {
        synchronized(lock) {
            val ob = loadLocked()
            ob.enqueueStar(id, starred)
            saveLocked(ob)
        }
    }

    fun pendingCount(): Int = synchronized(lock) {
        val st = loadLocked().state
        st.scrobbles.size + st.stars.size
    }

    /**
     * Try to deliver everything, oldest first; stop at the first
     * failure and keep the remainder queued. Returns how many ops were
     * delivered (0 if a flush is already running).
     *
     * The queue is snapshotted under [lock], delivered without holding
     * it (so enqueues never block on network), then merged back under
     * [lock]: the current persisted state is re-loaded and only the
     * ops actually delivered are removed from it. Anything enqueued
     * while the flush ran therefore survives. A delivered star is only
     * removed if the queued entry still matches it exactly — if the
     * user toggled the star again mid-flush, the newer intent stays
     * queued for the next flush.
     */
    suspend fun flush(music: MusicRepository): Int {
        if (!flushMutex.tryLock()) return 0
        try {
            val snapshot = synchronized(lock) { loadLocked().state }
            if (snapshot.stars.isEmpty() && snapshot.scrobbles.isEmpty()) return 0
            val deliveredStars = mutableListOf<PendingStar>()
            val deliveredScrobbles = mutableListOf<PendingScrobble>()
            try {
                // Stars first (cheap, user-visible), then scrobbles in order.
                for (op in snapshot.stars) {
                    if (op.starred) music.star(op.id) else music.unstar(op.id)
                    deliveredStars += op
                }
                for (op in snapshot.scrobbles) {
                    // Epoch ms start time; legacy ops stored elapsed in
                    // elapsedMs and epoch in atMs, so prefer plausible atMs.
                    val ts = if (op.atMs > 1_000_000_000_000L) op.atMs else op.elapsedMs
                    music.scrobble(op.id, ts)
                    deliveredScrobbles += op
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {
                // Stop at first failure; merge below keeps the rest.
            }
            if (deliveredStars.isNotEmpty() || deliveredScrobbles.isNotEmpty()) {
                synchronized(lock) {
                    val current = loadLocked()
                    deliveredStars.forEach { op ->
                        if (current.state.stars.contains(op)) current.dropStar(op)
                    }
                    deliveredScrobbles.forEach { op -> current.dropScrobble(op) }
                    saveLocked(current)
                }
            }
            return deliveredStars.size + deliveredScrobbles.size
        } finally {
            flushMutex.unlock()
        }
    }

    private companion object {
        const val KEY = "outbox_json"
    }
}
