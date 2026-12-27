package com.opus.music.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.TrendingUp
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.SongMeta
import com.opus.music.mixes.SmartMixes
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import com.opus.music.ui.formatDuration
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class MixDef(
    val id: String,
    val title: String,
    val subtitle: String,
    val icon: ImageVector
)

private val MIXES = listOf(
    MixDef("heavy", "Heavy Rotation", "Your most-played tracks", Icons.Filled.TrendingUp),
    MixDef("jumpback", "Jump Back In", "Recently played", Icons.Filled.History),
    MixDef("onrepeat", "On Repeat", "Played often in the last month", Icons.Filled.Refresh),
    MixDef("forgotten", "Forgotten Favorites", "Starred songs you rarely play", Icons.Filled.Refresh),
    MixDef("loved_left", "Loved, Left Behind", "Favorites not played in 45 days", Icons.Filled.History),
    MixDef("new_favorites", "New Favorites", "Starred in the last 30 days", Icons.Filled.TrendingUp),
    MixDef("deepcuts", "Deep Cuts", "Played once or twice — rediscover them", Icons.Filled.Shuffle),
    MixDef("daily", "Daily Mix", "A fresh shuffle of your favorites, daily", Icons.Filled.Shuffle),
    MixDef("onthisday", "On This Day", "What you played on this day before", Icons.Filled.History)
)

/**
 * Smart mixes built from local listening stats: Heavy Rotation, Jump Back In,
 * Forgotten Favorites, and Daily Mix. Tapping a mix plays it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MixesScreen(nav: NavController) {
    var mixSongs by remember { mutableStateOf<Map<String, List<SongMeta>>>(emptyMap()) }
    var loading by remember { mutableStateOf(true) }

    LaunchedEffect(Unit) {
        loading = true
        // Compute off the main thread, then publish to Compose state on Main.
        val mixes: Map<String, List<SongMeta>>
        withContext(Dispatchers.IO) {
            val stats = Graph.stats
            val candidates = stats.topPlayed(500).toMutableList()
            val starredSongs = try {
                Session.music?.starred()?.song.orEmpty()
            } catch (_: Exception) { emptyList() }
            val starred = starredSongs.map { it.id }.toSet()
            // Fold in starred songs with no local plays — Forgotten
            // Favorites used to miss exactly those.
            val known = candidates.map { it.meta.id }.toSet()
            for (song in starredSongs) {
                if (song.id !in known) {
                    candidates.add(
                        com.opus.music.data.MixCandidate(
                            SongMeta(song.id, song.title, song.artist, song.album,
                                song.coverArt, song.duration, song.suffix),
                            playCount = 0, starred = true,
                            starredAtMs = SmartMixes.parseStarredAt(song.starred),
                            rating = song.userRating ?: 0
                        )
                    )
                } else {
                    val i = candidates.indexOfFirst { it.meta.id == song.id }
                    if (i >= 0) candidates[i] = candidates[i].copy(
                        starred = true,
                        starredAtMs = SmartMixes.parseStarredAt(song.starred),
                        rating = song.userRating ?: 0
                    )
                }
            }
            val now = System.currentTimeMillis()
            mixes = mapOf(
                "heavy" to SmartMixes.heavyRotation(candidates, 50),
                "jumpback" to stats.recentlyPlayed(50),
                "onrepeat" to SmartMixes.onRepeat(candidates, 50, now),
                "forgotten" to SmartMixes.forgottenFavorites(candidates, starred, 50),
                "loved_left" to SmartMixes.lovedNotPlayed(candidates, starred, 50, now),
                "new_favorites" to SmartMixes.newFavorites(candidates, 50, now),
                "deepcuts" to SmartMixes.deepCuts(
                    candidates, starred, 50, now / 86_400_000L
                ),
                "daily" to SmartMixes.dailyMix(candidates, starred, 50),
                "onthisday" to SmartMixes.onThisDay(stats.history(2000), 50, now)
            )
        }
        mixSongs = mixes
        loading = false
    }

    fun playMix(id: String) {
        val metas = mixSongs[id].orEmpty()
        if (metas.isEmpty()) return
        // Song stubs carry the real server id + metadata; playback
        // resolves the stream/download URL from the id. (The old
        // search-per-song resolution was slow and could pick wrong.)
        val songs = metas.map { meta ->
            Song(id = meta.id, title = meta.title, artist = meta.artist,
                album = meta.album, coverArt = meta.coverArt,
                duration = meta.duration, suffix = meta.suffix)
        }
        PlayerManager.playSongs(songs, 0, Graph.downloads)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Mixes") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (loading) {
            Box(Modifier.fillMaxSize().padding(padding), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Column {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Smart playlists made from your listening — they update themselves.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }
            items(MIXES) { mix ->
                val songs = mixSongs[mix.id].orEmpty()
                Card(
                    modifier = Modifier.fillMaxWidth()
                        .clickable(enabled = songs.isNotEmpty()) { playMix(mix.id) },
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            mix.icon, null,
                            modifier = Modifier.size(40.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(16.dp))
                        Column(Modifier.weight(1f)) {
                            Text(mix.title, fontWeight = FontWeight.SemiBold,
                                style = MaterialTheme.typography.titleMedium)
                            Text(mix.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                if (songs.isEmpty()) "Not enough listening history yet"
                                else "${songs.size} songs",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Icon(
                            Icons.Filled.PlayArrow,
                            if (songs.isEmpty()) "Play mix unavailable" else "Play mix",
                            tint = if (songs.isEmpty())
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            else MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(16.dp)) }
        }
    }
}
