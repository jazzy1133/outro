package com.opus.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed as gridItemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import com.opus.music.ui.AdaptiveFlowRow
import com.opus.music.ui.AppRouter
import com.opus.music.ui.cascadeItem
import com.opus.music.ui.CoverArt
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.network.Album
import com.opus.music.network.Artist
import com.opus.music.network.Playlist
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import com.opus.music.ui.AlbumCard
import com.opus.music.ui.ArtistRow
import com.opus.music.ui.EmptyBox
import com.opus.music.ui.ErrorBox
import com.opus.music.ui.LoadingBox
import com.opus.music.ui.PlaylistRow
import com.opus.music.ui.Routes
import com.opus.music.ui.SongRow
import com.opus.music.ui.CreatePlaylistDialog
import com.opus.music.ui.SectionHeader
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opus.music.ui.vm.LibraryViewModel
import com.opus.music.ui.vm.LoadState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(nav: NavController) {
    val vm: LibraryViewModel = viewModel()
    var section by remember { mutableStateOf<String?>(null) }
    val tab = when (section) {
        "artists" -> 0; "albums" -> 1; "playlists" -> 2; "favorites" -> 3; "songs" -> 4
        else -> -1
    }
    val pendingSection by AppRouter.pendingLibrarySection
        .collectAsStateWithLifecycle()
    LaunchedEffect(pendingSection) {
        if (pendingSection != null) {
            section = AppRouter.consumeLibrarySection()
            if (section == "songs") vm.loadSongs()
        }
    }
    androidx.activity.compose.BackHandler(enabled = section != null) {
        section = null
    }
    var downloadedOnly by remember { mutableStateOf(false) }
    var showCreatePlaylist by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }
    var artistSort by remember { mutableStateOf(Graph.settings.getArtistSort()) }
    var playlistSort by remember { mutableStateOf(Graph.settings.getPlaylistSort()) }
    var gridCols by remember { mutableIntStateOf(Graph.settings.getAlbumGridCols()) }
    val downloadedIds by Graph.downloads.downloadedIds.collectAsStateWithLifecycle()
    var downloads by remember { mutableStateOf<List<com.opus.music.data.DownloadInfo>>(emptyList()) }
    LaunchedEffect(downloadedIds) {
        downloads = try { Graph.downloads.list() } catch (_: Exception) { emptyList() }
    }
    if (showCreatePlaylist) {
        CreatePlaylistDialog(
            title = "New playlist",
            onDismiss = { showCreatePlaylist = false },
            onCreated = { vm.refreshPlaylists() }
        )
    }

    Scaffold { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (section == null) {
                LibraryHub(
                    vm = vm,
                    nav = nav,
                    downloadedCount = downloadedIds.size,
                    onSection = { target ->
                        when (target) {
                            "downloaded" -> AppRouter.request("downloads")
                            "genres" -> nav.navigate(Routes.GENRES)
                            "stats" -> nav.navigate(Routes.STATS)
                            "mixes" -> nav.navigate(Routes.MIXES)
                            "radio" -> nav.navigate(Routes.RADIO)
                            else -> {
                                section = target
                                if (target == "songs") vm.loadSongs()
                            }
                        }
                    }
                )
            } else {
                Row(
                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 20.dp, top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { section = null }) {
                        Icon(Icons.Filled.ArrowBack, "Back to Library")
                    }
                    Text(
                        when (section) {
                            "playlists" -> "Playlists"
                            "favorites" -> "Favorites"
                            "artists" -> "Artists"
                            "albums" -> "Albums"
                            "songs" -> "Songs"
                            else -> "Library"
                        },
                        style = MaterialTheme.typography.headlineMedium
                    )
                }
            if (tab in 0..3) {
                // Sliding segmented pill (1.4.8-test): switch section
                // without going back to the hub first.
                val sections = listOf("artists", "albums", "playlists", "favorites")
                com.opus.music.ui.SlidingSegmented(
                    options = listOf("Artists", "Albums", "Playlists", "Favorites"),
                    selected = tab,
                    onSelect = { section = sections[it] },
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp)
                )
            }
            // AdaptiveFlowRow (1.4.9): wraps whole actions to the next
            // line on narrow screens / large fonts instead of squeezing
            // "+ New playlist" into vertical letter-by-letter text.
            AdaptiveFlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp)
            ) {
                FilterChip(
                    selected = downloadedOnly,
                    onClick = { downloadedOnly = !downloadedOnly },
                    label = { Text("Downloaded only", maxLines = 1, softWrap = false) }
                )
                if (tab in 0..2 || tab == 4) {
                    Column {
                        TextButton(onClick = { sortMenu = true }) {
                            Icon(Icons.Filled.Sort, null, modifier = Modifier.padding(end = 6.dp))
                            Text(when (tab) {
                                0 -> if (artistSort == "za") "Z–A" else "A–Z"
                                2 -> if (playlistSort == "updated") "Recently updated" else "Name"
                                4 -> SONG_SORT_OPTIONS.firstOrNull { it.first == vm.songSort }?.second ?: "Title"
                                else -> albumSortLabel(vm.albumSort)
                            }, maxLines = 1, softWrap = false)
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            when (tab) {
                                4 -> SONG_SORT_OPTIONS.forEach { (v, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label + if (vm.songSort == v) "  ✓" else "") },
                                        onClick = { sortMenu = false; vm.changeSongSort(v) }
                                    )
                                }
                                0 -> listOf("az" to "A–Z", "za" to "Z–A").forEach { (v, label) ->
                                    DropdownMenuItem(
                                        text = { Text(label + if (artistSort == v) "  ✓" else "") },
                                        onClick = {
                                            sortMenu = false; artistSort = v
                                            Graph.settings.setArtistSort(v)
                                        }
                                    )
                                }
                                2 -> listOf("name" to "Name", "updated" to "Recently updated")
                                    .forEach { (v, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label + if (playlistSort == v) "  ✓" else "") },
                                            onClick = {
                                                sortMenu = false; playlistSort = v
                                                Graph.settings.setPlaylistSort(v)
                                            }
                                        )
                                    }
                                else -> {
                                    ALBUM_SORT_OPTIONS.forEach { (value, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label + if (vm.albumSort == value) "  ✓" else "") },
                                            onClick = { sortMenu = false; vm.changeAlbumSort(value) }
                                        )
                                    }
                                    DropdownMenuItem(
                                        text = { Text("Grid: $gridCols across") },
                                        onClick = {
                                            gridCols = if (gridCols == 2) 3 else 2
                                            Graph.settings.setAlbumGridCols(gridCols)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
                if (tab == 2) {
                    TextButton(onClick = { showCreatePlaylist = true }) {
                        Icon(Icons.Filled.Add, null, modifier = Modifier.padding(end = 6.dp))
                        Text("New playlist", maxLines = 1, softWrap = false)
                    }
                }
            }
            when (tab) {
                0 -> LibraryList(vm.artists, onRetry = vm::refresh,
                    empty = "No artists found.",
                    content = { allArtists: List<Artist> ->
                        val filteredArtists = if (!downloadedOnly) allArtists else {
                            val names = downloads.mapNotNull { it.artist?.lowercase() }.toSet()
                            allArtists.filter { it.name.lowercase() in names }
                        }
                        val artists = remember(filteredArtists, artistSort) {
                            if (artistSort == "za")
                                filteredArtists.sortedByDescending { it.name.lowercase() }
                            else filteredArtists.sortedBy { it.name.lowercase() }
                        }
                        if (artists.isEmpty()) {
                            EmptyBox(if (downloadedOnly) "No downloaded artists yet." else "No artists found.")
                        } else
                        LazyColumn { itemsIndexed(artists, key = { _, it -> it.id }, contentType = { _, _ -> "artist" }) { _, it -> ArtistRow(it) { nav.navigate(Routes.artist(it.id)) } } }
                    })
                1 -> LibraryList(vm.albums, onRetry = vm::refresh,
                    empty = "No albums found.",
                    content = { allAlbums: List<Album> ->
                        val albums = if (!downloadedOnly) allAlbums else {
                            val albumNames = downloads.mapNotNull { it.album?.lowercase() }.toSet()
                            val pinned = Graph.settings.pinnedAlbumIds()
                            allAlbums.filter {
                                it.id in pinned || it.name.lowercase() in albumNames
                            }
                        }
                        if (albums.isEmpty()) {
                            EmptyBox(if (downloadedOnly) "No downloaded albums yet. Download or pin an album to see it here." else "No albums found.")
                        } else {
                        val gridState = rememberLazyGridState()
                        // Pagination trigger (F7): append the next page
                        // as the grid nears its end.
                        LaunchedEffect(gridState, albums.size) {
                            snapshotFlow {
                                gridState.layoutInfo.visibleItemsInfo
                                    .lastOrNull()?.index ?: 0
                            }.distinctUntilChanged().collect { last ->
                                if (!downloadedOnly && last >= albums.size - 12) vm.loadMoreAlbums()
                            }
                        }
                        LazyVerticalGrid(
                            GridCells.Fixed(gridCols),
                            state = gridState,
                            contentPadding = PaddingValues(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp),
                            verticalArrangement = Arrangement.spacedBy(18.dp)
                        ) {
                            gridItemsIndexed(albums, key = { _, it -> it.id }, contentType = { _, _ -> "album" }) { _, it ->
                                AlbumCard(
                                    it,
                                    onClick = { nav.navigate(Routes.album(it.id)) },
                                    fillWidth = true
                                )
                            }
                            if (vm.loadingMoreAlbums) {
                                item(span = { GridItemSpan(maxLineSpan) }) {
                                    Row(
                                        Modifier.fillMaxWidth().padding(16.dp),
                                        horizontalArrangement = Arrangement.Center
                                    ) { CircularProgressIndicator() }
                                }
                            }
                        }
                        }
                    })
                2 -> LibraryList(vm.playlists, onRetry = vm::refresh,
                    empty = "No playlists yet.",
                    content = { allPlaylists: List<Playlist> ->
                        val filteredPlaylists = if (!downloadedOnly) allPlaylists else {
                            val pinned = Graph.settings.pinnedPlaylistIds()
                            allPlaylists.filter { it.id in pinned }
                        }
                        val playlists = remember(filteredPlaylists, playlistSort) {
                            if (playlistSort == "updated")
                                filteredPlaylists.sortedByDescending { it.changed ?: it.created ?: "" }
                            else filteredPlaylists.sortedBy { it.name.lowercase() }
                        }
                        if (playlists.isEmpty()) {
                            EmptyBox(
                                if (downloadedOnly)
                                    "No kept-downloaded playlists. Open a playlist and turn on Keep downloaded."
                                else "No playlists yet. Tap New playlist to create one.",
                                actionLabel = if (downloadedOnly) null else "New playlist",
                                onAction = if (downloadedOnly) null else ({ showCreatePlaylist = true })
                            )
                        } else
                        LazyColumn { itemsIndexed(playlists, key = { _, it -> it.id }, contentType = { _, _ -> "playlist" }) { _, it -> PlaylistRow(it) { nav.navigate(Routes.playlist(it.id)) } } }
                    })
                3 -> {
                    when (val lovedState = vm.loved) {
                        is LoadState.Loading -> LoadingBox()
                        is LoadState.Err -> ErrorBox(lovedState.message, vm::refresh)
                        is LoadState.Ok -> {
                            val allSongs = lovedState.data
                            val songs = if (downloadedOnly)
                                allSongs.filter { it.id in downloadedIds } else allSongs
                            val lovedAlbums = if (downloadedOnly) {
                                val names = downloads.mapNotNull { it.album?.lowercase() }.toSet()
                                vm.lovedAlbums.filter { it.name.lowercase() in names }
                            } else vm.lovedAlbums
                            val lovedArtists = if (downloadedOnly) {
                                val names = downloads.mapNotNull { it.artist?.lowercase() }.toSet()
                                vm.lovedArtists.filter { it.name.lowercase() in names }
                            } else vm.lovedArtists
                            if (songs.isEmpty() && lovedAlbums.isEmpty() && lovedArtists.isEmpty()) {
                                EmptyBox(
                                    if (downloadedOnly)
                                        "No downloaded favorites yet. Loved songs download automatically on Wi-Fi."
                                    else "Tap the heart on anything to build your Loved list."
                                )
                            } else {
                                LazyColumn {
                                    if (songs.isNotEmpty()) {
                                        item { SectionHeader("Loved songs") }
                                        item {
                                            Row(
                                                Modifier.fillMaxWidth()
                                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                                            ) {
                                                FilledTonalButton(onClick = {
                                                    PlayerManager.playSongs(songs, 0, Graph.downloads)
                                                }) {
                                                    Icon(Icons.Filled.PlayArrow, null,
                                                        modifier = Modifier.padding(end = 8.dp))
                                                    Text("Play", maxLines = 1, softWrap = false)
                                                }
                                                OutlinedButton(onClick = {
                                                    PlayerManager.playSongs(
                                                        songs.shuffled(), 0, Graph.downloads
                                                    )
                                                }) {
                                                    Icon(Icons.Filled.Shuffle, null,
                                                        modifier = Modifier.padding(end = 8.dp))
                                                    Text("Shuffle", maxLines = 1, softWrap = false)
                                                }
                                            }
                                        }
                                        itemsIndexed(songs, key = { _, it -> "loved-${it.id}" },
                                            contentType = { _, _ -> "song" }) { _, song ->
                                            SongRow(
                                                song = song,
                                                onClick = {
                                                    PlayerManager.playSongs(
                                                        songs, songs.indexOf(song), Graph.downloads
                                                    )
                                                },
                                                onGoAlbum = song.albumId?.let { id ->
                                                    { nav.navigate(Routes.album(id)) }
                                                },
                                                onGoArtist = song.artistId?.let { id ->
                                                    { nav.navigate(Routes.artist(id)) }
                                                }
                                            )
                                        }
                                    }
                                    if (lovedAlbums.isNotEmpty()) {
                                        item { SectionHeader("Loved albums") }
                                        itemsIndexed(lovedAlbums, key = { _, it -> "la-${it.id}" },
                                            contentType = { _, _ -> "album" }) { _, album ->
                                            Row(
                                                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)
                                            ) {
                                                AlbumCard(album,
                                                    onClick = { nav.navigate(Routes.album(album.id)) })
                                            }
                                        }
                                    }
                                    if (lovedArtists.isNotEmpty()) {
                                        item { SectionHeader("Loved artists") }
                                        itemsIndexed(lovedArtists, key = { _, it -> "lar-${it.id}" },
                                            contentType = { _, _ -> "artist" }) { _, artist ->
                                            ArtistRow(artist) { nav.navigate(Routes.artist(artist.id)) }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                else -> LibraryList(vm.songs, onRetry = vm::loadSongs,
                    empty = "No songs found.",
                    content = { allSongs: List<Song> ->
                        val songs = remember(allSongs, downloadedOnly, downloadedIds) {
                            if (downloadedOnly)
                                allSongs.filter { it.id in downloadedIds } else allSongs
                        }
                        if (songs.isEmpty()) {
                            EmptyBox("No downloaded songs yet.")
                        } else {
                            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
                            // Prefetch artwork ~30 rows ahead of the viewport.
                            var prefetchIds by remember { mutableStateOf<List<String?>>(emptyList()) }
                            LaunchedEffect(listState, songs.size) {
                                snapshotFlow {
                                    listState.layoutInfo.visibleItemsInfo
                                        .lastOrNull()?.index ?: 0
                                }.distinctUntilChanged().collect { last ->
                                    prefetchIds = songs.drop((last + 1).coerceAtLeast(0))
                                        .take(30).map { it.coverArt }
                                }
                            }
                            com.opus.music.ui.PrefetchArtwork(prefetchIds, 192)
                            LazyColumn(state = listState) {
                                item(key = "songs-header", contentType = "header") {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        Text(
                                            when {
                                                downloadedOnly -> "${songs.size} downloaded"
                                                vm.songsTotal != null -> "${vm.songsTotal} songs"
                                                else -> "${songs.size} songs…"
                                            },
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FilledTonalButton(onClick = {
                                            PlayerManager.playSongs(songs, 0, Graph.downloads)
                                        }) {
                                            Icon(Icons.Filled.PlayArrow, null,
                                                modifier = Modifier.padding(end = 8.dp))
                                            Text("Play", maxLines = 1, softWrap = false)
                                        }
                                        OutlinedButton(onClick = {
                                            PlayerManager.playSongs(
                                                songs.shuffled(), 0, Graph.downloads)
                                        }) {
                                            Icon(Icons.Filled.Shuffle, null,
                                                modifier = Modifier.padding(end = 8.dp))
                                            Text("Shuffle", maxLines = 1, softWrap = false)
                                        }
                                    }
                                }
                                itemsIndexed(songs, key = { _, it -> "song-${it.id}" },
                                    contentType = { _, _ -> "song" }) { index, song ->
                                    SongRow(
                                        song = song,
                                        onClick = {
                                            PlayerManager.playSongs(
                                                songs, index, Graph.downloads)
                                        },
                                        onGoAlbum = song.albumId?.let { id ->
                                            { nav.navigate(Routes.album(id)) }
                                        },
                                        onGoArtist = song.artistId?.let { id ->
                                            { nav.navigate(Routes.artist(id)) }
                                        }
                                    )
                                }
                                if (vm.loadingMoreSongs) {
                                    item(key = "songs-loading", contentType = "footer") {
                                        Row(
                                            Modifier.fillMaxWidth().padding(16.dp),
                                            horizontalArrangement = Arrangement.Center
                                        ) { CircularProgressIndicator() }
                                    }
                                }
                            }
                        }
                    })
            }
            }
        }
    }
}

@Composable
private fun <T> LibraryList(
    state: LoadState<T>,
    onRetry: () -> Unit,
    empty: String,
    content: @Composable (T) -> Unit
) {
    when (state) {
        is LoadState.Loading -> LoadingBox()
        is LoadState.Err -> ErrorBox(state.message, onRetry)
        is LoadState.Ok -> {
            val emptyList = when (val d = state.data) {
                is List<*> -> d.isEmpty()
                else -> false
            }
            if (emptyList) EmptyBox(empty) else content(state.data)
        }
    }
}

/**
 * Apple-Music-style Library hub: big title, simple icon rows with
 * counts and chevrons, then Recently Added artwork grid.
 */
@Composable
private fun LibraryHub(
    vm: LibraryViewModel,
    nav: NavController,
    downloadedCount: Int,
    onSection: (String) -> Unit
) {
    fun <T> countOf(state: LoadState<List<T>>): String? =
        (state as? LoadState.Ok)?.data?.size?.toString()
    val favoritesCount = (vm.loved as? LoadState.Ok)?.data?.size
        ?.plus(vm.lovedAlbums.size)?.plus(vm.lovedArtists.size)?.toString()
    val albumsCount = (vm.albums as? LoadState.Ok)?.data?.size
        ?.let { if (it >= 300) "300+" else it.toString() }
    val hubListState = androidx.compose.foundation.lazy.rememberLazyListState()
    LazyColumn(Modifier.fillMaxSize(), state = hubListState) {
        item {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                com.opus.music.ui.ShrinkingLargeTitle(
                    "Library", hubListState, Modifier.weight(1f)
                )
                IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) {
                    Icon(Icons.Filled.Settings, "Settings")
                }
            }
        }
        item { Box(Modifier.cascadeItem(1, "library-hub")) { LibraryRow(Icons.Filled.QueueMusic, "Playlists", countOf(vm.playlists)) { onSection("playlists") } } }
        item { Box(Modifier.cascadeItem(2, "library-hub")) { LibraryRow(Icons.Filled.Favorite, "Favorites", favoritesCount) { onSection("favorites") } } }
        item { Box(Modifier.cascadeItem(3, "library-hub")) { LibraryRow(Icons.Filled.Mic, "Artists", countOf(vm.artists)) { onSection("artists") } } }
        item { Box(Modifier.cascadeItem(4, "library-hub")) { LibraryRow(Icons.Filled.Album, "Albums", albumsCount) { onSection("albums") } } }
        item { Box(Modifier.cascadeItem(5, "library-hub")) { LibraryRow(Icons.Filled.MusicNote, "Songs", vm.songsTotal?.toString() ?: countOf(vm.songs)) { onSection("songs") } } }
        item { Box(Modifier.cascadeItem(6, "library-hub")) { LibraryRow(Icons.Filled.Download, "Downloaded", downloadedCount.toString()) { onSection("downloaded") } } }
        item { Box(Modifier.cascadeItem(7, "library-hub")) { LibraryRow(Icons.Filled.Category, "Genres", null) { onSection("genres") } } }
        item { LibraryRow(Icons.Filled.AutoAwesome, "Mixes", null) { onSection("mixes") } }
        item { LibraryRow(Icons.Filled.Radio, "Radio", null) { onSection("radio") } }
        item { LibraryRow(Icons.Filled.BarChart, "Stats", null) { onSection("stats") } }
        item {
            SectionHeader("Recently Added", onAction = { onSection("albums") })
        }
        when (val state = vm.albums) {
            is LoadState.Loading -> item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    repeat(2) {
                        Column(Modifier.weight(1f)) {
                            CoverArt(null, 160.dp, 14.dp)
                            Spacer(Modifier.height(8.dp))
                            Box(
                                Modifier.fillMaxWidth(0.7f).height(14.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(MaterialTheme.colorScheme.surfaceVariant)
                            )
                        }
                    }
                }
            }
            is LoadState.Err -> item {
                Column(Modifier.padding(horizontal = 20.dp)) {
                    Text(state.message, style = MaterialTheme.typography.bodyMedium)
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(onClick = { vm.refresh() }) { Text("Retry") }
                }
            }
            is LoadState.Ok -> {
                val recent = state.data.take(6)
                item(key = "recent-prefetch", contentType = "prefetch") {
                    com.opus.music.ui.PrefetchArtwork(recent.map { it.coverArt }, 384)
                }
                items(recent.chunked(2), key = { it.firstOrNull()?.id ?: "row" }, contentType = { "recent" }) { pair ->
                    Row(
                        Modifier.fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        pair.forEach { album ->
                            AlbumCard(
                                album,
                                onClick = { nav.navigate(Routes.album(album.id)) },
                                modifier = Modifier.weight(1f),
                                fillWidth = true
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun LibraryRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    count: String?,
    onClick: () -> Unit
) {
    val haptics = LocalHapticFeedback.current
    Column {
        Row(
            Modifier.fillMaxWidth()
                .clickable {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
                .padding(horizontal = 20.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                icon, null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(25.dp)
            )
            Spacer(Modifier.width(16.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            if (count != null) {
                Text(
                    count,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                Icons.Filled.ChevronRight, "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
        Box(
            Modifier.fillMaxWidth().padding(start = 66.dp, end = 20.dp)
                .height(1.dp)
                .background(MaterialTheme.colorScheme.outlineVariant)
        )
    }
}

private val SONG_SORT_OPTIONS = listOf(
    "title" to "Title",
    "artist" to "Artist",
    "album" to "Album",
    "recent" to "Recently added",
    "played" to "Most played",
    "duration" to "Duration"
)

private val ALBUM_SORT_OPTIONS = listOf(
    "alphabeticalByName" to "Name",
    "alphabeticalByArtist" to "Artist",
    "recent" to "Recently added",
    "newest" to "Newest releases",
    "frequent" to "Most played",
    "random" to "Random",
    "starred" to "Loved"
)

private fun albumSortLabel(sort: String): String =
    ALBUM_SORT_OPTIONS.firstOrNull { it.first == sort }?.second ?: "Name"
