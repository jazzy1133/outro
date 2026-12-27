package com.opus.music.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.network.Song
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Keep-downloaded pins: pinned albums/playlists and (toggle, default on)
 * every loved song stay downloaded. Sync runs on app start and when a pin
 * is toggled, on Wi-Fi/unmetered only — background bulk downloads never
 * burn mobile data. Pinned files are never cap-evicted; favorites sync
 * additionally stops once the auto-download cap is reached so a huge
 * Loved list cannot fill the phone. Explicit album/playlist pins are a
 * deliberate choice and always complete.
 */
object PinSync {
    data class Result(val downloaded: Int, val message: String)

    @Volatile private var running = false

    private fun unmetered(ctx: Context): Boolean = try {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val net = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(net) ?: return false
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    } catch (_: Exception) { false }

    suspend fun sync(ctx: Context): Result = withContext(Dispatchers.IO) {
        if (running) return@withContext Result(0, "already syncing")
        val music = Session.music ?: return@withContext Result(0, "not logged in")
        val client = Session.client ?: return@withContext Result(0, "not logged in")
        if (!unmetered(ctx.applicationContext)) return@withContext Result(0, "waiting for wi-fi")
        running = true
        try {
            val settings = Graph.settings
            val bitrate = settings.getDownloadBitrate()
            val cap = settings.autoDownloadCapBytes()
            var done = 0

            suspend fun fetch(songs: List<Song>, respectCap: Boolean) {
                for (song in songs) {
                    if (song.id.isBlank() || song.id.startsWith("radio:")) continue
                    try {
                        val existing = Graph.downloads.info(song.id)
                        if (existing != null && Graph.downloads.localUri(song.id) != null) {
                            if (!existing.pinned) Graph.downloads.setPinned(setOf(song.id), true)
                            continue
                        }
                        if (respectCap && cap > 0 && Graph.downloads.autoBytes() >= cap) return
                        Graph.downloads.download(
                            song, client.streamUrl(song.id, bitrate),
                            auto = true, capBytes = cap, pinned = true
                        )
                        done++
                    } catch (e: kotlinx.coroutines.CancellationException) {
                        throw e
                    } catch (_: Exception) { /* one bad file never kills the sync */ }
                }
            }

            // Explicit pins first (always complete), favorites last (cap-aware).
            for (albumId in settings.pinnedAlbumIds()) {
                try { fetch(music.album(albumId).song, respectCap = false) }
                catch (_: Exception) { }
            }
            for (playlistId in settings.pinnedPlaylistIds()) {
                try { fetch(music.playlist(playlistId).entry, respectCap = false) }
                catch (_: Exception) { }
            }
            if (settings.isKeepFavoritesDownloaded()) {
                try { fetch(music.starred().song, respectCap = true) }
                catch (_: Exception) { }
            }
            if (done > 0) com.opus.music.ui.DownloadEvents.bump()
            Result(done, "ok")
        } finally {
            running = false
        }
    }
}
