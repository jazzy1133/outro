package com.opus.music.ui.vm

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.DownloadInfo
import com.opus.music.data.ServerConfig
import com.opus.music.data.SubsonicException
import com.opus.music.network.Album
import com.opus.music.network.AlbumDetail
import com.opus.music.network.Artist
import com.opus.music.network.ArtistDetail
import com.opus.music.data.MusicRepository
import com.opus.music.network.Playlist
import com.opus.music.network.PlaylistDetail
import com.opus.music.network.SearchResult3
import com.opus.music.network.Song
import com.opus.music.network.SubsonicClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import com.opus.music.ui.UiEvents
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

sealed interface LoadState<out T> {
    data object Loading : LoadState<Nothing>
    data class Ok<T>(val data: T) : LoadState<T>
    data class Err(val message: String) : LoadState<Nothing>
}

private fun errOf(e: Exception): LoadState.Err = LoadState.Err(
    when (e) {
        is SubsonicException -> e.message ?: "Something went wrong"
        else -> com.opus.music.data.ServerRetry.userMessage(
            com.opus.music.data.ServerRetry.classify(e))
    }
)

/** Keep showing good cached content when a refresh fails transiently. */
private fun <T> keepCached(
    previous: LoadState<T>, next: LoadState<T>
): LoadState<T> =
    if (next is LoadState.Err && previous is LoadState.Ok) previous else next

class HomeViewModel : ViewModel() {
    var recent by mutableStateOf<LoadState<List<Album>>>(LoadState.Loading)
        private set
    var newest by mutableStateOf<LoadState<List<Album>>>(LoadState.Loading)
        private set
    var frequent by mutableStateOf<LoadState<List<Album>>>(LoadState.Loading)
        private set
    var random by mutableStateOf<LoadState<List<Album>>>(LoadState.Loading)
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    private var autoRetries = 0

    init { refresh() }

    fun refresh() {
        val repo = Session.music ?: return
        if (isRefreshing) return
        isRefreshing = true
        // Sections load in parallel (F7) — rails appear as each lands
        // instead of queueing behind the slowest call.
        var pending = 4
        fun done() {
            if (--pending == 0) {
                isRefreshing = false
                // Auto-recover: a transient outage shouldn't need a
                // manual retry. Bounded streak, then the banner's
                // Retry button is the way back.
                val allErr = listOf(recent, newest, frequent, random)
                    .all { it is LoadState.Err }
                if (allErr && autoRetries < 3) {
                    autoRetries++
                    viewModelScope.launch {
                        delay(15_000)
                        if (listOf(recent, newest, frequent, random)
                                .all { it is LoadState.Err }) refresh()
                    }
                } else if (!allErr) autoRetries = 0
            }
        }
        viewModelScope.launch { recent = keepCached(recent, load { repo.albumList("recent", 20) }); done() }
        viewModelScope.launch { newest = keepCached(newest, load { repo.albumList("newest", 20) }); done() }
        viewModelScope.launch { frequent = keepCached(frequent, load { repo.albumList("frequent", 20) }); done() }
        viewModelScope.launch { random = keepCached(random, load { repo.albumList("random", 20) }); done() }
    }

    fun shufflePlay(onSongs: (List<Song>) -> Unit) {
        val repo = Session.music ?: run {
            UiEvents.show("Not connected to a server")
            return
        }
        viewModelScope.launch {
            try {
                onSongs(repo.randomSongs(100))
            } catch (_: Exception) {
                UiEvents.show("Couldn't load songs — check connection")
            }
        }
    }

    private suspend fun <T> load(block: suspend () -> T): LoadState<T> =
        try { LoadState.Ok(block()) } catch (e: Exception) { errOf(e) }
}

class LibraryViewModel : ViewModel() {
    var artists by mutableStateOf<LoadState<List<Artist>>>(LoadState.Loading)
        private set
    var albums by mutableStateOf<LoadState<List<Album>>>(LoadState.Loading)
        private set
    var playlists by mutableStateOf<LoadState<List<Playlist>>>(LoadState.Loading)
        private set
    var loved by mutableStateOf<LoadState<List<Song>>>(LoadState.Loading)
        private set
    var lovedAlbums by mutableStateOf<List<Album>>(emptyList())
        private set
    var lovedArtists by mutableStateOf<List<Artist>>(emptyList())
        private set
    var songs by mutableStateOf<LoadState<List<Song>>>(LoadState.Loading)
        private set
    /** Real library total once paging finishes; null while loading. */
    var songsTotal by mutableStateOf<Int?>(null)
        private set
    var loadingMoreSongs by mutableStateOf(false)
        private set
    var songSort by mutableStateOf(
        try { Graph.settings.getSongSort() } catch (_: Exception) { "title" }
    )
        private set
    private var songsJob: Job? = null
    private var autoRetried = false
    var albumSort by mutableStateOf(
        try { Graph.settings.getAlbumSort() } catch (_: Exception) { "alphabeticalByName" }
    )
        private set

    // Album pagination (F7): page size 300, append as the grid nears
    // the end instead of silently truncating large libraries.
    var loadingMoreAlbums by mutableStateOf(false)
        private set
    private var albumsEndReached = false

    init { refresh() }

    fun refresh() {
        val repo = Session.music ?: return
        albumsEndReached = false
        // Parallel section loads (F7).
        viewModelScope.launch { artists = keepCached(artists, load { repo.artists() }) }
        viewModelScope.launch {
            albums = keepCached(albums, load {
                val page = albumPage(0)
                if (page.size < ALBUM_PAGE) albumsEndReached = true
                page
            })
        }
        viewModelScope.launch { playlists = keepCached(playlists, load { repo.playlists() }) }
        viewModelScope.launch {
            try {
                val starred = repo.starred()
                loved = LoadState.Ok(starred.song)
                lovedAlbums = starred.album
                lovedArtists = starred.artist
            } catch (e: Exception) {
                loved = keepCached(loved, errOf(e))
            }
        }
        loadSongs() // hub needs the real total, not a lazy 25
        // One quiet auto-retry if everything failed (transient outage).
        viewModelScope.launch {
            delay(20_000)
            val allErr = listOf(artists, albums, playlists, loved)
                .all { it is LoadState.Err }
            if (allErr && !autoRetried) { autoRetried = true; refresh() }
            if (!allErr) autoRetried = false
        }
    }

    /**
     * ALL songs (1.5.1): page search3("") at 500/page until a short
     * page, publishing each page as it lands so the list + hub count
     * grow progressively instead of blocking on the whole library.
     * Sorted per [songSort]; re-sorted in place on sort change.
     */
    fun loadSongs() {
        val repo = Session.music ?: return
        if (songsJob?.isActive == true) return
        songsJob = viewModelScope.launch {
            try {
                val acc = LinkedHashMap<String, Song>()
                var offset = 0
                while (true) {
                    loadingMoreSongs = offset > 0
                    val page = repo.songsPage(offset, SONG_PAGE)
                    if (page.isEmpty()) break
                    page.forEach { acc[it.id] = it }
                    songs = LoadState.Ok(sortSongs(acc.values.toList()))
                    if (page.size < SONG_PAGE) break
                    offset += page.size
                }
                if (acc.isEmpty()) {
                    // Servers that return nothing for an empty query:
                    // best-effort random sample rather than a blank list.
                    val fallback = repo.randomSongs(500).distinctBy { it.id }
                    songs = LoadState.Ok(sortSongs(fallback))
                    songsTotal = fallback.size
                } else {
                    songsTotal = acc.size
                }
            } catch (e: Exception) {
                songs = keepCached(songs, errOf(e))
            } finally {
                loadingMoreSongs = false
            }
        }
    }

    fun changeSongSort(sort: String) {
        if (sort == songSort) return
        songSort = sort
        try { Graph.settings.setSongSort(sort) } catch (_: Exception) { }
        (songs as? LoadState.Ok)?.let { songs = LoadState.Ok(sortSongs(it.data)) }
    }

    private fun sortSongs(list: List<Song>): List<Song> = when (songSort) {
        "artist" -> list.sortedWith(
            compareBy<Song> { it.artist.orEmpty().lowercase() }
                .thenBy { it.title.lowercase() })
        "album" -> list.sortedWith(
            compareBy<Song> { it.album.orEmpty().lowercase() }
                .thenBy { it.track ?: Int.MAX_VALUE }
                .thenBy { it.title.lowercase() })
        "recent" -> list.sortedByDescending { it.created ?: "" }
        "played" -> list.sortedByDescending { it.playCount }
        "duration" -> list.sortedByDescending { it.duration }
        else -> list.sortedBy { it.title.lowercase() }
    }

    fun loadMoreAlbums() {
        val current = (albums as? LoadState.Ok)?.data ?: return
        if (loadingMoreAlbums || albumsEndReached) return
        loadingMoreAlbums = true
        viewModelScope.launch {
            try {
                val page = albumPage(current.size)
                if (page.isEmpty()) {
                    albumsEndReached = true
                } else {
                    val known = current.mapTo(HashSet()) { it.id }
                    val fresh = page.filter { it.id !in known }
                    if (fresh.isEmpty() || page.size < ALBUM_PAGE) {
                        albumsEndReached = true
                    }
                    if (fresh.isNotEmpty()) albums = LoadState.Ok(current + fresh)
                }
            } catch (_: Exception) {
                // Keep what's loaded; scrolling again retries.
            } finally {
                loadingMoreAlbums = false
            }
        }
    }

    fun changeAlbumSort(sort: String) {
        if (sort == albumSort) return
        albumSort = sort
        try { Graph.settings.setAlbumSort(sort) } catch (_: Exception) { }
        albumsEndReached = false
        albums = LoadState.Loading
        val repo = Session.music ?: return
        viewModelScope.launch {
            albums = load {
                val page = albumPage(0)
                if (page.size < ALBUM_PAGE) albumsEndReached = true
                page
            }
        }
    }

    fun refreshPlaylists() {
        val repo = Session.music ?: return
        viewModelScope.launch { playlists = keepCached(playlists, load { repo.playlists() }) }
    }

    /** One album page in the chosen sort via the API's offset support. */
    private suspend fun albumPage(offset: Int): List<Album> {
        val repo = Session.music ?: throw SubsonicException("Not connected")
        // Random has no stable pagination: one page is the whole result.
        if (albumSort == "random" && offset > 0) return emptyList()
        return repo.albumList(albumSort, ALBUM_PAGE, offset)
    }

    private companion object { const val ALBUM_PAGE = 300; const val SONG_PAGE = 500 }

    private suspend fun <T> load(block: suspend () -> T): LoadState<T> =
        try { LoadState.Ok(block()) } catch (e: Exception) { errOf(e) }
}

class SearchViewModel : ViewModel() {
    var query by mutableStateOf("")
        private set
    var results by mutableStateOf<LoadState<SearchResult3>?>(null)
        private set
    /** Downloaded songs matching the query (offline fallback, F7). */
    var offlineMatches by mutableStateOf<List<Song>>(emptyList())
        private set
    private var job: Job? = null

    fun onQueryChange(q: String) {
        query = q
        job?.cancel()
        if (q.isBlank()) {
            results = null
            offlineMatches = emptyList()
            return
        }
        job = viewModelScope.launch {
            delay(450)
            results = LoadState.Loading
            // Local downloaded matches ride along so an empty/failed
            // server search still finds offline music.
            offlineMatches = try {
                val needle = q.trim().lowercase()
                Graph.downloads.list()
                    .filter {
                        it.title.lowercase().contains(needle) ||
                            it.artist.orEmpty().lowercase().contains(needle) ||
                            it.album.orEmpty().lowercase().contains(needle)
                    }
                    .map {
                        Song(
                            id = it.id, title = it.title, artist = it.artist,
                            album = it.album, coverArt = it.coverArt,
                            duration = it.duration
                        )
                    }
            } catch (_: Exception) { emptyList() }
            results = try {
                LoadState.Ok(Session.music?.search(q) ?: SearchResult3())
            } catch (e: Exception) {
                errOf(e)
            }
        }
    }

    /** Re-query one section with count=100 ("See all", F7). */
    fun seeAll(type: String) {
        val q = query.trim()
        val current = (results as? LoadState.Ok)?.data ?: return
        if (q.isBlank()) return
        viewModelScope.launch {
            try {
                val api = Session.client?.api() ?: return@launch
                val res = api.search3(
                    q,
                    artistCount = if (type == "artists") 100 else 0,
                    albumCount = if (type == "albums") 100 else 0,
                    songCount = if (type == "songs") 100 else 0
                ).response
                if (res.status != "ok") return@launch
                val expanded = res.searchResult3 ?: return@launch
                results = LoadState.Ok(
                    SearchResult3(
                        artist = if (type == "artists") expanded.artist else current.artist,
                        album = if (type == "albums") expanded.album else current.album,
                        song = if (type == "songs") expanded.song else current.song
                    )
                )
            } catch (_: Exception) {
                UiEvents.show("Couldn't load more — check connection")
            }
        }
    }
}

class DetailViewModel : ViewModel() {
    var artist by mutableStateOf<LoadState<ArtistDetail>>(LoadState.Loading)
        private set
    var album by mutableStateOf<LoadState<AlbumDetail>>(LoadState.Loading)
        private set
    var playlist by mutableStateOf<LoadState<PlaylistDetail>>(LoadState.Loading)
        private set

    fun loadArtist(id: String) {
        val repo = Session.music ?: return
        viewModelScope.launch {
            artist = LoadState.Loading
            artist = try { LoadState.Ok(repo.artist(id)) } catch (e: Exception) { errOf(e) }
        }
    }

    fun loadAlbum(id: String) {
        val repo = Session.music ?: return
        viewModelScope.launch {
            album = LoadState.Loading
            album = try { LoadState.Ok(repo.album(id)) } catch (e: Exception) { errOf(e) }
        }
    }

    fun loadPlaylist(id: String) {
        val repo = Session.music ?: return
        viewModelScope.launch {
            playlist = LoadState.Loading
            playlist = try { LoadState.Ok(repo.playlist(id)) } catch (e: Exception) { errOf(e) }
        }
    }
}

class DownloadsViewModel : ViewModel() {
    private val _items = MutableStateFlow<List<DownloadInfo>>(emptyList())
    val items: StateFlow<List<DownloadInfo>> = _items
    var totalSize by mutableStateOf("")
        private set

    init { refresh() }

    fun refresh() {
        viewModelScope.launch {
            _items.value = Graph.downloads.list()
            val bytes = Graph.downloads.totalBytes()
            totalSize = when {
                bytes < 1024 * 1024 -> "%d KB".format(bytes / 1024)
                bytes < 1024 * 1024 * 1024 -> "%.1f MB".format(bytes / 1024f / 1024f)
                else -> "%.2f GB".format(bytes / 1024f / 1024f / 1024f)
            }
        }
    }

    fun delete(id: String) {
        viewModelScope.launch {
            Graph.downloads.delete(id)
            refresh()
        }
    }

    // Deferred delete with Undo (P7): the row hides immediately, the
    // file goes after 5 s unless undone.
    var pendingDeleteId by mutableStateOf<String?>(null)
        private set
    private var pendingJob: Job? = null

    fun deleteWithUndo(info: DownloadInfo) {
        // A second delete flushes the first one immediately.
        pendingDeleteId?.let { prev ->
            pendingJob?.cancel()
            viewModelScope.launch { Graph.downloads.delete(prev) }
        }
        pendingDeleteId = info.id
        pendingJob = viewModelScope.launch {
            delay(5_000)
            if (pendingDeleteId == info.id) {
                pendingDeleteId = null
                Graph.downloads.delete(info.id)
                com.opus.music.ui.DownloadEvents.bump()
                refresh()
            }
        }
        UiEvents.show("Removed \"${info.title}\"", actionLabel = "Undo") {
            undoDelete()
        }
    }

    fun undoDelete() {
        pendingJob?.cancel()
        pendingJob = null
        pendingDeleteId = null
    }
}

class SetupViewModel : ViewModel() {
    var url by mutableStateOf("")
    var username by mutableStateOf("")
    var password by mutableStateOf("")
    var busy by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    fun connect(onDone: () -> Unit) {
        if (busy) return
        error = null
        val u = normalizeServerUrl(url)
        if (u.isBlank() || username.isBlank() || password.isEmpty()) {
            error = "Please fill in server URL, username and password."
            return
        }
        url = u
        busy = true
        viewModelScope.launch {
            try {
                val config = ServerConfig(u, username.trim(), password)
                val client = SubsonicClient(config)
                val repo = MusicRepository(client)
                repo.ping()
                repo.getUser(username.trim())
                Graph.settings.save(u, username.trim(), password)
                Session.open(config)
                onDone()
            } catch (e: Exception) {
                error = mapConnectError(e)
            } finally {
                busy = false
            }
        }
    }
}

/** Add a scheme when the user typed a bare host (LAN/IP -> http). */
fun normalizeServerUrl(raw: String): String {
    val u = raw.trim().trimEnd('/')
    if (u.isBlank() || u.contains("://")) return u
    val host = u.substringBefore('/').substringBefore(':').lowercase()
    val isLan = host == "localhost" || host.endsWith(".local") ||
        host.startsWith("192.168.") || host.startsWith("10.") ||
        Regex("^172\\.(1[6-9]|2\\d|3[01])\\.").containsMatchIn(host) ||
        Regex("^\\d+\\.\\d+\\.\\d+\\.\\d+$").matches(host)
    return (if (isLan) "http://" else "https://") + u
}

/** Human connect errors instead of raw exception text (P10). */
fun mapConnectError(e: Exception): String {
    if (e is SubsonicException) {
        return when (e.kind) {
            com.opus.music.data.ServerErrorKind.AUTH ->
                "Wrong username or password."
            com.opus.music.data.ServerErrorKind.SLOW ->
                "Server didn't answer in time — it may be waking up; try again."
            com.opus.music.data.ServerErrorKind.OFFLINE ->
                "Couldn't reach the server — check the address and connection."
            else -> e.message ?: "Could not reach server. Check the address and try again."
        }
    }
    val msg = e.message.orEmpty()
    return when {
        msg.contains("Wrong username or password", ignoreCase = true) ||
            msg.contains("401") || msg.contains("not authorized", ignoreCase = true) ->
            "Wrong username or password."
        e is java.net.UnknownHostException ->
            "Server didn't answer — check the address and that you're on the same Wi-Fi."
        e is java.net.SocketTimeoutException || msg.contains("timeout", ignoreCase = true) ->
            "Server didn't answer in time — same Wi-Fi as the server?"
        e is java.net.ConnectException ->
            "Couldn't connect — is Navidrome running at that address and port?"
        msg.contains("SSL", ignoreCase = true) ||
            msg.contains("certificate", ignoreCase = true) ->
            "Secure connection failed — check https and the server certificate."
        e is SubsonicException -> msg.ifBlank { "Server rejected the login." }
        else -> "Could not reach server. Check the address and try again."
    }
}
