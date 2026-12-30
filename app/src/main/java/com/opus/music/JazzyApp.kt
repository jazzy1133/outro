package com.opus.music

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import com.opus.music.audiobook.AudiobookManager
import com.opus.music.data.DownloadRepository
import com.opus.music.data.MusicRepository
import com.opus.music.data.ServerConfig
import com.opus.music.data.SettingsRepository
import com.opus.music.data.StatsRepository
import com.opus.music.lyrics.LyricsRepository
import com.opus.music.network.SubsonicClient
import com.opus.music.radio.RadioRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Active server session (set on login, restored on launch). */
object Session {
    @Volatile var client: SubsonicClient? = null
        private set
    @Volatile var music: MusicRepository? = null
        private set
    @Volatile var config: ServerConfig? = null
        private set

    /** Throws on invalid URL so callers can route to Setup instead of crash-looping (S8). */
    fun open(config: ServerConfig) {
        val uri = try { java.net.URI(config.baseUrl.trim()) } catch (e: Exception) { throw IllegalArgumentException("Invalid server address") }
        require((uri.scheme == "http" || uri.scheme == "https") && !uri.host.isNullOrBlank()) { "Invalid server address" }
        val c = SubsonicClient(config)
        this.config = config
        client = c
        music = MusicRepository(c)
    }

    fun close() {
        client = null
        music = null
        config = null
    }
}

/** Manual service locator for app-scoped singletons. */
object Graph {
    @Volatile var appContext: Context? = null
        private set
    lateinit var settings: SettingsRepository
        private set
    lateinit var downloads: DownloadRepository
        private set
    lateinit var stats: StatsRepository
        private set
    lateinit var lyrics: LyricsRepository
        private set
    lateinit var audiobooks: AudiobookManager
        private set
    lateinit var radio: RadioRepository
        private set
    lateinit var writeBack: com.opus.music.data.WriteBackQueue
        private set

    fun init(context: Context) {
        // Idempotent: safe to call multiple times.
        if (::settings.isInitialized) return
        val appContext = context.applicationContext
        this.appContext = appContext
        // R2: configured Coil loader — 128MB disk, ignore cache headers
        // (cover URLs are content-addressed by id), 120ms crossfade.
        try {
            coil.Coil.setImageLoader(
                coil.ImageLoader.Builder(appContext)
                    .memoryCache { coil.memory.MemoryCache.Builder(appContext).maxSizePercent(0.25).build() }
                    .diskCache {
                        coil.disk.DiskCache.Builder()
                            .directory(java.io.File(appContext.cacheDir, "image_cache"))
                            .maxSizeBytes(256L * 1024 * 1024).build()
                    }
                    .respectCacheHeaders(false)
                    .allowHardware(true)
                    .crossfade(0)
                    .build()
            )
        } catch (_: Exception) {}
        settings = SettingsRepository(appContext)
        downloads = DownloadRepository(appContext)
        stats = StatsRepository(appContext)
        lyrics = LyricsRepository(appContext) { Session.client?.api() }
        audiobooks = AudiobookManager(appContext) { Session.client?.api() }
        radio = RadioRepository { Session.client?.api() }
        writeBack = com.opus.music.data.WriteBackQueue(appContext)
        // Load saved credentials now; otherwise Nav() sees null config
        // and always shows the setup screen.
        settings.ensureInit()
        registerWriteBackFlushOnReconnect(appContext)
    }

    // Held so the callback is never GC'd while registered.
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private val flushScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /**
     * Drain the write-back outbox whenever connectivity (re)appears, so
     * offline stars/scrobbles sync when Wi-Fi returns even if nothing
     * else triggers a flush. Best-effort: any failure here must never
     * take the app down, and WriteBackQueue.flush itself collapses
     * overlapping runs and keeps undelivered ops queued.
     */
    private fun registerWriteBackFlushOnReconnect(appContext: Context) {
        try {
            val cm = appContext.getSystemService(ConnectivityManager::class.java) ?: return
            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    // S5: reconnect may un-stick a failed stream.
                    try { com.opus.music.player.PlayerManager.onReconnect() } catch (_: Exception) {}
                    val music = Session.music ?: return
                    flushScope.launch {
                        try { writeBack.flush(music) } catch (_: Exception) { }
                    }
                }
            }
            cm.registerDefaultNetworkCallback(callback)
            networkCallback = callback
        } catch (_: Exception) { }
    }
}
