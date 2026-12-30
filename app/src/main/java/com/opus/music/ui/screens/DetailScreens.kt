package com.opus.music.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Switch
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opus.music.network.Song
import com.opus.music.ui.AddToPlaylistDialog
import com.opus.music.ui.UiEvents
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.opus.music.Graph
import com.opus.music.data.toSong
import com.opus.music.network.Album
import com.opus.music.network.Artist
import com.opus.music.player.PlayerManager
import com.opus.music.ui.CoverArt
import com.opus.music.ui.EmptyBox
import com.opus.music.ui.ErrorBox
import com.opus.music.ui.LoadingBox
import com.opus.music.ui.Routes
import com.opus.music.ui.SectionHeader
import com.opus.music.Session
import com.opus.music.ui.SongRow
import com.opus.music.ui.formatDuration
import com.opus.music.ui.vm.DetailViewModel
import com.opus.music.ui.vm.LoadState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(title: String, nav: NavController) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            IconButton(onClick = { nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArtistScreen(id: String, nav: NavController) {
    val vm: DetailViewModel = viewModel()
    LaunchedEffect(id) { vm.loadArtist(id) }

    Scaffold(topBar = { DetailTopBar("Artist", nav) }) { padding ->
        when (val s = vm.artist) {
            is LoadState.Loading -> LoadingBox()
            is LoadState.Err -> ErrorBox(s.message) { vm.loadArtist(id) }
            is LoadState.Ok -> {
                val artist = s.data
                val artistListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().padding(padding), state = artistListState) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(Session.client?.coverArtUrl(artist.album.firstOrNull()?.coverArt, 400), 120.dp, 16.dp)
                            Spacer(Modifier.width(16.dp))
                            Column {
                                com.opus.music.ui.ShrinkingLargeTitle(artist.name, artistListState, style = MaterialTheme.typography.headlineMedium, maxLines = 2)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${artist.albumCount} albums",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    item {
                        ArtistActions(artist.id, artist.name, artist.starred != null, nav)
                    }
                    if (artist.album.isEmpty()) {
                        item { EmptyBox("No albums found for this artist.") }
                    } else {
                        item { ArtistBioSection(id, nav) }
                        item { ArtistTopSongs(artist.name, nav) }
                        items(artist.album, key = { it.id }, contentType = { "album" }) { album ->
                            AlbumListRow(album) { nav.navigate(Routes.album(album.id)) }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

/**
 * "Your top songs" for this artist, from on-device listening stats. Free to
 * compute (no extra server calls) and personal: it only appears once the
 * user has actually played this artist's songs.
 */
@Composable
private fun ArtistTopSongs(artistName: String, nav: NavController) {
    val songs = remember(artistName) {
        Graph.stats.topPlayed(300)
            .map { it.meta }
            .filter { it.artist.equals(artistName, ignoreCase = true) }
            .take(5)
            .map { it.toSong() }
    }
    if (songs.isEmpty()) return
    Column(Modifier.padding(vertical = 4.dp)) {
        SectionHeader("Your top songs")
        songs.forEachIndexed { index, song ->
            SongRow(
                song = song,
                onClick = { PlayerManager.playSongs(songs, index, Graph.downloads) },
                onGoAlbum = song.albumId?.let { aid -> { nav.navigate(Routes.album(aid)) } }
            )
        }
    }
}

@Composable
private fun AlbumListRow(album: Album, onClick: () -> Unit) {    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(Session.client?.coverArtUrl(album.coverArt, 200), 56.dp, 8.dp, coverId = album.coverArt)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(album.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                listOfNotNull(album.year?.toString(), "${album.songCount} songs").joinToString(" • "),
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(id: String, nav: NavController) {
    val vm: DetailViewModel = viewModel()
    LaunchedEffect(id) { vm.loadAlbum(id) }

    Scaffold(topBar = { DetailTopBar("Album", nav) }) { padding ->
        when (val s = vm.album) {
            is LoadState.Loading -> LoadingBox()
            is LoadState.Err -> ErrorBox(s.message) { vm.loadAlbum(id) }
            is LoadState.Ok -> {
                val album = s.data
                val albumListState = androidx.compose.foundation.lazy.rememberLazyListState()
                LazyColumn(Modifier.fillMaxSize().padding(padding), state = albumListState) {
                    item {
                        Column(
                            Modifier.fillMaxWidth().padding(16.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            CoverArt(Session.client?.coverArtUrl(album.coverArt, 600), 220.dp, 16.dp, coverId = album.coverArt, fit = true)
                            Spacer(Modifier.height(16.dp))
                            com.opus.music.ui.ShrinkingLargeTitle(album.name, albumListState, style = MaterialTheme.typography.headlineSmall, maxLines = 2)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                album.artist,
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = album.artistId?.let {
                                    Modifier
                                        .minimumInteractiveComponentSize()
                                        .clickable { nav.navigate(Routes.artist(it)) }
                                        .padding(horizontal = 8.dp, vertical = 12.dp)
                                } ?: Modifier
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                listOfNotNull(
                                    album.year?.toString(),
                                    "${album.songCount} songs",
                                    formatDuration(album.duration)
                                ).joinToString(" • "),
                                style = MaterialTheme.typography.bodySmall
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                com.opus.music.ui.LitPillButton(
                                    label = "Play", icon = Icons.Filled.PlayArrow,
                                    base = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                    onClick = { if (album.song.isNotEmpty()) PlayerManager.playSongs(album.song, 0, Graph.downloads) }
                                )
                                com.opus.music.ui.LitPillButton(
                                    label = "Shuffle", icon = Icons.Filled.Shuffle,
                                    base = MaterialTheme.colorScheme.secondary,
                                    contentColor = MaterialTheme.colorScheme.onSecondary,
                                    onClick = {
                                        if (album.song.isNotEmpty())
                                            PlayerManager.playSongs(album.song.shuffled(), 0, Graph.downloads)
                                    }
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            CollectionActions(
                                kind = "album", id = album.id, songs = album.song,
                                starred = album.starred != null
                            )
                        }
                    }
                    itemsIndexed(album.song, key = { i, s -> "$i-${s.id}" }, contentType = { _, _ -> "song" }) { index, song ->
                        SongRow(
                            song = song,
                            onClick = { PlayerManager.playSongs(album.song, index, Graph.downloads) },
                            onGoArtist = song.artistId?.let { aid -> { nav.navigate(Routes.artist(aid)) } }
                        )
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlaylistScreen(id: String, nav: NavController) {
    val vm: DetailViewModel = viewModel()
    val scope = rememberCoroutineScope()
    var showRename by remember { mutableStateOf(false) }
    var renameText by remember { mutableStateOf("") }
    var showDelete by remember { mutableStateOf(false) }
    LaunchedEffect(id) { vm.loadPlaylist(id) }

    Scaffold(topBar = { DetailTopBar("Playlist", nav) }) { padding ->
        when (val s = vm.playlist) {
            is LoadState.Loading -> LoadingBox()
            is LoadState.Err -> ErrorBox(s.message) { vm.loadPlaylist(id) }
            is LoadState.Ok -> {
                val playlist = s.data
                LazyColumn(Modifier.fillMaxSize().padding(padding)) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(Session.client?.coverArtUrl(playlist.coverArt, 400), 120.dp, 16.dp, coverId = playlist.coverArt)
                            Spacer(Modifier.width(16.dp))
                            Column(Modifier.weight(1f)) {
                                Text(playlist.name, style = MaterialTheme.typography.headlineSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${playlist.songCount} songs • ${formatDuration(playlist.duration)}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    com.opus.music.ui.LitPillButton(
                                        label = "Play", icon = Icons.Filled.PlayArrow,
                                        base = MaterialTheme.colorScheme.primary,
                                        contentColor = MaterialTheme.colorScheme.onPrimary,
                                        onClick = { if (playlist.entry.isNotEmpty()) PlayerManager.playSongs(playlist.entry, 0, Graph.downloads) }
                                    )
                                    com.opus.music.ui.LitPillButton(
                                        label = "Shuffle", icon = Icons.Filled.Shuffle,
                                        base = MaterialTheme.colorScheme.secondary,
                                        contentColor = MaterialTheme.colorScheme.onSecondary,
                                        onClick = {
                                            if (playlist.entry.isNotEmpty())
                                                PlayerManager.playSongs(playlist.entry.shuffled(), 0, Graph.downloads)
                                        }
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { renameText = playlist.name; showRename = true }) { Text("Rename") }
                                    OutlinedButton(onClick = { showDelete = true }) { Text("Delete playlist") }
                                }
                                Spacer(Modifier.height(12.dp))
                                CollectionActions(
                                    kind = "playlist", id = playlist.id,
                                    songs = playlist.entry, starred = null
                                )
                            }
                        }
                    }
                    if (playlist.entry.isEmpty()) {
                        item { EmptyBox("This playlist is empty.") }
                    } else {
                        itemsIndexed(playlist.entry, key = { i, s -> "$i-${s.id}" }, contentType = { _, _ -> "song" }) { index, song ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(Modifier.weight(1f)) {
                                    SongRow(
                                        song = song,
                                        onClick = { PlayerManager.playSongs(playlist.entry, index, Graph.downloads) },
                                        onGoAlbum = song.albumId?.let { aid -> { nav.navigate(Routes.album(aid)) } },
                                        onGoArtist = song.artistId?.let { aid -> { nav.navigate(Routes.artist(aid)) } }
                                    )
                                }
                                TextButton(onClick = {
                                    scope.launch {
                                        try {
                                            Session.music?.updatePlaylist(id, removeIndexes = listOf(index))
                                            vm.loadPlaylist(id)
                                        } catch (_: Exception) {
                                            UiEvents.show("Couldn't remove song — check connection")
                                        }
                                    }
                                }) { Text("Remove") }
                            }
                        }
                    }
                    item { Spacer(Modifier.height(24.dp)) }
                }
            }
        }
    }
    if (showRename) {
        AlertDialog(onDismissRequest = { showRename = false },
            title = { Text("Rename playlist") },
            text = { OutlinedTextField(renameText, { renameText = it }, singleLine = true, label = { Text("Name") }) },
            confirmButton = { TextButton(onClick = {
                showRename = false
                scope.launch {
                    try {
                        if (renameText.isBlank()) {
                            UiEvents.show("Playlist name can't be empty")
                        } else {
                            Session.music?.updatePlaylist(id, name = renameText.trim())
                            vm.loadPlaylist(id)
                        }
                    } catch (_: Exception) {
                        UiEvents.show("Couldn't rename playlist — check connection")
                    }
                }
            }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { showRename = false }) { Text("Cancel") } })
    }
    if (showDelete) {
        AlertDialog(onDismissRequest = { showDelete = false },
            title = { Text("Delete playlist?") },
            text = { Text("This deletes the playlist on your server. The songs stay in your library.") },
            confirmButton = { TextButton(onClick = {
                showDelete = false
                scope.launch {
                    try {
                        Session.music?.deletePlaylist(id)
                        Graph.settings.setPlaylistPinned(id, false)
                        nav.popBackStack()
                    } catch (_: Exception) {
                        UiEvents.show("Couldn't delete playlist — check connection")
                    }
                }
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { showDelete = false }) { Text("Cancel") } })
    }
}

/**
 * Artist biography + similar artists (getArtistInfo2). Only shown when the
 * server actually returns a bio (Navidrome needs its Last.fm integration).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ArtistBioSection(artistId: String, nav: NavController) {
    var bio by remember(artistId) { mutableStateOf<String?>(null) }
    var similar by remember(artistId) { mutableStateOf<List<Artist>>(emptyList()) }
    var expanded by remember(artistId) { mutableStateOf(false) }
    var loaded by remember(artistId) { mutableStateOf(false) }

    LaunchedEffect(artistId) {
        try {
            val info = withContext(Dispatchers.IO) {
                Session.client?.api()?.getArtistInfo2(artistId)?.response?.artistInfo2
            }
            val raw = info?.biography?.trim().orEmpty()
            // Last.fm bios end with "Read more on Last.fm" boilerplate.
            bio = raw.substringBefore("Read more on Last.fm").trim()
                .takeIf { it.length > 40 }
            similar = info?.similarArtist.orEmpty().take(10)
        } catch (_: Exception) { }
        loaded = true
    }

    if (!loaded) return
    if (bio.isNullOrBlank() && similar.isEmpty()) return

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
        if (!bio.isNullOrBlank()) {
            Text(
                "About",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 4.dp)
            )
            Text(
                bio!!,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = if (expanded) Int.MAX_VALUE else 4,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable { expanded = !expanded }
            )
            Box(
                Modifier
                    .minimumInteractiveComponentSize()
                    .clickable { expanded = !expanded }
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                Text(
                    if (expanded) "Show less" else "Read more",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }
        if (similar.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                "Similar artists",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 8.dp)
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                similar.take(5).forEach { a ->
                    Column(
                        Modifier.weight(1f).clickable { nav.navigate(Routes.artist(a.id)) },
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        CoverArt(
                            Session.client?.coverArtUrl(a.coverArt, 200),
                            64.dp, 32.dp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            a.name,
                            style = MaterialTheme.typography.labelSmall,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}


/**
 * Album/playlist actions: download all, keep-downloaded pin, favorite
 * (albums), add to playlist. Pin sync runs on Wi-Fi; unpin never
 * deletes files.
 */
@Composable
private fun CollectionActions(
    kind: String,
    id: String,
    songs: List<Song>,
    starred: Boolean?
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var pinned by remember(kind, id) {
        mutableStateOf(
            if (kind == "album") Graph.settings.isAlbumPinned(id)
            else Graph.settings.isPlaylistPinned(id)
        )
    }
    var isStarred by remember(id, starred) { mutableStateOf(starred == true) }
    var downloading by remember { mutableStateOf(false) }
    var showAdd by remember { mutableStateOf(false) }
    val downloadedIds by Graph.downloads.downloadedIds.collectAsStateWithLifecycle()
    val downloadedCount = songs.count { it.id in downloadedIds }

    if (showAdd) {
        AddToPlaylistDialog(songs = songs, onDismiss = { showAdd = false })
    }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            FilterChip(
                selected = pinned,
                onClick = {
                    pinned = !pinned
                    if (kind == "album") Graph.settings.setAlbumPinned(id, pinned)
                    else Graph.settings.setPlaylistPinned(id, pinned)
                    if (pinned) {
                        UiEvents.show("Keeping downloaded — syncs on Wi-Fi")
                        scope.launch {
                            try { com.opus.music.data.PinSync.sync(context) }
                            catch (_: Exception) { }
                        }
                    } else {
                        Graph.downloads.setPinned(songs.map { it.id }.toSet(), false)
                        UiEvents.show("No longer kept downloaded. Files stay until storage cleanup.")
                    }
                },
                label = { Text("Keep downloaded") }
            )
            if (starred != null) {
                IconButton(onClick = {
                    val target = !isStarred
                    scope.launch {
                        try {
                            val music = Session.music ?: throw IllegalStateException("offline")
                            if (target) music.star(id) else music.unstar(id)
                            isStarred = target
                        } catch (_: Exception) {
                            try {
                                Graph.writeBack.enqueueStar(id, target)
                                isStarred = target
                                UiEvents.show("Offline — star will sync when you reconnect")
                            } catch (_: Exception) {
                                UiEvents.show("Couldn't update favorite — check connection")
                            }
                        }
                    }
                }) {
                    Icon(
                        if (isStarred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                        if (isStarred) "Remove from favorites" else "Add to favorites",
                        tint = if (isStarred) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(
                enabled = songs.isNotEmpty() && !downloading &&
                    downloadedCount < songs.size,
                onClick = {
                    downloading = true
                    scope.launch {
                        var done = 0
                        var failed = 0
                        val client = Session.client
                        if (client == null) {
                            UiEvents.show("Couldn't download — not connected")
                        } else {
                            for (song in songs) {
                                if (Graph.downloads.localUri(song.id) != null) continue
                                try {
                                    Graph.downloads.download(
                                        song,
                                        client.streamUrl(
                                            song.id,
                                            Graph.settings.getDownloadBitrate()
                                        ),
                                        pinned = pinned
                                    )
                                    done++
                                } catch (e: kotlinx.coroutines.CancellationException) {
                                    throw e
                                } catch (_: Exception) { failed++ }
                            }
                            com.opus.music.ui.DownloadEvents.bump()
                            UiEvents.show(
                                when {
                                    failed == 0 -> "Downloaded $done songs"
                                    done == 0 -> "Couldn't download — check connection"
                                    else -> "Downloaded $done songs, $failed failed"
                                }
                            )
                        }
                        downloading = false
                    }
                }
            ) {
                Icon(Icons.Filled.Download, null, modifier = Modifier.padding(end = 8.dp))
                Text(
                    when {
                        downloading -> "Downloading…"
                        songs.isNotEmpty() && downloadedCount >= songs.size -> "Downloaded"
                        downloadedCount > 0 -> "Download rest ($downloadedCount/${songs.size})"
                        else -> "Download all"
                    }
                )
            }
            if (kind == "album") {
                OutlinedButton(
                    enabled = songs.isNotEmpty(),
                    onClick = { showAdd = true }
                ) { Text("Add to playlist") }
            }
        }
    }
}

/** Artist actions: play top songs, shuffle albums' songs, radio, favorite. */
@Composable
private fun ArtistActions(
    artistId: String,
    artistName: String,
    starred: Boolean,
    nav: NavController
) {
    val scope = rememberCoroutineScope()
    var isStarred by remember(artistId, starred) { mutableStateOf(starred) }
    var busy by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch {
                    try {
                        val songs = Session.music?.search(artistName)?.song
                            .orEmpty()
                            .filter { it.artist.equals(artistName, ignoreCase = true) }
                        if (songs.isEmpty()) {
                            UiEvents.show("No songs found for $artistName")
                        } else {
                            PlayerManager.playSongs(songs, 0, Graph.downloads)
                        }
                    } catch (_: Exception) {
                        UiEvents.show("Couldn't load songs — check connection")
                    }
                    busy = false
                }
            }
        ) {
            Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.padding(end = 8.dp))
            Text("Play", maxLines = 1, softWrap = false)
        }
        OutlinedButton(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch {
                    try {
                        val songs = Session.music?.search(artistName)?.song
                            .orEmpty()
                            .filter { it.artist.equals(artistName, ignoreCase = true) }
                        val seed = songs.firstOrNull()
                        if (seed == null) {
                            UiEvents.show("No songs found for $artistName")
                        } else {
                            PlayerManager.startRadio(seed)
                        }
                    } catch (_: Exception) {
                        UiEvents.show("Couldn't start radio — check connection")
                    }
                    busy = false
                }
            }
        ) {
            Icon(Icons.Filled.Radio, null, modifier = Modifier.padding(end = 8.dp))
            Text("Radio", maxLines = 1, softWrap = false)
        }
        IconButton(onClick = {
            val target = !isStarred
            scope.launch {
                try {
                    val music = Session.music ?: throw IllegalStateException("offline")
                    if (target) music.star(artistId) else music.unstar(artistId)
                    isStarred = target
                } catch (_: Exception) {
                    try {
                        Graph.writeBack.enqueueStar(artistId, target)
                        isStarred = target
                        UiEvents.show("Offline — star will sync when you reconnect")
                    } catch (_: Exception) {
                        UiEvents.show("Couldn't update favorite — check connection")
                    }
                }
            }
        }) {
            Icon(
                if (isStarred) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                if (isStarred) "Remove artist from favorites" else "Add artist to favorites",
                tint = if (isStarred) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
