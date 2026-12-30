package com.opus.music.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.DownloadInfo
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import com.opus.music.ui.AddToPlaylistDialog
import com.opus.music.ui.CoverArt
import com.opus.music.ui.UiEvents
import com.opus.music.ui.EmptyBox
import com.opus.music.ui.SectionHeader
import com.opus.music.ui.vm.DownloadsViewModel

private fun DownloadInfo.toSong(): Song = Song(
    id = id,
    title = title,
    artist = artist,
    album = album,
    coverArt = coverArt,
    duration = duration,
    suffix = fileName.substringAfterLast('.', "mp3")
)

private val SORT_OPTIONS = listOf("recent", "title", "artist", "album")

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun DownloadsScreen(nav: NavController) {
    val vm: DownloadsViewModel = viewModel()
    val allItems by vm.items.collectAsStateWithLifecycle()
    val activeDownloads by Graph.downloads.activeDownloads.collectAsStateWithLifecycle()
    val downloadProgress by Graph.downloads.downloadProgress.collectAsStateWithLifecycle()
    var sort by rememberSaveable { mutableStateOf("recent") }
    var sortMenu by remember { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAddToPlaylist by remember { mutableStateOf(false) }

    // Refresh when a download finishes (auto-download included) so the
    // list and in-progress section stay truthful.
    LaunchedEffect(activeDownloads) { vm.refresh() }

    val items = remember(allItems, sort, vm.pendingDeleteId, query) {
        val q = query.trim().lowercase()
        val visible = allItems.filter { it.id != vm.pendingDeleteId }
            .filter { q.isEmpty() || it.title.lowercase().contains(q) ||
                it.artist.orEmpty().lowercase().contains(q) ||
                it.album.orEmpty().lowercase().contains(q) }
        when (sort) {
            "title" -> visible.sortedBy { it.title.lowercase() }
            "artist" -> visible.sortedWith(
                compareBy({ it.artist.orEmpty().lowercase() }, { it.title.lowercase() })
            )
            "album" -> visible.sortedWith(
                compareBy({ it.album.orEmpty().lowercase() }, { it.title.lowercase() })
            )
            // Truly newest first (repository list is title-sorted).
            else -> visible.sortedWith(
                compareByDescending<DownloadInfo> { it.downloadedAt }
                    .thenBy { it.title.lowercase() }
            )
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Offline", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall) },
                actions = { Text(vm.totalSize, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(end = 16.dp)) }
            )
        }
    ) { padding ->
        if (items.isEmpty() && activeDownloads.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EmptyBox(
                    "No downloads yet.\nUse the ••• menu on any song to download it for offline listening.",
                    icon = Icons.Filled.Download
                )
            }
        } else {
            Column(Modifier.fillMaxSize().padding(padding)) {
            if (allItems.isNotEmpty()) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    placeholder = { Text("Search downloads") },
                    leadingIcon = { Icon(Icons.Filled.Search, null) },
                    trailingIcon = if (query.isNotEmpty()) {
                        { IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Close, "Clear search") } }
                    } else null,
                    singleLine = true
                )
            }
            if (selected.isNotEmpty()) {
                val chosen = items.filter { it.id in selected }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { selected = emptySet() }) {
                        Icon(Icons.Filled.Close, "Clear selection")
                    }
                    Text("${selected.size} selected", Modifier.weight(1f))
                    IconButton(onClick = {
                        chosen.reversed().forEach { PlayerManager.playNext(it.toSong(), Graph.downloads) }
                        UiEvents.show("Playing next: ${chosen.size} songs")
                        selected = emptySet()
                    }) { Icon(Icons.Filled.QueueMusic, "Play selected next") }
                    IconButton(onClick = { showAddToPlaylist = true }) {
                        Icon(Icons.Filled.PlaylistAdd, "Add selected to playlist")
                    }
                    IconButton(onClick = {
                        chosen.forEach { vm.delete(it.id) }
                        com.opus.music.ui.DownloadEvents.bump()
                        UiEvents.show("Removed ${chosen.size} downloads")
                        selected = emptySet()
                    }) { Icon(Icons.Filled.Delete, "Delete selected downloads") }
                }
            }
            if (items.isEmpty() && query.isNotBlank()) {
                EmptyBox("No downloads match \"$query\".", icon = Icons.Filled.Search)
            }
            LazyColumn(Modifier.fillMaxSize()) {
                if (activeDownloads.isNotEmpty()) {
                    item { SectionHeader("Downloading") }
                    itemsIndexed(activeDownloads.toList()) { _, id ->
                        val known = allItems.firstOrNull { it.id == id }
                            ?: PlayerManager.queueSongs.value.firstOrNull { it.id == id }
                                ?.let {
                                    DownloadInfo(
                                        id = it.id, title = it.title,
                                        artist = it.artist, album = it.album,
                                        coverArt = it.coverArt, duration = it.duration
                                    )
                                }
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverArt(Session.client?.coverArtUrl(known?.coverArt, 200), 52.dp, 8.dp, coverId = known?.coverArt)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    known?.title ?: "Downloading…",
                                    maxLines = 1, overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    known?.artist.orEmpty(),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            // Determinate download ring (1.4.8-test)
                            // when the server gave a content length.
                            val frac = downloadProgress[id]
                            if (frac != null) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    CircularProgressIndicator(
                                        progress = { frac },
                                        modifier = Modifier.width(26.dp),
                                        strokeWidth = 3.dp,
                                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                    Text(
                                        "${(frac * 100).toInt()}%",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                            } else {
                                CircularProgressIndicator(Modifier.width(22.dp), strokeWidth = 2.5.dp)
                            }
                        }
                    }
                }
                if (items.isNotEmpty()) {
                    item {
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            FilledTonalButton(onClick = {
                                PlayerManager.playSongs(items.map { it.toSong() }, 0, Graph.downloads)
                            }) {
                                Icon(Icons.Filled.PlayArrow, null, modifier = Modifier.padding(end = 8.dp))
                                Text("Play", maxLines = 1, softWrap = false)
                            }
                            OutlinedButton(onClick = {
                                PlayerManager.playSongs(
                                    items.map { it.toSong() }.shuffled(), 0, Graph.downloads
                                )
                            }) {
                                Icon(Icons.Filled.Shuffle, null, modifier = Modifier.padding(end = 8.dp))
                                Text("Shuffle", maxLines = 1, softWrap = false)
                            }
                            Spacer(Modifier.weight(1f))
                            Column {
                                IconButton(onClick = { sortMenu = true }) {
                                    Icon(Icons.Filled.MoreVert, "Sort downloads")
                                }
                                DropdownMenu(
                                    expanded = sortMenu,
                                    onDismissRequest = { sortMenu = false }
                                ) {
                                    SORT_OPTIONS.forEach { option ->
                                        DropdownMenuItem(
                                            text = {
                                                Text(
                                                    when (option) {
                                                        "recent" -> "Recently added"
                                                        "title" -> "Title"
                                                        "artist" -> "Artist"
                                                        else -> "Album"
                                                    } + if (sort == option) "  ✓" else ""
                                                )
                                            },
                                            onClick = {
                                                sort = option
                                                sortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(items, key = { i, info -> "$i-${info.id}" }) { index, info ->
                        Row(
                            Modifier.fillMaxWidth()
                                .combinedClickable(
                                    onClick = {
                                        if (selected.isNotEmpty()) {
                                            selected = if (info.id in selected) selected - info.id
                                                else selected + info.id
                                        } else {
                                            val songs = items.map { it.toSong() }
                                            PlayerManager.playSongs(songs, index, Graph.downloads)
                                        }
                                    },
                                    onLongClick = {
                                        selected = if (info.id in selected) selected - info.id
                                            else selected + info.id
                                    }
                                )
                                .padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (selected.isNotEmpty()) {
                                Checkbox(
                                    checked = info.id in selected,
                                    onCheckedChange = {
                                        selected = if (info.id in selected) selected - info.id
                                            else selected + info.id
                                    }
                                )
                            }
                            CoverArt(Session.client?.coverArtUrl(info.coverArt, 200), 52.dp, 8.dp, coverId = info.coverArt)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(info.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    listOfNotNull(
                                        info.artist?.takeIf { it.isNotBlank() },
                                        if (info.pinned) "Kept downloaded" else null,
                                        if (info.auto && !info.pinned) "Auto" else null
                                    ).joinToString(" · "),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(onClick = { vm.deleteWithUndo(info) }) {
                                Icon(Icons.Filled.Delete, "Remove download ${info.title}")
                            }
                        }
                    }
                }
            }
            }
        }
    }
    if (showAddToPlaylist) {
        AddToPlaylistDialog(
            songs = items.filter { it.id in selected }.map { it.toSong() },
            onDismiss = { showAddToPlaylist = false; selected = emptySet() }
        )
    }
}
