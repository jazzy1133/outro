package com.opus.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.player.PlayerManager
import com.opus.music.ui.AlbumCard
import com.opus.music.ui.ArtistRow
import com.opus.music.ui.EmptyBox
import com.opus.music.ui.ErrorBox
import com.opus.music.ui.LoadingBox
import com.opus.music.ui.Routes
import com.opus.music.ui.SectionHeader
import com.opus.music.ui.SongRow
import com.opus.music.ui.components.OpusTextField
import com.opus.music.ui.vm.LoadState
import com.opus.music.ui.vm.SearchViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: NavController) {
    val vm: SearchViewModel = viewModel()
    var recents by remember { mutableStateOf(Graph.settings.getRecentSearches()) }
    LaunchedEffect(vm.results, vm.query) {
        if (vm.results is LoadState.Ok && vm.query.trim().length >= 2) {
            kotlinx.coroutines.delay(800)
            Graph.settings.addRecentSearch(vm.query); recents = Graph.settings.getRecentSearches()
        }
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text("Search", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineSmall) }) }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            OpusTextField(
                value = vm.query,
                onValueChange = vm::onQueryChange,
                label = "Search",
                placeholder = "Artists, albums, songs...",
                singleLine = true,
                trailingContent = if (vm.query.isNotEmpty()) {
                    {
                        IconButton(onClick = { vm.onQueryChange("") }) {
                            Icon(Icons.Filled.Clear, "Clear search")
                        }
                    }
                } else null,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )

            when (val r = vm.results) {
                null -> {
                    if (recents.isEmpty()) EmptyBox("Search your whole music library.")
                    else Column(Modifier.padding(horizontal = 16.dp)) {
                        SectionHeader("Recent searches", actionLabel = "Clear", onAction = {
                            Graph.settings.clearRecentSearches(); recents = emptyList()
                        })
                        recents.forEach { q ->
                            Row(Modifier.fillMaxWidth().clickable { vm.onQueryChange(q) }
                                .padding(vertical = 12.dp)) {
                                Text(q, style = MaterialTheme.typography.bodyLarge)
                            }
                        }
                    }
                }
                is LoadState.Loading -> LoadingBox()
                is LoadState.Err -> {
                    // Offline fallback (F7): downloaded matches still show.
                    if (vm.offlineMatches.isEmpty()) {
                        ErrorBox(r.message) { vm.onQueryChange(vm.query) }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            item {
                                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                                    Text(
                                        "Couldn't reach your server — showing downloads.",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    OutlinedButton(onClick = { vm.onQueryChange(vm.query) }) {
                                        Text("Retry")
                                    }
                                }
                            }
                            item { SectionHeader("Offline") }
                            itemsIndexed(vm.offlineMatches, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "song" }) { _, song ->
                                SongRow(
                                    song = song,
                                    onClick = {
                                        PlayerManager.playSongs(
                                            vm.offlineMatches,
                                            vm.offlineMatches.indexOf(song),
                                            Graph.downloads
                                        )
                                    }
                                )
                            }
                        }
                    }
                }
                is LoadState.Ok -> {
                    val res = r.data
                    if (res.artist.isEmpty() && res.album.isEmpty() && res.song.isEmpty()) {
                        if (vm.offlineMatches.isEmpty()) {
                            EmptyBox("No results for \"${vm.query}".trim() + "\"")
                        } else {
                            LazyColumn(Modifier.fillMaxSize()) {
                                item { SectionHeader("Offline") }
                                itemsIndexed(vm.offlineMatches, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "song" }) { _, song ->
                                    SongRow(
                                        song = song,
                                        onClick = {
                                            PlayerManager.playSongs(
                                                vm.offlineMatches,
                                                vm.offlineMatches.indexOf(song),
                                                Graph.downloads
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    } else {
                        LazyColumn(Modifier.fillMaxSize()) {
                            if (res.song.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        "Songs",
                                        actionLabel = if (res.song.size >= 25) "See all" else null,
                                        onAction = { vm.seeAll("songs") }
                                    )
                                }
                                itemsIndexed(res.song, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "song" }) { _, song ->
                                    SongRow(
                                        song = song,
                                        onClick = { PlayerManager.playSongs(res.song, res.song.indexOf(song), Graph.downloads) },
                                        onGoAlbum = song.albumId?.let { id -> { nav.navigate(Routes.album(id)) } },
                                        onGoArtist = song.artistId?.let { id -> { nav.navigate(Routes.artist(id)) } }
                                    )
                                }
                            }
                            if (res.album.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        "Albums",
                                        actionLabel = if (res.album.size >= 8) "See all" else null,
                                        onAction = { vm.seeAll("albums") }
                                    )
                                }
                                item {
                                    LazyRow(
                                        contentPadding = PaddingValues(horizontal = 16.dp),
                                        horizontalArrangement = Arrangement.spacedBy(14.dp)
                                    ) {
                                        itemsIndexed(res.album, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "album" }) { _, album ->
                                            AlbumCard(album, onClick = { nav.navigate(Routes.album(album.id)) })
                                        }
                                    }
                                }
                            }
                            if (res.artist.isNotEmpty()) {
                                item {
                                    SectionHeader(
                                        "Artists",
                                        actionLabel = if (res.artist.size >= 8) "See all" else null,
                                        onAction = { vm.seeAll("artists") }
                                    )
                                }
                                itemsIndexed(res.artist, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "artist" }) { _, artist ->
                                    ArtistRow(artist) { nav.navigate(Routes.artist(artist.id)) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
