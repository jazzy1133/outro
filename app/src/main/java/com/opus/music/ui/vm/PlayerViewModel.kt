package com.opus.music.ui.vm

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.Player
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.SongMeta
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@androidx.compose.runtime.Immutable
data class QueueEntry(
    val id: String,
    val title: String,
    val artist: String?,
    val artwork: Uri?
)

@androidx.compose.runtime.Immutable
data class PlayerUiState(
    val connected: Boolean = false,
    val isPlaying: Boolean = false,
    val songId: String? = null,
    val title: String = "",
    val artist: String = "",
    val album: String = "",
    val artworkUrl: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val shuffle: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val queue: List<QueueEntry> = emptyList(),
    val currentIndex: Int = -1,
    val currentSong: Song? = null
)

@androidx.compose.runtime.Immutable
data class PlaybackPosition(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L
)

class PlayerViewModel : ViewModel() {
    private var cachedQueueSongs: List<Song>? = null
    private var cachedQueue: List<QueueEntry> = emptyList()
    private var cachedLocalKey: String = ""
    private var cachedLocalQueue: List<QueueEntry> = emptyList()
    private val ticker = flow {
        while (true) {
            emit(Unit)
            val active = PlayerManager.isPlaying.value ||
                com.opus.music.cast.CastManager.playback.value?.isPlaying == true
            delay(if (active) 400 else 2000)
        }
    }

    // The 400 ms ticker only drives the progress position. Everything else
    // (queue list, artwork, metadata) is referentially stable across ticks
    // thanks to distinctUntilChanged, so Compose skips recomposing the heavy
    // parts of the player 2.5x/second — this is what keeps the swipe-down
    // collapse gesture at full frame rate.
    private val staticState: StateFlow<PlayerUiState> = combine(
        PlayerManager.controller,
        PlayerManager.isPlaying,
        PlayerManager.currentSongId,
        PlayerManager.queueSongs,
        com.opus.music.cast.CastManager.playback
    ) { controller, playing, songId, songs, castPb ->
        if (controller == null) return@combine PlayerUiState()
        if (castPb != null) {
            // Casting: the SPEAKER is the playback — show its song,
            // its queue position and its play state, not the paused
            // local player's (which made the controls look dead).
            val client = Session.client
            fun artUri(cover: String?, size: Int) = try {
                client?.coverArtUrl(cover, size)?.let { android.net.Uri.parse(it) }
            } catch (_: Exception) {
                null
            }
            return@combine PlayerUiState(
                connected = true,
                isPlaying = castPb.isPlaying,
                songId = castPb.song.id,
                title = castPb.song.title,
                artist = castPb.song.artist.orEmpty(),
                album = castPb.song.album.orEmpty(),
                artworkUrl = artUri(castPb.song.coverArt, 1024)?.toString(),
                shuffle = controller.shuffleModeEnabled,
                repeatMode = controller.repeatMode,
                queue = if (cachedQueueSongs === songs) cachedQueue else songs.map { s ->
                    QueueEntry(s.id, s.title, s.artist, artUri(s.coverArt, 256))
                }.also { cachedQueueSongs = songs; cachedQueue = it },
                currentIndex = castPb.index,
                currentSong = castPb.song
            )
        }
        val meta = controller.currentMediaItem?.mediaMetadata
        val song = songs.firstOrNull { it.id == songId }
        PlayerUiState(
            connected = true,
            isPlaying = playing,
            songId = songId,
            title = meta?.title?.toString().orEmpty(),
            artist = meta?.artist?.toString().orEmpty(),
            album = meta?.albumTitle?.toString().orEmpty(),
            artworkUrl = meta?.artworkUri?.toString(),
            shuffle = controller.shuffleModeEnabled,
            repeatMode = controller.repeatMode,
            queue = run {
                val key = "${controller.mediaItemCount}:${songs.size}:${songs.firstOrNull()?.id}:${songs.lastOrNull()?.id}:${System.identityHashCode(songs)}"
                if (key == cachedLocalKey) cachedLocalQueue else (0 until controller.mediaItemCount).map { i ->
                    val mi = controller.getMediaItemAt(i)
                    QueueEntry(mi.mediaId, mi.mediaMetadata.title?.toString().orEmpty(),
                        mi.mediaMetadata.artist?.toString(), mi.mediaMetadata.artworkUri)
                }.also { cachedLocalKey = key; cachedLocalQueue = it }
            },
            currentIndex = controller.currentMediaItemIndex,
            currentSong = song
        )
    }.distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, PlayerUiState())

    /**
     * Static player state (Phase C4 position isolation): everything
     * EXCEPT the moving position. The whole player used to recompose
     * every 400 ms tick because position rode in this state; now only
     * the leaf composables that actually show time (seekbar, time
     * labels, lyrics, mini-player progress) collect [playbackPosition].
     * positionMs/durationMs in PlayerUiState stay at their defaults.
     */
    val uiState: StateFlow<PlayerUiState> = staticState

    /** The 400 ms position ticker, isolated into its own flow. */
    val playbackPosition: StateFlow<PlaybackPosition> =
        combine(staticState, ticker) { s, _ ->
            val castPb = com.opus.music.cast.CastManager.playback.value
            if (castPb != null && s.connected) {
                PlaybackPosition(
                    positionMs = com.opus.music.cast.CastManager.positionEstimateMs()
                        .coerceAtLeast(0),
                    durationMs = (castPb.song.duration * 1000L).coerceAtLeast(0)
                )
            } else {
                val controller = PlayerManager.controller.value
                if (controller == null || !s.connected) PlaybackPosition()
                else PlaybackPosition(
                    positionMs = controller.currentPosition.coerceAtLeast(0),
                    durationMs = controller.duration.takeIf { it != C.TIME_UNSET }
                        ?.coerceAtLeast(0) ?: 0L
                )
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), PlaybackPosition())

    init {
        // Drain any write-backs left over from a previous offline
        // session (Phase F3).
        viewModelScope.launch {
            try {
                val music = Session.music ?: return@launch
                Graph.writeBack.flush(music)
            } catch (_: Exception) { }
        }
        // Scrobble tracks listened for more than 30s when they change.
        viewModelScope.launch {
            var lastId: String? = null
            var startedAt = 0L
            // Effective song: cast playback wins while casting, else local.
            // One stream, so a track counts once even when cast starts
            // mid-song (same id, no transition).
            val effectiveIds = kotlinx.coroutines.flow.combine(
                PlayerManager.currentSongId,
                com.opus.music.cast.CastManager.playback
            ) { localId, castPb -> castPb?.song?.id ?: localId }
                .distinctUntilChanged()
            effectiveIds.collect { id ->
                val now = System.currentTimeMillis()
                val prev = lastId
                if (prev != null && prev != id && now - startedAt > 30_000) {
                    val elapsed = now - startedAt
                    try {
                        val scrobbleOn = try { Graph.settings.isScrobbleEnabled() } catch (_: Exception) { true }
                        val music = Session.music
                        if (scrobbleOn && music != null) {
                            music.scrobble(prev, startedAt) // epoch ms start (S6), not elapsed
                            // A reachable server drains the write-back
                            // outbox too (Phase F3).
                            try { Graph.writeBack.flush(music) } catch (_: Exception) { }
                        }
                    } catch (_: Exception) {
                        // Offline: queue the scrobble instead of
                        // dropping it forever (Phase F3).
                        try { Graph.writeBack.enqueueScrobble(prev, startedAt) }
                        catch (_: Exception) { }
                    }
                    // Local play count for Smart Offline Mix (independent of scrobble toggle).
                    try {
                        val s = PlayerManager.queueSongs.value.firstOrNull { it.id == prev }
                            ?: com.opus.music.cast.CastManager.playback.value?.song
                                ?.takeIf { it.id == prev }
                        if (s != null) {
                            Graph.stats.recordPlay(
                                SongMeta(
                                    id = s.id, title = s.title, artist = s.artist,
                                    album = s.album, coverArt = s.coverArt,
                                    duration = s.duration, suffix = s.suffix
                                )
                            )
                        }
                    } catch (_: Exception) { }
                }
                lastId = id
                startedAt = now
            }
        }
    }

    /**
     * Star/unstar the current song. The heart only flips when the write
     * reached the server OR was queued in the write-back outbox; if
     * neither worked, [onError] fires and the heart stays truthful.
     */
    fun toggleFavorite(onDone: (Boolean) -> Unit, onError: (String) -> Unit = {}) {
        val song = uiState.value.currentSong ?: return
        PlayerManager.toggleFavorite(song, onDone, onError)
    }
}
