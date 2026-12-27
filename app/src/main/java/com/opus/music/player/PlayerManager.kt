package com.opus.music.player

import android.content.ComponentName
import android.content.Context
import androidx.core.net.toUri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.MoreExecutors
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.DownloadRepository
import com.opus.music.network.Song
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * App-wide playback controller. Binds to [PlayerService] once and exposes
 * simple queue operations to the UI layer.
 */
object PlayerManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private val _controller = MutableStateFlow<MediaController?>(null)
    val controller: StateFlow<MediaController?> = _controller.asStateFlow()

    private val _currentSongId = MutableStateFlow<String?>(null)
    val currentSongId: StateFlow<String?> = _currentSongId.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    /** True while the local player is buffering (spinner on play buttons). */
    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    /** Playback errors for the UI to surface as a snackbar (F5). */
    private val _playerErrors =
        kotlinx.coroutines.flow.MutableSharedFlow<String>(extraBufferCapacity = 4)
    val playerErrors: kotlinx.coroutines.flow.SharedFlow<String> = _playerErrors

    /** Full Song objects for the current queue (for artwork ids, download, star...). */
    private val _queueSongs = MutableStateFlow<List<Song>>(emptyList())

    /** End index (exclusive) of the play-next segment after current. */
    private val _playNextEnd = MutableStateFlow(0)
    val playNextEnd: StateFlow<Int> = _playNextEnd.asStateFlow()
    val queueSongs: StateFlow<List<Song>> = _queueSongs.asStateFlow()

    /** Current playback speed. 1x normally; audiobooks restore their saved speed. */
    private val _playbackSpeed = MutableStateFlow(1f)
    val playbackSpeed: StateFlow<Float> = _playbackSpeed.asStateFlow()

    private var bound = false

    // Auto-download-on-play: pending sustained-play check + in-flight dedupe.
    private var autoDownloadJob: kotlinx.coroutines.Job? = null
    private val autoDownloadInFlight = java.util.Collections.synchronizedSet(mutableSetOf<String>())
    // S2: downloads run in their own supervisor scope, decoupled from the
    // 5s trigger job — pause/skip/buffering must NOT cancel them.
    private val downloadScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val autoDownloadJobs = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.Job>()
    // S5 stream-error recovery snapshot
    @Volatile private var errorIndex: Int = -1
    @Volatile private var errorPosMs: Long = 0L
    @Volatile private var errorRetries: Int = 0
    @Volatile private var needsReprepare: Boolean = false

    // Last known-good audiobook position. onMediaItemTransition fires after
    // the player has already moved to the new item, so a live
    // currentPosition read there belongs to the wrong track; the poller
    // below snapshots it every 10 s while an audiobook plays.
    private var lastAudiobookSongId: String? = null
    private var lastAudiobookPosMs: Long = 0L
    private var positionPoller: kotlinx.coroutines.Job? = null

    fun connect(context: Context) {
        if (bound) return
        bound = true
        positionPoller?.cancel()
        positionPoller = scope.launch {
            while (true) {
                kotlinx.coroutines.delay(10_000L)
                try {
                    if (_queueSongs.value.isNotEmpty()) persistQueueNow()
                    val song = currentSong()
                    if (song != null && _isPlaying.value && song.duration > 600 &&
                        !com.opus.music.audiobook.AudiobookManager.isAudiobook(song)
                    ) {
                        val pos = _controller.value?.currentPosition ?: 0L
                        if (pos > 30_000) Graph.settings.setLongTrackPosition(song.id, pos)
                    }
                    if (song != null && _isPlaying.value &&
                        com.opus.music.audiobook.AudiobookManager.isAudiobook(song)
                    ) {
                        lastAudiobookSongId = song.id
                        lastAudiobookPosMs = _controller.value?.currentPosition ?: 0L
                    }
                } catch (_: Exception) { }
            }
        }
        try {
            val token = SessionToken(context, ComponentName(context, PlayerService::class.java))
            val future = MediaController.Builder(context, token).buildAsync()
            future.addListener({
                try {
                    val c = future.get()
                    _controller.value = c
                    c.addListener(object : Player.Listener {
                        override fun onIsPlayingChanged(playing: Boolean) {
                            _isPlaying.value = playing
                            if (playing) { errorRetries = 0; needsReprepare = false }
                            // Audio session id is 0 until audio actually flows;
                            // retry the EQ attach whenever playback starts.
                            if (playing) {
                                applyEqSettings()
                                scheduleAutoDownload()
                                schedulePrecache()
                                maybeExtendQueue()
                            } else {
                                autoDownloadJob?.cancel()
                            }
                        }
                        override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                            val oldId = _currentSongId.value
                            _currentSongId.value = item?.mediaId
                            handleAudiobookTransition(oldId, item?.mediaId)
                            schedulePersist()
                            maybeExtendQueue()
                            schedulePrecache()
                            if (_isPlaying.value) scheduleAutoDownload()
                            else autoDownloadJob?.cancel()
                        }
                        override fun onPlaybackStateChanged(state: Int) {
                            _isBuffering.value = state == Player.STATE_BUFFERING
                            // A finished audiobook shouldn't auto-resume next time.
                            if (state == Player.STATE_ENDED) {
                                val song = currentSong()
                                if (song != null) {
                                    try {
                                        if (song.duration > 600) Graph.settings.setLongTrackPosition(song.id, 0)
                                        if (com.opus.music.audiobook.AudiobookManager.isAudiobook(song)) {
                                            scope.launch(Dispatchers.IO) {
                                                Graph.audiobooks.clearResumePosition(song.id)
                                            }
                                        }
                                    } catch (_: Exception) { }
                                }
                            }
                        }
                        override fun onPlayerError(
                            error: androidx.media3.common.PlaybackException
                        ) {
                            _isBuffering.value = false
                            needsReprepare = true
                            try {
                                errorIndex = c.currentMediaItemIndex
                                errorPosMs = c.currentPosition.coerceAtLeast(0)
                            } catch (_: Exception) {}
                            val network = error.errorCode in setOf(
                                androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                                androidx.media3.common.PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                                androidx.media3.common.PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
                                androidx.media3.common.PlaybackException.ERROR_CODE_TIMEOUT
                            )
                            if (network && errorRetries < 3) {
                                errorRetries++
                                _playerErrors.tryEmit("Connection lost — retrying…")
                                scope.launch {
                                    kotlinx.coroutines.delay(2000L * errorRetries)
                                    if (needsReprepare) retryPlayback()
                                }
                            } else {
                                _playerErrors.tryEmit("Playback error — tap play to retry")
                            }
                        }
                    })
                    _isPlaying.value = c.isPlaying
                    _isBuffering.value = c.playbackState == Player.STATE_BUFFERING
                    _currentSongId.value = c.currentMediaItem?.mediaId
                    applyEqSettings()
                    pendingRestore?.let { snap ->
                        pendingRestore = null
                        if (c.mediaItemCount == 0 && _queueSongs.value.isEmpty()) {
                            applyRestore(snap)
                        }
                    }
                } catch (e: Exception) {
                    bound = false
                }
            }, MoreExecutors.directExecutor())
        } catch (e: Exception) {
            bound = false
        }
    }

    /** Public builder used by the crossfade engine (uses the shared download repo). */
    fun mediaItemFor(song: Song): MediaItem {
        val downloads = try { Graph.downloads } catch (_: Exception) { null }
        return if (downloads != null) mediaItemFor(song, downloads)
        else {
            // Fallback: stream URL only.
            val client = Session.client
            val bitrate = try { Graph.settings.getStreamBitrate() } catch (_: Exception) { 0 }
            val uri = client?.streamUrl(song.id, bitrate) ?: ""
            MediaItem.Builder().setMediaId(song.id).setUri(uri).build()
        }
    }

    private fun mediaItemFor(song: Song, downloads: DownloadRepository): MediaItem {
        val client = Session.client
        val local = downloads.localUri(song.id)
        val bitrate = try { Graph.settings.getStreamBitrate() } catch (_: Exception) { 0 }
        val uri = local?.toString()
            ?: client?.streamUrl(song.id, bitrate)
            ?: ""
        val art = client?.coverArtUrl(song.coverArt, if (try { Graph.settings.isArtworkHighQuality() } catch (_: Exception) { true }) 1024 else 768)?.toUri()
        val metadata = MediaMetadata.Builder()
            .setTitle(song.title)
            .setArtist(song.artist)
            .setAlbumTitle(song.album)
            .setArtworkUri(art)
            .build()
        return MediaItem.Builder()
            .setMediaId(song.id)
            .setUri(uri)
            .setMediaMetadata(metadata)
            .build()
    }

    fun playSongs(songs: List<Song>, index: Int, downloads: DownloadRepository) {
        playSongs(songs, index, downloads, startPositionMs = 0L)
    }

    /** Play a queue, optionally starting [index] at [startPositionMs]. */
    fun playSongs(
        songs: List<Song>,
        index: Int,
        downloads: DownloadRepository,
        startPositionMs: Long
    ) {
        if (songs.isEmpty()) return
        _playNextEnd.value = 0
        if (com.opus.music.cast.CastManager.isCasting) {
            // A new selection while casting goes to the SPEAKER. The
            // local player stays paused and untouched — before this,
            // picking a song mid-cast played it on the phone while the
            // speaker kept the first cast track.
            _queueSongs.value = songs
            val device = com.opus.music.cast.CastManager.castingDevice ?: return
            com.opus.music.cast.CastManager.castTo(
                device, songs, index.coerceIn(songs.indices)
            )
            schedulePersist()
            return
        }
        val c = _controller.value ?: return
        EngineHolder.crossfade?.abortXfade()
        val items = songs.map { mediaItemFor(it, downloads) }
        _queueSongs.value = songs
        prefetchArtwork(songs, index)
        val startSong = songs.getOrNull(index.coerceIn(songs.indices))
        val resumeMs = if (startPositionMs == 0L && startSong != null &&
            startSong.duration > 600 &&
            !com.opus.music.audiobook.AudiobookManager.isAudiobook(startSong)
        ) {
            val saved = try { Graph.settings.getLongTrackPosition(startSong.id) } catch (_: Exception) { 0L }
            if (saved > 30_000 && saved < startSong.duration * 1000L - 30_000) saved else 0L
        } else startPositionMs
        scope.launch(Dispatchers.Main) {
            c.setMediaItems(items, index.coerceIn(items.indices), resumeMs)
            c.prepare()
            c.play()
            schedulePersist()
        }
    }

    private fun prefetchArtwork(songs: List<Song>, index: Int) {
        try {
            val ctx = Graph.appContext ?: return
            val client = Session.client ?: return
            val loader = coil.Coil.imageLoader(ctx)
            for (i in listOf(index, index + 1)) {
                val s = songs.getOrNull(i) ?: continue
                val cover = s.coverArt ?: continue
                for (bucket in listOf(256, 1024)) {
                    val url = client.coverArtUrl(cover, bucket) ?: continue
                    loader.enqueue(coil.request.ImageRequest.Builder(ctx).data(url)
                        .memoryCacheKey("art-$cover-$bucket").diskCacheKey("art-$cover-$bucket").build())
                }
            }
        } catch (_: Exception) {}
    }
    fun playSingle(song: Song, downloads: DownloadRepository) =
        playSongs(listOf(song), 0, downloads)

    /** Play a raw stream URL (internet radio). Shows [title]/[artist] as metadata. */
    fun playUrl(url: String, title: String, artist: String? = null) {
        if (url.isBlank()) return
        if (com.opus.music.cast.CastManager.isCasting) {
            // Radio while casting: hand the direct URL to the speaker
            // (CastManager.streamUrlFor unwraps the "radio:" id).
            _queueSongs.value = emptyList()
            val device = com.opus.music.cast.CastManager.castingDevice ?: return
            val radioSong = Song(id = "radio:$url", title = title, artist = artist)
            com.opus.music.cast.CastManager.castTo(device, listOf(radioSong), 0)
            return
        }
        val c = _controller.value ?: return
        EngineHolder.crossfade?.abortXfade()
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .build()
        val item = MediaItem.Builder()
            .setMediaId("radio:$url")
            .setUri(url)
            .setMediaMetadata(metadata)
            .build()
        _queueSongs.value = emptyList()
        try { queueStore()?.clear() } catch (_: Exception) { }
        scope.launch(Dispatchers.Main) {
            c.setMediaItem(item)
            c.prepare()
            c.play()
        }
    }

    private fun queueIndexOfCurrent(): Int {
        val idx = try { _controller.value?.currentMediaItemIndex ?: -1 } catch (_: Exception) { -1 }
        if (idx in _queueSongs.value.indices) return idx
        val id = _currentSongId.value ?: return -1
        return _queueSongs.value.indexOfFirst { it.id == id }
    }

    /** Current queue position, or -1. Used when handing the queue to a speaker. */
    fun queueIndex(): Int = queueIndexOfCurrent()

    /** Insert right after the currently playing song. */
    fun playNext(song: Song, downloads: DownloadRepository) {
        if (com.opus.music.cast.CastManager.isCasting) {
            // Queue-only edit while casting; the speaker's queue follows.
            val cur = com.opus.music.cast.CastManager.playback.value?.index ?: -1
            val at = maxOf(cur + 1, _playNextEnd.value).coerceIn(0, _queueSongs.value.size)
            val list = _queueSongs.value.toMutableList()
            list.add(at, song)
            _playNextEnd.value = at + 1
            _queueSongs.value = list
            schedulePersist()
            com.opus.music.cast.CastManager.updateQueue(list)
            return
        }
        val c = _controller.value ?: return
        val item = mediaItemFor(song, downloads)
        EngineHolder.crossfade?.abortXfade()
        scope.launch(Dispatchers.Main) {
            if (c.mediaItemCount == 0) {
                _queueSongs.value = listOf(song)
                schedulePersist()
                c.setMediaItem(item)
                c.prepare()
                c.play()
            } else {
                val at = maxOf(queueIndexOfCurrent() + 1, _playNextEnd.value)
                    .coerceIn(0, _queueSongs.value.size)
                val list = _queueSongs.value.toMutableList()
                list.add(at, song)
                _queueSongs.value = list
                _playNextEnd.value = at + 1
                schedulePersist()
                c.addMediaItem(at, item)
            }
        }
    }

    /** Append to the current queue, or start playing if the queue is empty. */
    fun addToQueue(song: Song, downloads: DownloadRepository) {
        if (com.opus.music.cast.CastManager.isCasting) {
            val list = _queueSongs.value + song
            _queueSongs.value = list
            schedulePersist()
            com.opus.music.cast.CastManager.updateQueue(list)
            return
        }
        val c = _controller.value ?: return
        val item = mediaItemFor(song, downloads)
        EngineHolder.crossfade?.abortXfade()
        scope.launch(Dispatchers.Main) {
            if (c.mediaItemCount == 0) {
                _queueSongs.value = listOf(song)
                schedulePersist()
                c.setMediaItem(item)
                c.prepare()
                c.play()
            } else {
                _queueSongs.value = _queueSongs.value + song
                schedulePersist()
                c.addMediaItem(item)
            }
        }
    }

    /** Re-prepare after a stream error, resuming at the snapshot (S5). */
    fun retryPlayback() {
        val c = _controller.value ?: return
        scope.launch(Dispatchers.Main) {
            try {
                if (errorIndex in 0 until c.mediaItemCount) c.seekTo(errorIndex, errorPosMs)
                c.prepare(); c.play(); needsReprepare = false
            } catch (_: Exception) {}
        }
    }
    fun onReconnect() { if (needsReprepare) retryPlayback() }
    /** Account switch/logout teardown (S3 safe subset). */
    fun clearQueueAndStop() {
        autoDownloadJob?.cancel()
        autoDownloadJobs.values.forEach { it.cancel() }; autoDownloadJobs.clear(); autoDownloadInFlight.clear()
        setSleepTimer(null)
        pendingRestore = null
        try { queueStore()?.clear() } catch (_: Exception) { }
        _queueSongs.value = emptyList(); _currentSongId.value = null; _playNextEnd.value = 0
        scope.launch(Dispatchers.Main) {
            try { _controller.value?.pause(); _controller.value?.clearMediaItems() } catch (_: Exception) {}
        }
    }
    fun togglePlayPause() {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.togglePlayPause()
            return
        }
        val c = _controller.value ?: return
        if (!c.isPlaying && (needsReprepare || c.playbackState == Player.STATE_IDLE) && c.mediaItemCount > 0) {
            retryPlayback(); return
        }
        // Soft fades (Phase D2): pause/resume ramp through the engine —
        // the single owner of player volume — instead of hard-cutting.
        val eng = EngineHolder.crossfade
        if (eng != null) {
            if (c.isPlaying) eng.fadeOutAndPause() else eng.playWithFade()
            return
        }
        if (c.isPlaying) c.pause() else c.play()
    }

    fun pause() {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.pause()
            return
        }
        pauseLocal()
    }

    /** Pause local playback even while casting (used by CastManager). */
    fun pauseLocal() {
        try {
            persistQueueNow()
            saveAudiobookResume()
            _controller.value?.pause()
        } catch (_: Exception) {}
    }

    fun next() {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.next()
            return
        }
        if (EngineHolder.crossfade?.next() == true) return
        val c = _controller.value ?: return
        val eng = EngineHolder.crossfade
        if (eng != null && eng.isMainPlaying()) {
            eng.softSkip { c.seekToNextMediaItem() }
        } else {
            c.seekToNextMediaItem()
        }
    }

    fun previous() {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.previous()
            return
        }
        if (EngineHolder.crossfade?.previous() == true) return
        val c = _controller.value ?: return
        val eng = EngineHolder.crossfade
        if (eng != null && eng.isMainPlaying()) {
            eng.softSkip { c.seekToPreviousMediaItem() }
        } else {
            c.seekToPreviousMediaItem()
        }
    }

    fun skipTo(index: Int) {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.skipTo(index)
            return
        }
        if (EngineHolder.crossfade?.skipTo(index) == true) return
        val c = _controller.value ?: return
        if (index !in 0 until c.mediaItemCount) return
        val eng = EngineHolder.crossfade
        if (eng != null && eng.isMainPlaying()) {
            eng.softSkip {
                c.seekTo(index, 0L)
                c.play()
            }
        } else {
            c.seekTo(index, 0L)
            c.play()
        }
    }
    fun seekTo(ms: Long) {
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.seekTo(ms)
            return
        }
        val c = _controller.value
        if (c != null) {
            // Soft fade dip around the seek (Phase D2) while playing.
            val eng = EngineHolder.crossfade
            if (eng != null && eng.isMainPlaying()) {
                eng.seekDip { c.seekTo(ms.coerceAtLeast(0)) }
            } else {
                c.seekTo(ms.coerceAtLeast(0))
            }
        } else {
            // Controller not (re)bound yet: drive the session player
            // directly rather than silently dropping the seek (the
            // widget controls already use this path).
            try { EngineHolder.exoPlayer?.seekTo(ms.coerceAtLeast(0)) } catch (_: Exception) {}
        }
    }

    fun seekForward() {
        if (com.opus.music.cast.CastManager.isCasting) {
            val cm = com.opus.music.cast.CastManager
            cm.seekTo(cm.positionEstimateMs() + 10_000)
            return
        }
        _controller.value?.let {
            val dur = it.duration
            val target = it.currentPosition + 10_000
            // duration is C.TIME_UNSET (negative) until the stream is
            // prepared; clamping against coerceAtLeast(0) then would
            // slam every +10s seek back to 0.
            it.seekTo(if (dur > 0) target.coerceAtMost(dur) else target)
        }
    }

    fun seekBack() {
        if (com.opus.music.cast.CastManager.isCasting) {
            val cm = com.opus.music.cast.CastManager
            cm.seekTo((cm.positionEstimateMs() - 10_000).coerceAtLeast(0))
            return
        }
        _controller.value?.let { it.seekTo((it.currentPosition - 10_000).coerceAtLeast(0)) }
    }

    /** Local repeat mode (Player.REPEAT_MODE_*); read by CastManager at track end. */
    fun repeatMode(): Int =
        try { _controller.value?.repeatMode } catch (_: Exception) { null }
            ?: Player.REPEAT_MODE_OFF

    // ---- Audiobook mode ----

    private fun currentSong(): Song? {
        val id = _currentSongId.value ?: return null
        return _queueSongs.value.firstOrNull { it.id == id }
    }

    /**
     * Auto-download-on-play: after 5 s of sustained actual playback of the
     * current song, save it for offline listening (Settings toggle, default
     * on). Queued/pre-cached/crossfade-next tracks never trigger this — only
     * the item that is still current and playing when the delay elapses.
     * Rapid skip-through and pausing before 5 s cancel the pending check.
     * Failures are silent; the next play retries naturally.
     */
    private fun scheduleAutoDownload() {
        autoDownloadJob?.cancel()
        val songId = _currentSongId.value ?: return
        // Trigger job only: cancelling this (pause/skip/buffer) never
        // cancels a download already handed to downloadScope (S2).
        autoDownloadJob = scope.launch {
            kotlinx.coroutines.delay(5_000L)
            try {
                if (!_isPlaying.value || _currentSongId.value != songId) return@launch
                if (!Graph.settings.isAutoDownloadPlayedEnabled()) return@launch
                val song = currentSong() ?: return@launch
                if (com.opus.music.audiobook.AudiobookManager.isAudiobook(song)) return@launch
                if (Graph.downloads.localUri(song.id) != null) return@launch
                if (Graph.settings.isAutoDownloadWifiOnly() && !isUnmetered()) return@launch
                if (!autoDownloadInFlight.add(song.id)) return@launch
                val client = Session.client ?: run { autoDownloadInFlight.remove(song.id); return@launch }
                val url = client.streamUrl(song.id, Graph.settings.getDownloadBitrate())
                val cap = Graph.settings.autoDownloadCapBytes()
                val job = downloadScope.launch {
                    try {
                        Graph.downloads.download(song, url, auto = true, capBytes = cap)
                        com.opus.music.ui.DownloadEvents.bump()
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        android.util.Log.w("Outro", "auto-download failed for ${song.id}: ${e.message}")
                    } finally {
                        autoDownloadInFlight.remove(song.id)
                        autoDownloadJobs.remove(song.id)
                    }
                }
                autoDownloadJobs[song.id] = job
            } catch (_: Exception) { }
        }
    }
    private fun isUnmetered(): Boolean {
        return try {
            val ctx = Graph.appContext ?: return true
            val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java) ?: return true
            val net = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(net) ?: return false
            caps.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
        } catch (_: Exception) { true }
    }

    /** True when the currently playing track is an audiobook / spoken-word item. */
    fun isCurrentAudiobook(): Boolean {
        val song = currentSong() ?: return false
        return try { com.opus.music.audiobook.AudiobookManager.isAudiobook(song) } catch (_: Exception) { false }
    }

    fun setPlaybackSpeed(speed: Float) {
        _playbackSpeed.value = speed
        try { _controller.value?.setPlaybackSpeed(speed) } catch (_: Exception) { }
        val song = currentSong()
        if (song != null) {
            try { Graph.audiobooks.setSpeed(song, speed) } catch (_: Exception) { }
        }
    }

    /** Advance to the next audiobook speed step (0.5x → 3x, wraps). */
    fun cycleAudiobookSpeed() {
        try {
            setPlaybackSpeed(Graph.audiobooks.cycleSpeed(_playbackSpeed.value))
        } catch (_: Exception) { }
    }

    private fun handleAudiobookTransition(oldId: String?, newId: String?) {
        val ab = try { Graph.audiobooks } catch (_: Exception) { null } ?: return
        val songs = _queueSongs.value
        val oldSong = songs.firstOrNull { it.id == oldId }
        val newSong = songs.firstOrNull { it.id == newId }
        val c = _controller.value
        // Save a resume point for the audiobook we're leaving. Use the
        // poller's snapshot: a live currentPosition here already belongs
        // to the new track.
        if (oldSong != null && com.opus.music.audiobook.AudiobookManager.isAudiobook(oldSong)) {
            val pos = if (lastAudiobookSongId == oldId) lastAudiobookPosMs
            else try { c?.currentPosition } catch (_: Exception) { null } ?: 0L
            scope.launch(Dispatchers.IO) { ab.saveResumePosition(oldSong.id, pos) }
        }
        if (newSong != null && com.opus.music.audiobook.AudiobookManager.isAudiobook(newSong)) {
            // Restore the book's saved speed.
            val speed = ab.getSpeed(newSong)
            _playbackSpeed.value = speed
            try { c?.setPlaybackSpeed(speed) } catch (_: Exception) { }
            // Auto-resume from the saved position (fresh track starts at 0).
            scope.launch(Dispatchers.IO) {
                val resume = ab.getResumePosition(newSong.id)
                if (resume > 10_000) {
                    val cur = try { c?.currentPosition } catch (_: Exception) { null } ?: 0L
                    if (cur < 5_000) {
                        scope.launch(Dispatchers.Main) {
                            try { c?.seekTo(resume) } catch (_: Exception) { }
                        }
                    }
                }
            }
        } else if (_playbackSpeed.value != 1f) {
            _playbackSpeed.value = 1f
            try { c?.setPlaybackSpeed(1f) } catch (_: Exception) { }
        }
    }

    /** Save the audiobook resume point for the current track (call on pause). */
    fun saveAudiobookResume() {
        val song = currentSong() ?: return
        try {
            if (!com.opus.music.audiobook.AudiobookManager.isAudiobook(song)) return
            val pos = try { _controller.value?.currentPosition } catch (_: Exception) { null } ?: 0L
            lastAudiobookSongId = song.id
            lastAudiobookPosMs = pos
            scope.launch(Dispatchers.IO) { Graph.audiobooks.saveResumePosition(song.id, pos) }
        } catch (_: Exception) { }
    }

    fun toggleShuffle() {
        _controller.value?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled }
    }

    fun cycleRepeat() {
        _controller.value?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    /** Insert at an absolute queue index (undo for queue removals). */
    fun insertAt(index: Int, song: Song, downloads: DownloadRepository) {
        if (com.opus.music.cast.CastManager.isCasting) {
            val list = _queueSongs.value.toMutableList()
            list.add(index.coerceIn(0, list.size), song)
            _queueSongs.value = list
            schedulePersist()
            com.opus.music.cast.CastManager.updateQueue(list)
            return
        }
        val c = _controller.value ?: return
        val item = mediaItemFor(song, downloads)
        EngineHolder.crossfade?.abortXfade()
        scope.launch(Dispatchers.Main) {
            val at = index.coerceIn(0, c.mediaItemCount)
            val list = _queueSongs.value.toMutableList()
            list.add(at.coerceIn(0, list.size), song)
            _queueSongs.value = list
            schedulePersist()
            c.addMediaItem(at, item)
        }
    }

    fun removeAt(index: Int) {
        if (com.opus.music.cast.CastManager.isCasting) {
            val list = _queueSongs.value.toMutableList()
            if (index in list.indices) {
                list.removeAt(index)
                _queueSongs.value = list
                schedulePersist()
                com.opus.music.cast.CastManager.updateQueue(list)
            }
            return
        }
        EngineHolder.crossfade?.abortXfade()
        _controller.value?.removeMediaItem(index)
        val list = _queueSongs.value.toMutableList()
        if (index in list.indices) {
            list.removeAt(index)
            _queueSongs.value = list
            schedulePersist()
        }
    }

    /** Drag-to-reorder support: move a queue entry within the player timeline. */
    fun moveQueueItem(from: Int, to: Int) {
        if (from == to) return
        if (com.opus.music.cast.CastManager.isCasting) {
            val list = _queueSongs.value.toMutableList()
            if (from in list.indices && to in 0..list.size) {
                val s = list.removeAt(from)
                list.add(to.coerceAtMost(list.size), s)
                _queueSongs.value = list
                schedulePersist()
                com.opus.music.cast.CastManager.updateQueue(list)
            }
            return
        }
        val c = _controller.value ?: return
        EngineHolder.crossfade?.abortXfade()
        scope.launch(Dispatchers.Main) {
            try {
                c.moveMediaItem(from, to)
                val list = _queueSongs.value.toMutableList()
                if (from in list.indices && to in 0..list.size) {
                    val s = list.removeAt(from)
                    list.add(to.coerceAtMost(list.size), s)
                    _queueSongs.value = list
                    schedulePersist()
                }
            } catch (_: Exception) { }
        }
    }

    /**
     * Reorder the upcoming queue (songs after the current one) to [ids].
     * Used by Party Queue voting so the most-voted song plays next.
     */
    fun reorderUpcoming(ids: List<String>) {
        if (com.opus.music.cast.CastManager.isCasting) {
            val pb = com.opus.music.cast.CastManager.playback.value ?: return
            val songs = _queueSongs.value
            val cur = pb.index
            if (cur !in songs.indices) return
            val pool = songs.drop(cur + 1).toMutableList()
            val newTail = ids.mapNotNull { id -> pool.firstOrNull { it.id == id }?.also { pool.remove(it) } }
            val newSongs = songs.subList(0, cur + 1) + newTail
            if (newSongs.size != songs.size) return
            _queueSongs.value = newSongs
            schedulePersist()
            com.opus.music.cast.CastManager.updateQueue(newSongs)
            return
        }
        val c = _controller.value ?: return
        EngineHolder.crossfade?.abortXfade()
        scope.launch(Dispatchers.Main) {
            try {
                val cur = c.currentMediaItemIndex
                if (cur < 0) return@launch
                val songs = _queueSongs.value
                if (cur >= songs.size) return@launch
                val pool = songs.drop(cur + 1).toMutableList()
                val newTail = ids.mapNotNull { id -> pool.firstOrNull { it.id == id }?.also { pool.remove(it) } }
                val newSongs = songs.subList(0, cur + 1) + newTail
                if (newSongs.size != songs.size) return@launch
                val items = newSongs.map { mediaItemFor(it) }
                val wasPlaying = c.isPlaying
                val pos = c.currentPosition
                c.setMediaItems(items, cur, pos)
                c.prepare()
                if (wasPlaying) c.play()
                _queueSongs.value = newSongs
                schedulePersist()
            } catch (_: Exception) { }
        }
    }

    /** Push a changed crossfade length into the engine. */
    fun refreshCrossfade() {
        try {
            EngineHolder.crossfade?.fadeSec = Graph.settings.getCrossfadeSec()
        } catch (_: Exception) { }
    }


    // ---- Queue persistence + continuity (1.4.5) ----
    private var pendingRestore: com.opus.music.data.QueueSnapshot? = null
    private var persistJob: kotlinx.coroutines.Job? = null
    private var serverSaveJob: kotlinx.coroutines.Job? = null
    @Volatile private var extendingQueue = false
    @Volatile private var extendedForId: String? = null

    private fun queueStore(): com.opus.music.data.QueueStore? = try {
        Graph.appContext?.let { com.opus.music.data.QueueStore(it) }
    } catch (_: Exception) { null }

    private fun accountId(): String? = try {
        Graph.settings.getActiveAccount()?.id
    } catch (_: Exception) { null }

    /** Snapshot the live queue to disk (paused restore after process death). */
    fun persistQueueNow() {
        try {
            val songs = _queueSongs.value.filter { !it.id.startsWith("radio:") }
            if (songs.isEmpty()) return
            val castPb = com.opus.music.cast.CastManager.playback.value
            val idx = when {
                castPb != null -> castPb.index
                else -> queueIndexOfCurrent()
            }.coerceIn(0, songs.lastIndex)
            val pos = when {
                castPb != null -> com.opus.music.cast.CastManager.positionEstimateMs()
                else -> try { _controller.value?.currentPosition ?: 0L } catch (_: Exception) { 0L }
            }.coerceAtLeast(0)
            queueStore()?.save(
                com.opus.music.data.QueueSnapshot(
                    songs = songs.take(500), index = idx, positionMs = pos,
                    savedAtMs = System.currentTimeMillis(), accountId = accountId()
                )
            )
        } catch (_: Exception) { }
    }

    /** Debounced local persist + server play-queue save. */
    fun schedulePersist() {
        persistJob?.cancel()
        persistJob = scope.launch {
            kotlinx.coroutines.delay(800L)
            persistQueueNow()
        }
        serverSaveJob?.cancel()
        serverSaveJob = scope.launch(Dispatchers.IO) {
            kotlinx.coroutines.delay(3_000L)
            try {
                val songs = _queueSongs.value.filter { !it.id.startsWith("radio:") }
                if (songs.isEmpty()) return@launch
                val castPb = com.opus.music.cast.CastManager.playback.value
                val idx = (castPb?.index ?: queueIndexOfCurrent())
                    .coerceIn(0, songs.lastIndex)
                val pos = if (castPb != null)
                    com.opus.music.cast.CastManager.positionEstimateMs()
                else try { _controller.value?.currentPosition ?: 0L } catch (_: Exception) { 0L }
                Session.music?.savePlayQueue(
                    songs.take(500).map { it.id }, songs[idx].id, pos.coerceAtLeast(0)
                )
            } catch (_: Exception) { }
        }
    }

    private fun applyRestore(snap: com.opus.music.data.QueueSnapshot) {
        val c = _controller.value
        if (c == null) { pendingRestore = snap; return }
        if (c.mediaItemCount > 0 || _queueSongs.value.isNotEmpty()) return
        if (com.opus.music.cast.CastManager.isCasting) return
        val downloads = try { Graph.downloads } catch (_: Exception) { return }
        val items = snap.songs.map { mediaItemFor(it, downloads) }
        _queueSongs.value = snap.songs
        _currentSongId.value = snap.songs.getOrNull(snap.index)?.id
        scope.launch(Dispatchers.Main) {
            try {
                if (c.mediaItemCount == 0) {
                    c.setMediaItems(items, snap.index.coerceIn(items.indices), snap.positionMs)
                    c.prepare()
                    // Deliberately paused: restore never auto-plays.
                    c.pause()
                }
            } catch (_: Exception) { }
        }
    }

    /**
     * Restore the saved queue (local first, then the server play-queue)
     * when nothing is queued yet. Paused; the resume card/mini player
     * offer one-tap continue.
     */
    fun restoreQueueIfEmpty() {
        if (_queueSongs.value.isNotEmpty()) return
        if (com.opus.music.cast.CastManager.isCasting) return
        val local = try { queueStore()?.load(accountId = accountId()) } catch (_: Exception) { null }
        if (local != null) { applyRestore(local); return }
        scope.launch(Dispatchers.IO) {
            try {
                val remote = Session.music?.getPlayQueue() ?: return@launch
                val songs = remote.entry.filter { it.id.isNotBlank() }
                if (songs.isEmpty()) return@launch
                val idx = songs.indexOfFirst { it.id == remote.current }
                    .takeIf { it >= 0 } ?: 0
                val snap = com.opus.music.data.QueueSnapshotLogic.sanitize(
                    com.opus.music.data.QueueSnapshot(
                        songs = songs, index = idx, positionMs = remote.position,
                        savedAtMs = System.currentTimeMillis(), accountId = accountId()
                    ),
                    System.currentTimeMillis(), accountId()
                ) ?: return@launch
                scope.launch(Dispatchers.Main) { applyRestore(snap) }
            } catch (_: Exception) { }
        }
    }

    /** Append songs to the queue (keep-playing-similar / radio top-up). */
    fun appendSongs(songs: List<Song>) {
        val fresh = songs.filter { s -> _queueSongs.value.none { it.id == s.id } }
        if (fresh.isEmpty()) return
        if (com.opus.music.cast.CastManager.isCasting) {
            val list = _queueSongs.value + fresh
            _queueSongs.value = list
            com.opus.music.cast.CastManager.updateQueue(list)
            schedulePersist()
            return
        }
        val c = _controller.value ?: return
        val downloads = try { Graph.downloads } catch (_: Exception) { return }
        val items = fresh.map { mediaItemFor(it, downloads) }
        scope.launch(Dispatchers.Main) {
            try {
                _queueSongs.value = _queueSongs.value + fresh
                c.addMediaItems(items)
                schedulePersist()
            } catch (_: Exception) { }
        }
    }

    /**
     * Keep playing similar (default ON): on reaching the last queue
     * track, append similar songs so playback continues like radio.
     * Local playback only — cast queue behaviour is untouched.
     */
    private fun maybeExtendQueue() {
        try {
            val mode = Graph.settings.getAutoplayMode()
            if (mode == "silence") return
            if (com.opus.music.cast.CastManager.isCasting) return
            val c = _controller.value ?: return
            if (c.shuffleModeEnabled || c.repeatMode != Player.REPEAT_MODE_OFF) return
            val songs = _queueSongs.value
            if (songs.isEmpty()) return
            val idx = queueIndexOfCurrent()
            if (idx < songs.lastIndex) { extendedForId = null; return }
            val seed = songs.getOrNull(idx) ?: return
            if (seed.id.startsWith("radio:")) return
            if (com.opus.music.audiobook.AudiobookManager.isAudiobook(seed)) return
            if (extendingQueue || extendedForId == seed.id) return
            extendingQueue = true
            extendedForId = seed.id
            scope.launch(Dispatchers.IO) {
                try {
                    val exclude = songs.map { it.id }.toSet()
                    val more = when (mode) {
                        "artist" -> RadioEngine.artistRadio(seed, exclude, 10)
                        "library" -> RadioEngine.libraryRadio(exclude, 10)
                        else -> RadioEngine.similarTo(seed, exclude, 10)
                    }
                    if (more.isNotEmpty()) {
                        scope.launch(Dispatchers.Main) { appendSongs(more) }
                    }
                } catch (_: Exception) {
                } finally {
                    extendingQueue = false
                }
            }
        } catch (_: Exception) { }
    }

    /** Pre-download upcoming queue tracks on unmetered networks. */
    private fun schedulePrecache() {
        try {
            if (!Graph.settings.isPrecacheNext()) return
            if (!Graph.settings.isAutoDownloadPlayedEnabled()) return
            if (com.opus.music.cast.CastManager.isCasting) return
            if (!isUnmetered()) return
            val songs = _queueSongs.value
            val idx = queueIndexOfCurrent()
            if (idx < 0) return
            val upcoming = songs.drop(idx + 1).take(Graph.settings.getPrecacheCount())
            for (song in upcoming) {
                if (song.id.startsWith("radio:")) continue
                if (com.opus.music.audiobook.AudiobookManager.isAudiobook(song)) continue
                if (Graph.downloads.localUri(song.id) != null) continue
                if (!autoDownloadInFlight.add(song.id)) continue
                val client = Session.client ?: run {
                    autoDownloadInFlight.remove(song.id); return
                }
                val url = client.streamUrl(song.id, Graph.settings.getDownloadBitrate())
                val cap = Graph.settings.autoDownloadCapBytes()
                val job = downloadScope.launch {
                    try {
                        Graph.downloads.download(song, url, auto = true, capBytes = cap)
                        com.opus.music.ui.DownloadEvents.bump()
                    } catch (_: Exception) {
                    } finally {
                        autoDownloadInFlight.remove(song.id)
                        autoDownloadJobs.remove(song.id)
                    }
                }
                autoDownloadJobs[song.id] = job
            }
        } catch (_: Exception) { }
    }

    /** Android Auto started playback: mirror its queue on the phone. */
    fun adoptAutoQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (songs.size == 1 && _queueSongs.value.isNotEmpty()) return
        _queueSongs.value = songs
        schedulePersist()
    }

    /** Start radio from a song: seed + similar (genre/artist/random fallback). */
    fun startRadio(seed: Song) {
        scope.launch(Dispatchers.IO) {
            val queue = try { RadioEngine.radioQueue(seed, 30) }
            catch (_: Exception) { listOf(seed) }
            scope.launch(Dispatchers.Main) {
                try {
                    playSongs(queue.ifEmpty { listOf(seed) }, 0, Graph.downloads)
                } catch (_: Exception) { }
            }
        }
    }

    /** Reflect a star change in the live queue so toggles stay truthful. */
    fun updateQueueSongStarred(id: String, starred: Boolean) {
        val stamp = if (starred) java.time.Instant.now().toString() else null
        _queueSongs.value = _queueSongs.value.map {
            if (it.id == id) it.copy(starred = stamp) else it
        }
    }

    /**
     * Star/unstar any song (player, widget, Android Auto share this).
     * The queue copy updates immediately; offline writes queue in the
     * write-back outbox instead of pretending.
     */
    fun toggleFavorite(
        song: Song,
        onDone: (Boolean) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        val current = _queueSongs.value.firstOrNull { it.id == song.id } ?: song
        val starring = current.starred == null
        scope.launch(Dispatchers.IO) {
            val music = Session.music
            try {
                if (music == null) throw IllegalStateException("offline")
                if (starring) music.star(song.id) else music.unstar(song.id)
                updateQueueSongStarred(song.id, starring)
                scope.launch(Dispatchers.Main) { onDone(starring) }
                try { Graph.writeBack.flush(music) } catch (_: Exception) { }
            } catch (_: Exception) {
                try {
                    Graph.writeBack.enqueueStar(song.id, starring)
                    updateQueueSongStarred(song.id, starring)
                    scope.launch(Dispatchers.Main) {
                        onDone(starring)
                        onError("Offline — star will sync when you reconnect")
                    }
                } catch (_: Exception) {
                    scope.launch(Dispatchers.Main) {
                        onError("Couldn't update favorite — check connection")
                    }
                }
            }
        }
    }

    // --- Sleep timer (smart fade) ---
    private var sleepJob: kotlinx.coroutines.Job? = null
    private val _sleepEndsAt = MutableStateFlow<Long?>(null)
    val sleepEndsAt: StateFlow<Long?> = _sleepEndsAt.asStateFlow()
    private val _sleepMinutes = MutableStateFlow<Int?>(null)
    val sleepMinutes: StateFlow<Int?> = _sleepMinutes.asStateFlow()

    /**
     * Start a sleep timer; playback pauses after [minutes].
     * The volume fades out over the last [fadeMinutes], and when
     * [endOfTrack] is true the timer instead ends at the end of the
     * current track. Pass 0/null to cancel.
     */
    /** Group shuffle: shuffle album groups, keep track order inside. */
    fun shuffleUpcomingByAlbum() {
        val songs = _queueSongs.value
        val idx = queueIndexOfCurrent()
        if (idx < 0 || songs.size - idx < 3) return
        val head = songs.take(idx + 1)
        val tail = songs.drop(idx + 1)
        val groups = LinkedHashMap<String, MutableList<Song>>()
        for (s in tail) groups.getOrPut(s.albumId ?: s.album ?: s.id) { mutableListOf() }.add(s)
        val shuffled = groups.values.shuffled().flatten()
        if (shuffled == tail) return
        val list = head + shuffled
        _queueSongs.value = list
        _playNextEnd.value = 0
        schedulePersist()
        if (com.opus.music.cast.CastManager.isCasting) {
            com.opus.music.cast.CastManager.updateQueue(list); return
        }
        val c = _controller.value ?: return
        val downloads = try { Graph.downloads } catch (_: Exception) { return }
        scope.launch(Dispatchers.Main) {
            try {
                // Replace upcoming items in place (current keeps playing).
                while (c.mediaItemCount > idx + 1) c.removeMediaItem(idx + 1)
                c.addMediaItems(shuffled.map { mediaItemFor(it, downloads) })
            } catch (_: Exception) { }
        }
    }

    /** Long-press next: jump to the first track of the next album. */
    fun skipToNextAlbum(): Boolean {
        val songs = _queueSongs.value
        val idx = queueIndexOfCurrent()
        if (idx < 0) return false
        val curAlbum = songs.getOrNull(idx)?.albumId ?: songs.getOrNull(idx)?.album
        val target = (idx + 1 until songs.size).firstOrNull { i ->
            (songs[i].albumId ?: songs[i].album) != curAlbum
        } ?: return false
        skipTo(target)
        return true
    }

    /** Long-press play: stop and clear the queue. */
    fun stopAndClear() {
        if (com.opus.music.cast.CastManager.isCasting) {
            try { com.opus.music.cast.CastManager.stop() } catch (_: Exception) { }
        }
        clearQueueAndStop()
    }

    /** Reflect a rating change in the live queue copy. */
    fun updateQueueSongRating(id: String, rating: Int) {
        _queueSongs.value = _queueSongs.value.map {
            if (it.id == id) it.copy(userRating = rating) else it
        }
    }

    fun setSleepTimer(minutes: Int?, fadeMinutes: Int = 5, endOfTrack: Boolean = false) {
        sleepJob?.cancel()
        sleepJob = null
        try { EngineHolder.crossfade?.cancelSleep() } catch (_: Exception) { }
        if (minutes == null || minutes <= 0) {
            _sleepEndsAt.value = null
            _sleepMinutes.value = null
            return
        }
        val totalMs: Long
        val fadeMs: Long
        if (endOfTrack) {
            val c = _controller.value
            val dur = try { c?.duration ?: -1L } catch (_: Exception) { -1L }
            val pos = try { c?.currentPosition ?: 0L } catch (_: Exception) { 0L }
            totalMs = if (dur > 0) (dur - pos).coerceAtLeast(30_000L) else minutes * 60_000L
            fadeMs = minOf(fadeMinutes * 60_000L, totalMs / 2)
        } else {
            totalMs = minutes * 60_000L
            fadeMs = minOf(fadeMinutes * 60_000L, totalMs / 2)
        }
        _sleepEndsAt.value = System.currentTimeMillis() + totalMs
        _sleepMinutes.value = minutes
        if (com.opus.music.cast.CastManager.isCasting) {
            // No local fade to run: pause the speaker when time is up.
            sleepJob = scope.launch {
                kotlinx.coroutines.delay(totalMs)
                try { com.opus.music.cast.CastManager.pause() } catch (_: Exception) {}
                _sleepEndsAt.value = null
                _sleepMinutes.value = null
            }
            return
        }
        val engine = EngineHolder.crossfade
        if (engine != null) {
            engine.startSleepFade(totalMs, fadeMs)
            // Watchdog: clear the UI state once the fade is done.
            sleepJob = scope.launch {
                kotlinx.coroutines.delay(totalMs + 5_000L)
                _sleepEndsAt.value = null
                _sleepMinutes.value = null
            }
        } else {
            // Legacy fallback if the engine isn't up (service not bound).
            sleepJob = scope.launch {
                kotlinx.coroutines.delay(totalMs)
                try {
                    _controller.value?.pause()
                } catch (_: Exception) {}
                _sleepEndsAt.value = null
                _sleepMinutes.value = null
            }
        }
    }

    // --- Built-in 5-band equalizer ---

    /** Re-apply the saved sound state to the live controllers (no-op when unavailable). */
    fun applyEqSettings() {
        try {
            val s = Graph.settings
            EngineHolder.eq?.let { eq ->
                eq.setEnabled(s.isEqEnabled())
                eq.setPreamp(s.getEqPreamp())
                eq.setBands(s.getEqBands())
                eq.apply()
            }
            EngineHolder.boost?.setGain(s.getVolumeBoost())
            EngineHolder.boost?.apply()
            EngineHolder.compressor?.setPreset(s.getCompressor())
            EngineHolder.compressor?.apply()
            EngineHolder.exoPlayer?.setSkipSilenceEnabled(s.isSkipSilence())
        } catch (_: Exception) {
        }
    }

    fun setEqEnabled(on: Boolean) {
        try { Graph.settings.setEqEnabled(on) } catch (_: Exception) {}
        try {
            EngineHolder.eq?.setEnabled(on)
            EngineHolder.eq?.apply()
        } catch (_: Exception) {
        }
    }

    fun setEqPreset(index: Int) {
        try { Graph.settings.setEqPreset(index) } catch (_: Exception) {}
        try {
            EngineHolder.eq?.setBands(Graph.settings.getEqBands())
        } catch (_: Exception) {
        }
    }

    fun setEqBands(bands: List<Int>) {
        try { Graph.settings.setEqBands(bands) } catch (_: Exception) {}
        try {
            EngineHolder.eq?.setBands(Graph.settings.getEqBands())
        } catch (_: Exception) {
        }
    }

    fun setEqPreamp(mb: Int) {
        try { Graph.settings.setEqPreamp(mb) } catch (_: Exception) {}
        try {
            EngineHolder.eq?.setPreamp(Graph.settings.getEqPreamp())
        } catch (_: Exception) {
        }
    }

    /** Volume boost in millibels, 0..1000 (+10 dB max). */
    fun setVolumeBoost(mb: Int) {
        try { Graph.settings.setVolumeBoost(mb) } catch (_: Exception) {}
        try {
            EngineHolder.boost?.setGain(Graph.settings.getVolumeBoost())
        } catch (_: Exception) {
        }
    }

    fun setSkipSilence(on: Boolean) {
        try { Graph.settings.setSkipSilence(on) } catch (_: Exception) {}
        try {
            EngineHolder.exoPlayer?.setSkipSilenceEnabled(on)
        } catch (_: Exception) {
        }
    }

    /** Compressor preset: 0 off, 1 gentle, 2 firm. */
    fun setCompressor(preset: Int) {
        try { Graph.settings.setCompressor(preset) } catch (_: Exception) {}
        try {
            EngineHolder.compressor?.setPreset(Graph.settings.getCompressor())
        } catch (_: Exception) {
        }
    }

    /** Re-apply every sound setting to the live controllers (no-op when unavailable). */
    fun applySoundSettings() {
        applyEqSettings()
        try {
            val s = Graph.settings
            EngineHolder.eq?.setPreamp(s.getEqPreamp())
            EngineHolder.boost?.setGain(s.getVolumeBoost())
            EngineHolder.compressor?.setPreset(s.getCompressor())
            EngineHolder.exoPlayer?.setSkipSilenceEnabled(s.isSkipSilence())
        } catch (_: Exception) {
        }
    }
}
