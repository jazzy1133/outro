package com.opus.music.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.data.StatsMath
import com.opus.music.data.toSong
import com.opus.music.player.PlayerManager
import com.opus.music.ui.EmptyBox
import com.opus.music.ui.Routes
import com.opus.music.ui.SectionHeader
import com.opus.music.ui.SongRow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Listening stats from on-device history: totals, tops, recent history. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(nav: NavController) {
    val candidates = remember { Graph.stats.allCandidates() }
    val history = remember { Graph.stats.history(50) }
    val totalPlays = remember { Graph.stats.totalPlays() }
    val seconds = remember { StatsMath.listeningSeconds(candidates) }
    val topArtists = remember { StatsMath.topArtists(candidates, 10) }
    val topAlbums = remember { StatsMath.topAlbums(candidates, 10) }
    val topSongs = remember { candidates.take(20) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Your listening") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        if (candidates.isEmpty() && history.isEmpty()) {
            Column(Modifier.fillMaxSize().padding(padding)) {
                EmptyBox(
                    "No listening history yet.\nPlay some songs and your stats will grow here.",
                    icon = Icons.Filled.BarChart
                )
            }
            return@Scaffold
        }
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    StatCard("$totalPlays", "plays", Modifier.weight(1f))
                    StatCard(formatListeningTime(seconds), "listened", Modifier.weight(1f))
                    StatCard("${candidates.size}", "songs", Modifier.weight(1f))
                }
                Text(
                    "Counted on this phone, including casting. A play counts after 30 seconds.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp)
                )
            }
            if (topSongs.isNotEmpty()) {
                item { SectionHeader("Top songs") }
                itemsIndexed(topSongs, key = { i, c -> "top-$i-${c.meta.id}" }) { index, c ->
                    val songs = topSongs.map { it.meta.toSong() }
                    Column {
                        SongRow(
                            song = c.meta.toSong(),
                            onClick = { PlayerManager.playSongs(songs, index, Graph.downloads) }
                        )
                        Text(
                            "${c.playCount} plays",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 80.dp, bottom = 4.dp)
                        )
                    }
                }
            }
            if (topArtists.isNotEmpty()) {
                item { SectionHeader("Top artists") }
                itemsIndexed(topArtists, key = { i, a -> "artist-$i-${a.name}" }) { _, a ->
                    NamedCountRow(a.name, "${a.plays} plays · ${a.songs} songs")
                }
            }
            if (topAlbums.isNotEmpty()) {
                item { SectionHeader("Top albums") }
                itemsIndexed(topAlbums, key = { i, a -> "album-$i-${a.name}" }) { _, a ->
                    NamedCountRow(a.name, "${a.plays} plays · ${a.songs} songs")
                }
            }
            if (history.isNotEmpty()) {
                item { SectionHeader("History") }
                itemsIndexed(history, key = { i, h -> "hist-$i-${h.first.id}-${h.second}" }) { index, (meta, ts) ->
                    val songs = history.map { it.first.toSong() }
                    Column {
                        SongRow(
                            song = meta.toSong(),
                            onClick = { PlayerManager.playSongs(songs, index, Graph.downloads) }
                        )
                        Text(
                            SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                                .format(Date(ts)),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(start = 80.dp, bottom = 4.dp)
                        )
                    }
                }
            }
            item { Spacer(Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun StatCard(value: String, label: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                value,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Text(
                label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun NamedCountRow(name: String, detail: String) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Column(Modifier.weight(1f)) {
            Text(name, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun formatListeningTime(seconds: Long): String {
    val hours = seconds / 3600
    val mins = (seconds % 3600) / 60
    return when {
        hours >= 100 -> "${hours}h"
        hours > 0 -> "${hours}h ${mins}m"
        mins > 0 -> "${mins}m"
        else -> "0m"
    }
}
