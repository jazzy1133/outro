package com.opus.music.player

import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.CommandButton
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionCommands
import androidx.media3.session.SessionResult
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.SongMeta
import com.opus.music.data.toSong
import com.opus.music.mixes.SmartMixes
import com.opus.music.network.Song
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Android Auto / Automotive browse tree.
 *
 * Root: Favorites, Recently played, Mixes, Playlists, Downloaded,
 * Now Playing queue. Playable items carry artwork and resolve to
 * stream/download URIs on add. Search (voice) runs against the server
 * with a downloaded-songs fallback. A heart custom command toggles the
 * current song's favorite state from the car.
 *
 * Everything fails soft: no session / no network yields empty lists,
 * never a crash in the car.
 */
class AutoLibraryCallback : MediaLibraryService.MediaLibrarySession.Callback {

    companion object {
        const val ACTION_FAVORITE = "com.opus.music.action.FAVORITE"
        private const val ROOT_ID = "root"
        private const val QUEUE_ID = "queue"
        private const val MIXES_ID = "mixes"
        private const val FAVORITES_ID = "favorites"
        private const val RECENT_ID = "recent"
        private const val PLAYLISTS_ID = "playlists"
        private const val DOWNLOADED_ID = "downloaded"
        private const val PINNED_ID = "pinned"
        private const val ALBUM_PREFIX = "album:"
        private const val SONG_PREFIX = "song:"
        private const val MIX_PREFIX = "mix:"
        private const val PLAYLIST_PREFIX = "playlist:"
        private const val MAX_REGISTRY = 2000

        fun favoriteCommand(): SessionCommand = SessionCommand(ACTION_FAVORITE, Bundle.EMPTY)

        fun favoriteButton(): CommandButton =
            CommandButton.Builder(CommandButton.ICON_HEART_UNFILLED)
                .setSessionCommand(favoriteCommand())
                .setDisplayName("Favorite")
                .build()
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val registry = ConcurrentHashMap<String, Song>()
    @Volatile private var searchCache: Pair<String, List<Song>> = "" to emptyList()

    private fun register(song: Song) {
        if (registry.size > MAX_REGISTRY) registry.clear()
        registry[SONG_PREFIX + song.id] = song
    }

    private fun artworkUri(coverArt: String?): Uri? {
        // Cached art first (works offline in the car), then server URL.
        try {
            Graph.downloads.cachedArtFile(coverArt)?.let { return Uri.fromFile(it) }
        } catch (_: Exception) { }
        return try {
            Session.client?.coverArtUrl(coverArt, 512)?.let { Uri.parse(it) }
        } catch (_: Exception) { null }
    }

    private fun node(id: String, title: String, subtitle: String? = null): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .build()
            )
            .build()

    private fun playable(song: Song): MediaItem {
        register(song)
        return MediaItem.Builder()
            .setMediaId(SONG_PREFIX + song.id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song.title.ifEmpty { "Unknown title" })
                    .setArtist(song.artist)
                    .setAlbumTitle(song.album)
                    .setArtworkUri(artworkUri(song.coverArt))
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .build()
            )
            .build()
    }

    private data class MixDef(val id: String, val title: String)

    private val mixes = listOf(
        MixDef("heavy", "Heavy Rotation"),
        MixDef("jumpback", "Jump Back In"),
        MixDef("forgotten", "Forgotten Favorites"),
        MixDef("loved_left", "Loved, Left Behind"),
        MixDef("new_favorites", "New Favorites"),
        MixDef("daily", "Daily Mix")
    )

    private suspend fun starredSongs(): List<Song> = try {
        Session.music?.starred()?.song.orEmpty()
    } catch (_: Exception) { emptyList() }

    private suspend fun mixSongs(id: String): List<Song> {
        return try {
            val stats = Graph.stats
            val candidates = stats.topPlayed(500).toMutableList()
            val starred = starredSongs()
            val starredIds = starred.map { it.id }.toSet()
            val known = candidates.map { it.meta.id }.toSet()
            for (s in starred) {
                if (s.id !in known) {
                    candidates.add(
                        com.opus.music.data.MixCandidate(
                            SongMeta(s.id, s.title, s.artist, s.album, s.coverArt, s.duration, s.suffix),
                            playCount = 0, starred = true,
                            starredAtMs = SmartMixes.parseStarredAt(s.starred)
                        )
                    )
                } else {
                    val i = candidates.indexOfFirst { it.meta.id == s.id }
                    if (i >= 0) candidates[i] = candidates[i].copy(
                        starred = true,
                        starredAtMs = SmartMixes.parseStarredAt(s.starred)
                    )
                }
            }
            val now = System.currentTimeMillis()
            val metas = when (id) {
                "heavy" -> SmartMixes.heavyRotation(candidates, 50)
                "jumpback" -> stats.recentlyPlayed(50)
                "forgotten" -> SmartMixes.forgottenFavorites(candidates, starredIds, 50)
                "loved_left" -> SmartMixes.lovedNotPlayed(candidates, starredIds, 50, now)
                "new_favorites" -> SmartMixes.newFavorites(candidates, 50, now)
                "daily" -> SmartMixes.dailyMix(candidates, starredIds, 50)
                else -> emptyList()
            }
            metas.map { it.toSong() }
        } catch (_: Exception) { emptyList() }
    }

    private suspend fun children(parentId: String): List<MediaItem> = when {
        parentId == ROOT_ID -> listOf(
            node(PINNED_ID, "Pinned"),
            node(FAVORITES_ID, "Favorites"),
            node(RECENT_ID, "Recently Played"),
            node(MIXES_ID, "Mixes"),
            node(PLAYLISTS_ID, "Playlists"),
            node(DOWNLOADED_ID, "Downloaded"),
            node(QUEUE_ID, "Now Playing")
        )
        parentId == QUEUE_ID -> {
            val queue = PlayerManager.queueSongs.value
            val songs = if (queue.isNotEmpty()) queue else try {
                val ctx = Graph.appContext
                if (ctx == null) emptyList()
                else com.opus.music.data.QueueStore(ctx).load()?.songs.orEmpty()
            } catch (_: Exception) { emptyList() }
            songs.map { playable(it) }
        }
        parentId == FAVORITES_ID -> starredSongs().take(200).map { playable(it) }
        parentId == RECENT_ID -> try {
            Graph.stats.recentlyPlayed(50).map { playable(it.toSong()) }
        } catch (_: Exception) { emptyList() }
        parentId == MIXES_ID -> mixes.map { node(MIX_PREFIX + it.id, it.title) }
        parentId.startsWith(MIX_PREFIX) ->
            mixSongs(parentId.removePrefix(MIX_PREFIX)).map { playable(it) }
        parentId == PLAYLISTS_ID -> try {
            Session.music?.playlists().orEmpty().take(100).map { pl ->
                MediaItem.Builder()
                    .setMediaId(PLAYLIST_PREFIX + pl.id)
                    .setMediaMetadata(
                        MediaMetadata.Builder()
                            .setTitle(pl.name.ifEmpty { "Playlist" })
                            .setSubtitle("${pl.songCount} songs")
                            .setArtworkUri(artworkUri(pl.coverArt))
                            .setIsBrowsable(true)
                            .setIsPlayable(false)
                            .build()
                    )
                    .build()
            }
        } catch (_: Exception) { emptyList() }
        parentId.startsWith(PLAYLIST_PREFIX) -> try {
            Session.music?.playlist(parentId.removePrefix(PLAYLIST_PREFIX))
                ?.entry.orEmpty().take(300).map { playable(it) }
        } catch (_: Exception) { emptyList() }
        parentId == PINNED_ID -> try {
            val music = Session.music
            val albumIds = Graph.settings.pinnedAlbumIds()
            val playlistIds = Graph.settings.pinnedPlaylistIds()
            val out = mutableListOf<MediaItem>()
            if (music != null && albumIds.isNotEmpty()) {
                music.albumList("alphabeticalByName", 500)
                    .filter { it.id in albumIds }.take(100).forEach { album ->
                        out += MediaItem.Builder()
                            .setMediaId(ALBUM_PREFIX + album.id)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(album.name.ifEmpty { "Album" })
                                    .setSubtitle(album.artist)
                                    .setArtworkUri(artworkUri(album.coverArt))
                                    .setIsBrowsable(true)
                                    .setIsPlayable(false)
                                    .build()
                            ).build()
                    }
            }
            if (music != null && playlistIds.isNotEmpty()) {
                music.playlists().filter { it.id in playlistIds }.take(100)
                    .forEach { pl ->
                        out += MediaItem.Builder()
                            .setMediaId(PLAYLIST_PREFIX + pl.id)
                            .setMediaMetadata(
                                MediaMetadata.Builder()
                                    .setTitle(pl.name.ifEmpty { "Playlist" })
                                    .setSubtitle("${pl.songCount} songs")
                                    .setArtworkUri(artworkUri(pl.coverArt))
                                    .setIsBrowsable(true)
                                    .setIsPlayable(false)
                                    .build()
                            ).build()
                    }
            }
            out
        } catch (_: Exception) { emptyList() }
        parentId.startsWith(ALBUM_PREFIX) -> try {
            Session.music?.album(parentId.removePrefix(ALBUM_PREFIX))
                ?.song.orEmpty().take(300).map { playable(it) }
        } catch (_: Exception) { emptyList() }
        parentId == DOWNLOADED_ID -> try {
            Graph.downloads.list().take(300).map { info ->
                playable(
                    Song(
                        id = info.id, title = info.title, artist = info.artist,
                        album = info.album, coverArt = info.coverArt,
                        duration = info.duration,
                        suffix = info.fileName.substringAfterLast('.', "mp3")
                    )
                )
            }
        } catch (_: Exception) { emptyList() }
        else -> emptyList()
    }

    override fun onConnect(
        session: MediaSession,
        controller: MediaSession.ControllerInfo
    ): MediaSession.ConnectionResult {
        val commands = SessionCommands.Builder()
            .addSessionCommands(
                MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.commands
            )
            .add(favoriteCommand())
            .build()
        return MediaSession.ConnectionResult.accept(
            commands,
            MediaSession.ConnectionResult.DEFAULT_PLAYER_COMMANDS
        )
    }

    override fun onCustomCommand(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        customCommand: SessionCommand,
        args: Bundle
    ): ListenableFuture<SessionResult> {
        if (customCommand.customAction == ACTION_FAVORITE) {
            val song = PlayerManager.queueSongs.value.firstOrNull {
                it.id == PlayerManager.currentSongId.value
            } ?: session.player.currentMediaItem?.let { item ->
                registry[SONG_PREFIX + item.mediaId]
                    ?: Song(id = item.mediaId, title = item.mediaMetadata.title?.toString().orEmpty())
            }
            if (song != null && song.id.isNotBlank() && !song.id.startsWith("radio:")) {
                PlayerManager.toggleFavorite(song)
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return Futures.immediateFuture(
                SessionResult(SessionResult.RESULT_ERROR_INVALID_STATE)
            )
        }
        return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
    }

    override fun onGetLibraryRoot(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<MediaItem>> =
        Futures.immediateFuture(LibraryResult.ofItem(node(ROOT_ID, "Outro"), params))

    override fun onGetChildren(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        parentId: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val future = SettableFuture.create<LibraryResult<ImmutableList<MediaItem>>>()
        scope.launch {
            try {
                val items = children(parentId)
                val from = (page * pageSize).coerceIn(0, items.size)
                val to = ((page + 1) * pageSize).coerceIn(from, items.size)
                future.set(
                    LibraryResult.ofItemList(ImmutableList.copyOf(items.subList(from, to)), params)
                )
            } catch (_: Exception) {
                future.set(LibraryResult.ofItemList(ImmutableList.of(), params))
            }
        }
        return future
    }

    override fun onGetItem(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        mediaId: String
    ): ListenableFuture<LibraryResult<MediaItem>> {
        val song = registry[mediaId]
            ?: PlayerManager.queueSongs.value.firstOrNull { SONG_PREFIX + it.id == mediaId }
            ?: return Futures.immediateFuture(
                LibraryResult.ofError<MediaItem>(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        return Futures.immediateFuture(LibraryResult.ofItem(playable(song), null))
    }

    override fun onSearch(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<Void>> {
        val future = SettableFuture.create<LibraryResult<Void>>()
        scope.launch {
            try {
                val q = query.trim()
                var songs = if (q.isEmpty()) emptyList() else try {
                    Session.music?.search(q)?.song.orEmpty()
                } catch (_: Exception) { emptyList() }
                if (songs.isEmpty() && q.isNotEmpty()) {
                    val needle = q.lowercase()
                    songs = try {
                        Graph.downloads.list().filter {
                            it.title.lowercase().contains(needle) ||
                                it.artist.orEmpty().lowercase().contains(needle)
                        }.map {
                            Song(id = it.id, title = it.title, artist = it.artist,
                                album = it.album, coverArt = it.coverArt, duration = it.duration)
                        }
                    } catch (_: Exception) { emptyList() }
                }
                searchCache = q to songs.take(50)
                session.notifySearchResultChanged(browser, query, searchCache.second.size, params)
                future.set(LibraryResult.ofVoid(params))
            } catch (_: Exception) {
                future.set(LibraryResult.ofVoid(params))
            }
        }
        return future
    }

    override fun onGetSearchResult(
        session: MediaLibraryService.MediaLibrarySession,
        browser: MediaSession.ControllerInfo,
        query: String,
        page: Int,
        pageSize: Int,
        params: MediaLibraryService.LibraryParams?
    ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
        val songs = if (searchCache.first == query.trim()) searchCache.second else emptyList()
        val items = songs.map { playable(it) }
        val from = (page * pageSize).coerceIn(0, items.size)
        val to = ((page + 1) * pageSize).coerceIn(from, items.size)
        return Futures.immediateFuture(
            LibraryResult.ofItemList(ImmutableList.copyOf(items.subList(from, to)), params)
        )
    }

    override fun onAddMediaItems(
        session: MediaSession,
        controller: MediaSession.ControllerInfo,
        mediaItems: List<MediaItem>
    ): ListenableFuture<List<MediaItem>> {
        val resolved = mediaItems.map { item ->
            val song = registry[item.mediaId]
                ?: PlayerManager.queueSongs.value.firstOrNull { SONG_PREFIX + it.id == item.mediaId }
                ?: item.mediaId.removePrefix(SONG_PREFIX).takeIf { it != item.mediaId }
                    ?.let { id -> Song(id = id, title = item.mediaMetadata.title?.toString().orEmpty()) }
            if (song != null) {
                try { PlayerManager.mediaItemFor(song) } catch (_: Exception) { item }
            } else item
        }
        // Keep the phone queue in sync with what Auto started.
        try {
            val songs = mediaItems.mapNotNull { registry[it.mediaId] }
            if (songs.isNotEmpty()) {
                PlayerManager.adoptAutoQueue(songs)
            }
        } catch (_: Exception) { }
        return Futures.immediateFuture(resolved)
    }
}
