package com.opus.music.data

import android.content.Context
import com.opus.music.network.Song
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** Persisted queue snapshot: enough to restore after process death, paused. */
@Serializable
data class QueueSnapshot(
    val songs: List<Song> = emptyList(),
    val index: Int = 0,
    val positionMs: Long = 0L,
    val savedAtMs: Long = 0L,
    val accountId: String? = null
)

/** Pure queue-snapshot rules, mirrored in the 1.4.5 harness. */
object QueueSnapshotLogic {
    const val MAX_SONGS = 500
    const val MAX_AGE_MS = 30L * 24 * 60 * 60 * 1000

    fun sanitize(s: QueueSnapshot, nowMs: Long, accountId: String?): QueueSnapshot? {
        // Radio streams and blank ids are not restorable library songs.
        val songs = s.songs.filter { it.id.isNotBlank() && !it.id.startsWith("radio:") }
            .take(MAX_SONGS)
        if (songs.isEmpty()) return null
        if (s.savedAtMs > 0 && nowMs - s.savedAtMs > MAX_AGE_MS) return null
        // A queue saved under another account must not leak across accounts.
        if (s.accountId != null && accountId != null && s.accountId != accountId) return null
        val idx = s.index.coerceIn(0, songs.lastIndex)
        val durMs = songs[idx].duration * 1000L
        val pos = when {
            s.positionMs < 0 -> 0L
            durMs > 0 -> s.positionMs.coerceAtMost((durMs - 1000).coerceAtLeast(0))
            else -> s.positionMs
        }
        return s.copy(songs = songs, index = idx, positionMs = pos)
    }
}

class QueueStore(context: Context) {
    private val prefs = context.getSharedPreferences("opus_queue", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }

    fun save(snapshot: QueueSnapshot) {
        try {
            if (snapshot.songs.isEmpty()) { clear(); return }
            prefs.edit()
                .putString(KEY, json.encodeToString(QueueSnapshot.serializer(), snapshot))
                .apply()
        } catch (_: Exception) { }
    }

    fun load(nowMs: Long = System.currentTimeMillis(), accountId: String? = null): QueueSnapshot? {
        return try {
            val raw = prefs.getString(KEY, null) ?: return null
            val snap = json.decodeFromString(QueueSnapshot.serializer(), raw)
            QueueSnapshotLogic.sanitize(snap, nowMs, accountId)
        } catch (_: Exception) { null }
    }

    fun clear() {
        try { prefs.edit().remove(KEY).apply() } catch (_: Exception) { }
    }

    private companion object { const val KEY = "queue_snapshot" }
}
