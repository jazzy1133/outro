package com.opus.music.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.DisplayNames
import com.opus.music.data.SongMeta
import com.opus.music.data.toSong
import com.opus.music.network.Album
import com.opus.music.player.PlayerManager
import com.opus.music.ui.AlbumCard
import com.opus.music.ui.AppRouter
import com.opus.music.ui.CoverArt
import com.opus.music.ui.Routes
import com.opus.music.ui.SectionHeader
import com.opus.music.ui.cascadeItem
import com.opus.music.ui.vm.HomeViewModel
import com.opus.music.ui.vm.LoadState
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(nav: NavController) {
    val vm: HomeViewModel = viewModel()
    val railOrder = remember {
        com.opus.music.data.HomeRails.visible(
            Graph.settings.getHomeRailsOrder(),
            Graph.settings.getHomeRailsHidden()
        )
    }

    // Apple-Music pattern: no header/greeting — content first, small
    // refresh/settings icons, pull-to-refresh.
    // Pull-to-refresh resistance (1.4.8-test): the list moves only
    // 35% of the pull (distanceFraction * ~80dp threshold * 0.35),
    // brass spinner rotates/scales with the pull. M3 state drives it.
    val pullState = androidx.compose.material3.pulltorefresh.rememberPullToRefreshState()
    PullToRefreshBox(
        isRefreshing = vm.isRefreshing,
        onRefresh = { vm.refresh() },
        state = pullState,
        modifier = Modifier.fillMaxSize(),
        indicator = {
            val frac = pullState.distanceFraction.coerceIn(0f, 1.2f)
            if (frac > 0.02f || vm.isRefreshing) {
                Box(
                    Modifier.fillMaxWidth()
                        .padding(top = (8 + 28 * frac.coerceAtMost(1f)).dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.size(40.dp)
                            .clip(androidx.compose.foundation.shape.CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .graphicsLayer {
                                val sc = 0.7f + 0.3f * frac.coerceAtMost(1f)
                                scaleX = sc; scaleY = sc
                                rotationZ = if (vm.isRefreshing) 0f else frac * 270f
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        if (vm.isRefreshing) {
                            CircularProgressIndicator(
                                Modifier.size(22.dp), strokeWidth = 2.5.dp,
                                color = MaterialTheme.colorScheme.primary
                            )
                        } else {
                            Icon(
                                Icons.Filled.Refresh, "Pull to refresh",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }
        }
    ) {
        val homeListState = androidx.compose.foundation.lazy.rememberLazyListState()
        LazyColumn(
            Modifier.fillMaxSize()
                .graphicsLayer {
                    translationY = pullState.distanceFraction.coerceIn(0f, 1f) * 28.dp.toPx()
                },
            state = homeListState
        ) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    com.opus.music.ui.ShrinkingLargeTitle(
                        "Home", homeListState, Modifier.weight(1f)
                    )
                    IconButton(onClick = { vm.refresh() }, enabled = !vm.isRefreshing) {
                        Icon(Icons.Filled.Refresh, "Refresh")
                    }
                    IconButton(onClick = { nav.navigate(Routes.SETTINGS) }) {
                        Icon(Icons.Filled.Settings, "Settings")
                    }
                }
            }
            item { Box(Modifier.cascadeItem(1, "home")) { ResumeCard() } }
            item { Box(Modifier.cascadeItem(2, "home")) { HeroCard() } }
            // One shared error banner when everything failed (F7)
            // instead of four identical Retry rows.
            val rails = listOf(vm.recent, vm.newest, vm.frequent, vm.random)
            if (rails.all { it is LoadState.Err }) {
                item {
                    Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                        Text(
                            "Your server isn't answering right now.",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            "It may be waking up or the connection dropped. Retrying automatically — downloads still play from Offline.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(onClick = { vm.refresh() }) { Text("Retry") }
                    }
                }
                if (com.opus.music.data.HomeRails.JUMP_BACK in railOrder ||
                    com.opus.music.data.HomeRails.HEAVY in railOrder
                ) {
                    item { PersonalRails(railOrder) }
                }
            } else {
                railOrder.forEachIndexed { railIdx, rail ->
                    item(key = "rail-$rail") {
                      Box(Modifier.cascadeItem(3 + railIdx, "home")) {
                        when (rail) {
                            com.opus.music.data.HomeRails.RECENT ->
                                AlbumRail("Recently Added", vm.recent, nav, onOpenAll = { AppRouter.requestLibrarySection("albums") }) { vm.refresh() }
                            com.opus.music.data.HomeRails.NEWEST ->
                                AlbumRail("Newest Releases", vm.newest, nav, onOpenAll = { AppRouter.requestLibrarySection("albums") }) { vm.refresh() }
                            com.opus.music.data.HomeRails.JUMP_BACK ->
                                PersonalRail(com.opus.music.data.HomeRails.JUMP_BACK)
                            com.opus.music.data.HomeRails.HEAVY ->
                                PersonalRail(com.opus.music.data.HomeRails.HEAVY)
                            com.opus.music.data.HomeRails.MOST_PLAYED ->
                                AlbumRail("Most Played", vm.frequent, nav, onOpenAll = { AppRouter.requestLibrarySection("albums") }) { vm.refresh() }
                            com.opus.music.data.HomeRails.DISCOVER ->
                                AlbumRail("Discover", vm.random, nav, onOpenAll = { AppRouter.requestLibrarySection("albums") }) { vm.refresh() }
                            com.opus.music.data.HomeRails.STATIONS -> MadeForYouRail(nav)
                            com.opus.music.data.HomeRails.PINNED -> PinnedRail(nav)
                        }
                      }
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}


/**
 * Top Pick hero (Apple pattern): one large poster card from listening
 * stats, artwork-led with gradient scrim. Tap plays the heavy rail.
 */
@Composable
private fun HeroCard() {
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val songs = remember(resumeTick) {
        Graph.stats.topPlayed(10).map { it.meta }
            .ifEmpty { Graph.stats.recentlyPlayed(10) }
    }
    val top = songs.firstOrNull() ?: return
    val artUrl = remember(top.coverArt) {
        try { Session.client?.coverArtUrl(top.coverArt, 800) } catch (_: Exception) { null }
    }
    Column(Modifier.padding(top = 10.dp)) {
        SectionHeader("Top Pick")
        Box(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp)
                .height(380.dp)
                .clip(androidx.compose.foundation.shape.RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable {
                    PlayerManager.playSongs(
                        songs.map { it.toSong() }, 0, Graph.downloads)
                }
        ) {
            com.opus.music.ui.CoverArtFill(artUrl, 20.dp, top.coverArt)
            Box(
                Modifier.fillMaxSize().background(
                    androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.Color.Transparent,
                            androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.72f)
                        ),
                        startY = 420f
                    )
                )
            )
            // Text and buttons in ONE bottom column (1.4.7-test3):
            // the old BottomStart text + BottomEnd buttons overlapped
            // whenever the artist line ran long.
            Column(
                Modifier.align(Alignment.BottomStart).fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp)
            ) {
                Text(
                    "HEAVY ROTATION",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    DisplayNames.songTitle(top.title, top.artist),
                    style = MaterialTheme.typography.headlineMedium,
                    color = androidx.compose.ui.graphics.Color.White,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                Text(
                    DisplayNames.artistName(top.artist),
                    style = MaterialTheme.typography.bodyLarge,
                    color = androidx.compose.ui.graphics.Color.White.copy(alpha = 0.85f),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                com.opus.music.ui.LitPillButton(
                    label = "Play", icon = Icons.Filled.PlayArrow,
                    base = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    onClick = {
                        PlayerManager.playSongs(songs.map { it.toSong() }, 0, Graph.downloads)
                    }
                )
                com.opus.music.ui.LitPillButton(
                    label = "Shuffle", icon = Icons.Filled.Shuffle,
                    base = MaterialTheme.colorScheme.secondary,
                    contentColor = MaterialTheme.colorScheme.onSecondary,
                    onClick = {
                        PlayerManager.playSongs(
                            songs.map { it.toSong() }.shuffled(), 0, Graph.downloads)
                    }
                )
                }
            }
        }
    }
}

/**
 * Personal rails built from on-device listening stats: "Jump back in"
 * (recently played) and "Heavy rotation" (most played). Tapping a card
 * plays the whole rail from that song.
 */
@Composable
private fun PersonalRails(visible: List<String>) {
    if (com.opus.music.data.HomeRails.JUMP_BACK in visible) {
        PersonalRail(com.opus.music.data.HomeRails.JUMP_BACK)
    }
    if (com.opus.music.data.HomeRails.HEAVY in visible) {
        PersonalRail(com.opus.music.data.HomeRails.HEAVY)
    }
}

@Composable
private fun PersonalRail(kind: String) {
    // Re-read stats on every resume so rails aren't stale after
    // listening elsewhere (P4).
    var resumeTick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) resumeTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val songs = remember(resumeTick, kind) {
        if (kind == com.opus.music.data.HomeRails.JUMP_BACK)
            Graph.stats.recentlyPlayed(10)
        else Graph.stats.topPlayed(10).map { it.meta }
    }
    if (songs.isNotEmpty()) {
        SongRail(
            if (kind == com.opus.music.data.HomeRails.JUMP_BACK) "Recently Played"
            else "Heavy Rotation",
            songs
        )
    }
}

@Composable
private fun SongRail(title: String, songs: List<SongMeta>) {
    Column(Modifier.padding(vertical = 4.dp)) {
        SectionHeader(title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(songs, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "recent" }) { _, meta ->
                // SongMeta.coverArt is a Subsonic cover-art id; resolve to a URL.
                val artUrl = remember(meta.coverArt) {
                    try { Session.client?.coverArtUrl(meta.coverArt, 300) } catch (_: Exception) { null }
                }
                Column(
                    Modifier.width(172.dp).clickable {
                        val list = songs.map { it.toSong() }
                        PlayerManager.playSongs(list, songs.indexOf(meta), Graph.downloads)
                    }
                ) {
                    CoverArt(artUrl, 172.dp, 14.dp, coverId = meta.coverArt)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        DisplayNames.songTitle(meta.title, meta.artist),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        DisplayNames.artistName(meta.artist),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
fun AlbumRail(
    title: String,
    state: LoadState<List<Album>>,
    nav: NavController,
    onOpenAll: (() -> Unit)? = null,
    onRetry: () -> Unit
) {
    when (state) {
        is LoadState.Loading -> Column(Modifier.padding(vertical = 4.dp)) {
            // Skeleton rail (F7): placeholder cards hold the layout
            // instead of rails popping in with a jump.
            SectionHeader(title, onAction = onOpenAll)
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                userScrollEnabled = false
            ) {
                items(3) {
                    Column(Modifier.width(172.dp)) {
                        CoverArt(null, 172.dp, 14.dp)
                        Spacer(Modifier.height(8.dp))
                        Box(
                            Modifier.width(110.dp).height(14.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                        Spacer(Modifier.height(6.dp))
                        Box(
                            Modifier.width(70.dp).height(12.dp)
                                .clip(androidx.compose.foundation.shape.RoundedCornerShape(4.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant)
                        )
                    }
                }
            }
        }
        is LoadState.Err -> Column(Modifier.padding(vertical = 4.dp)) {
            SectionHeader(title)
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Couldn't load this section.", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                OutlinedButton(onClick = onRetry) { Text("Retry") }
            }
        }
        is LoadState.Ok -> if (state.data.isNotEmpty()) {
            Column(Modifier.padding(vertical = 4.dp)) {
                SectionHeader(title, onAction = onOpenAll)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    itemsIndexed(state.data, key = { i, it -> "$i-${it.id}" }, contentType = { _, _ -> "album" }) { _, album ->
                        AlbumCard(album, onClick = { nav.navigate(Routes.album(album.id)) }, cardSize = 172.dp)
                    }
                }
            }
        }
    }
}

/**
 * Continue-listening card (P4): shown when a queue exists but is
 * paused, above the rails.
 */
@Composable
private fun ResumeCard() {
    val queue by PlayerManager.queueSongs.collectAsStateWithLifecycle()
    val currentId by PlayerManager.currentSongId.collectAsStateWithLifecycle()
    val isPlaying by PlayerManager.isPlaying.collectAsStateWithLifecycle()
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    val song = queue.firstOrNull { it.id == currentId } ?: return
    if (isPlaying || castState is com.opus.music.cast.CastState.Casting) return
    Row(
        Modifier.fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { PlayerManager.togglePlayPause() }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(Session.client?.coverArtUrl(song.coverArt, 200), 52.dp, 8.dp, coverId = song.coverArt)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Continue listening",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                song.artist.orEmpty(), maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        IconButton(onClick = { PlayerManager.togglePlayPause() }) {
            Icon(
                Icons.Filled.PlayArrow, "Resume ${song.title}",
                tint = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

/**
 * Stations survive as artwork cards in "Made for You" (Apple pattern),
 * not chips. Tap starts the station; chevron opens Mixes.
 */
@Composable
private fun MadeForYouRail(nav: NavController) {
    val scope = rememberCoroutineScope()
    var starting by remember { mutableStateOf<String?>(null) }
    val stations = listOf(
        Triple("library", "Library Radio", "Everything, shuffled"),
        Triple("loved", "Loved Radio", "Your favorites"),
        Triple("heavy", "Heavy Radio", "Most played"),
        Triple("deep", "Deep Cuts", "Rarely heard"),
        Triple("time", "Time Travel", "Forgotten gems"),
        Triple("album", "Random Album", "One full album")
    )
    val tones = listOf(
        MaterialTheme.colorScheme.primaryContainer,
        MaterialTheme.colorScheme.secondaryContainer,
        MaterialTheme.colorScheme.tertiaryContainer
    )
    Column(Modifier.padding(vertical = 4.dp)) {
        SectionHeader("Made for You", onAction = { nav.navigate(Routes.MIXES) })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(stations, key = { _, it -> it.first }) { index, (kind, label, subtitle) ->
                Column(
                    Modifier.width(172.dp).clickable(enabled = starting == null) {
                        starting = kind
                        scope.launch {
                            val songs = try {
                                com.opus.music.player.RadioEngine.station(kind)
                            } catch (_: Exception) { emptyList() }
                            starting = null
                            if (songs.isNotEmpty()) {
                                PlayerManager.playSongs(songs, 0, Graph.downloads)
                            } else {
                                com.opus.music.ui.UiEvents.show(
                                    "Couldn't start $label — server may be slow, try again"
                                )
                            }
                        }
                    }
                ) {
                    Box(
                        Modifier.width(172.dp).height(172.dp)
                            .clip(androidx.compose.foundation.shape.RoundedCornerShape(14.dp))
                            .background(tones[index % tones.size]),
                        contentAlignment = Alignment.Center
                    ) {
                        if (starting == kind) {
                            CircularProgressIndicator(Modifier.width(28.dp).height(28.dp))
                        } else {
                            Icon(
                                Icons.Filled.Radio, null,
                                modifier = Modifier.width(52.dp).height(52.dp),
                                tint = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge)
                    Text(subtitle, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

/** Keep-downloaded pins, one tap from Home (and Android Auto). */
@Composable
private fun PinnedRail(nav: NavController) {
    var albums by remember { mutableStateOf<List<Album>>(emptyList()) }
    var playlists by remember {
        mutableStateOf<List<com.opus.music.network.Playlist>>(emptyList())
    }
    LaunchedEffect(Unit) {
        val music = Session.music ?: return@LaunchedEffect
        val albumIds = Graph.settings.pinnedAlbumIds()
        val playlistIds = Graph.settings.pinnedPlaylistIds()
        if (albumIds.isEmpty() && playlistIds.isEmpty()) return@LaunchedEffect
        try {
            if (albumIds.isNotEmpty()) {
                albums = music.albumList("alphabeticalByName", 500)
                    .filter { it.id in albumIds }
            }
        } catch (_: Exception) { }
        try {
            if (playlistIds.isNotEmpty()) {
                playlists = music.playlists().filter { it.id in playlistIds }
            }
        } catch (_: Exception) { }
    }
    if (albums.isEmpty() && playlists.isEmpty()) return
    Column(Modifier.padding(vertical = 4.dp)) {
        SectionHeader("Pinned", onAction = { AppRouter.requestLibrarySection("albums") })
        LazyRow(
            contentPadding = PaddingValues(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            itemsIndexed(albums, key = { i, it -> "pa-$i-${it.id}" }) { _, album ->
                AlbumCard(album, onClick = { nav.navigate(Routes.album(album.id)) }, cardSize = 172.dp)
            }
            itemsIndexed(playlists, key = { i, it -> "pp-$i-${it.id}" }) { _, playlist ->
                Column(
                    Modifier.width(172.dp).clickable {
                        nav.navigate(Routes.playlist(playlist.id))
                    }
                ) {
                    CoverArt(
                        Session.client?.coverArtUrl(playlist.coverArt, 300),
                        172.dp, 14.dp, coverId = playlist.coverArt
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        playlist.name, maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Playlist · ${playlist.songCount} songs", maxLines = 1,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}
