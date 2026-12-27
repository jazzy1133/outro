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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import com.opus.music.lyrics.LyricsCandidate
import com.opus.music.ui.UiEvents
import kotlinx.coroutines.launch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.opus.music.Graph
import com.opus.music.lyrics.LrcParser
import com.opus.music.lyrics.LyricsData
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import com.opus.music.ui.vm.PlaybackPosition
import kotlinx.coroutines.flow.StateFlow

/**
 * Synced-lyrics section for the full player. Auto-scrolls to the current
 * line; tapping a line seeks. Falls back to plain lyrics text, or a quiet
 * "no lyrics" note when nothing is found.
 *
 * Phase C4: the section takes the isolated position FLOW, not a position
 * value — the header never recomposes on ticks, and the current line is
 * a derivedStateOf so lineAt only re-runs when the line actually changes.
 * Phase E3: the expand button opens the same lyrics full-screen.
 */
@Composable
fun LyricsSection(
    song: Song,
    position: StateFlow<PlaybackPosition>,
    modifier: Modifier = Modifier
) {
    var data by remember(song.id) { mutableStateOf<LyricsData?>(null) }
    var loading by remember(song.id) { mutableStateOf(true) }
    var expanded by remember(song.id) { mutableStateOf(true) }
    var fullScreen by remember(song.id) { mutableStateOf(false) }
    var offsetMs by remember(song.id) {
        mutableStateOf(try { Graph.lyrics.offsetMs(song.id) } catch (_: Exception) { 0L })
    }
    var showManualSearch by remember(song.id) { mutableStateOf(false) }
    var headerMenu by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    if (showManualSearch) {
        ManualLyricsDialog(
            song = song,
            onDismiss = { showManualSearch = false },
            onPicked = { picked ->
                data = picked
                loading = false
                showManualSearch = false
            }
        )
    }

    LaunchedEffect(song.id) {
        loading = true
        data = try { Graph.lyrics.getLyrics(song) } catch (_: Exception) { null }
        loading = false
    }

    if (fullScreen) {
        FullLyricsDialog(
            song = song,
            data = data,
            position = position,
            onDismiss = { fullScreen = false }
        )
    }

    Column(modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                "Lyrics",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (data != null && data!!.source != "none") {
                    Text(
                        when (data!!.source) {
                            "manual" -> "manual"
                            "server" -> "server"
                            else -> if (data!!.synced) "synced" else "plain"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(end = 4.dp)
                    )
                }
                Box {
                    IconButton(onClick = { headerMenu = true }) {
                        Icon(Icons.Filled.MoreVert, "Lyrics options")
                    }
                    DropdownMenu(expanded = headerMenu, onDismissRequest = { headerMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("Search lyrics manually") },
                            onClick = { headerMenu = false; showManualSearch = true }
                        )
                        DropdownMenuItem(
                            text = { Text("Reset lyrics (fetch again)") },
                            onClick = {
                                headerMenu = false
                                scope.launch {
                                    loading = true
                                    try { Graph.lyrics.clearCached(song.id) } catch (_: Exception) { }
                                    data = try { Graph.lyrics.getLyrics(song) }
                                    catch (_: Exception) { null }
                                    loading = false
                                }
                            }
                        )
                    }
                }
                if (data != null && (data!!.synced || !data!!.plainText.isNullOrBlank())) {
                    IconButton(onClick = { fullScreen = true }) {
                        Icon(Icons.Filled.OpenInFull, "Full-screen lyrics")
                    }
                }
                IconButton(onClick = { expanded = !expanded }) {
                    Icon(
                        if (expanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        if (expanded) "Collapse lyrics" else "Expand lyrics"
                    )
                }
            }
        }

        if (!expanded) return@Column

        when {
            loading -> {
                Box(
                    Modifier.fillMaxWidth().height(120.dp),
                    contentAlignment = Alignment.Center
                ) { CircularProgressIndicator() }
            }
            data == null || (!data!!.synced && data!!.plainText.isNullOrBlank()) -> {
                Column {
                    Text(
                        "No lyrics found for this song.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                    OutlinedButton(onClick = { showManualSearch = true }) {
                        Icon(Icons.Filled.Search, null,
                            modifier = Modifier.padding(end = 8.dp))
                        Text("Search manually")
                    }
                }
            }
            data!!.synced -> {
                SyncedLyricsView(data!!.lines, position, offsetMs = offsetMs)
                OffsetRow(offsetMs) { next ->
                    offsetMs = next
                    try { Graph.lyrics.setOffsetMs(song.id, next) } catch (_: Exception) { }
                }
            }
            else -> {
                Text(
                    data!!.plainText.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 320.dp)
                        .verticalScroll(rememberScrollState())
                        .padding(vertical = 4.dp)
                )
            }
        }
    }
}

@Composable
private fun SyncedLyricsView(
    lines: List<com.opus.music.lyrics.LyricLine>,
    position: StateFlow<PlaybackPosition>,
    large: Boolean = false,
    offsetMs: Long = 0L
) {
    val posState = position.collectAsStateWithLifecycle()
    // derivedStateOf: the binary search re-runs only when the current
    // line actually flips, not on every 400 ms tick.
    val current by remember(lines, offsetMs) {
        derivedStateOf {
            LrcParser.lineAt(lines, (posState.value.positionMs - offsetMs).coerceAtLeast(0))
        }
    }
    val listState = rememberLazyListState()

    // Auto-scroll pause (F6): a user drag suspends sync for 6 s so
    // reading ahead isn't fought; a chip resumes immediately.
    var pausedUntil by remember { mutableLongStateOf(0L) }
    var showResume by remember { mutableStateOf(false) }
    LaunchedEffect(listState.isScrollInProgress) {
        if (listState.isScrollInProgress) {
            pausedUntil = System.currentTimeMillis() + 6_000
        }
    }
    LaunchedEffect(pausedUntil) {
        if (pausedUntil > System.currentTimeMillis()) {
            showResume = true
            kotlinx.coroutines.delay(pausedUntil - System.currentTimeMillis())
            showResume = false
        } else {
            showResume = false
        }
    }

    LaunchedEffect(current, pausedUntil) {
        if (current >= 0 && System.currentTimeMillis() >= pausedUntil) {
            try { listState.animateScrollToItem((current - 2).coerceAtLeast(0)) }
            catch (_: Exception) { }
        }
    }

    Box {
    LazyColumn(
        state = listState,
        modifier = if (large) Modifier.fillMaxSize()
        else Modifier.fillMaxWidth().heightIn(max = 360.dp),
        verticalArrangement = Arrangement.spacedBy(if (large) 14.dp else 10.dp)
    ) {
        itemsIndexed(lines, key = { i, l -> "$i-${l.timeMs}" }) { i, line ->
            val active = i == current
            val past = i < current
            Text(
                line.text,
                style = when {
                    active && large -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                    active -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold)
                    large -> MaterialTheme.typography.titleLarge
                    else -> MaterialTheme.typography.bodyLarge
                },
                color = when {
                    active -> MaterialTheme.colorScheme.primary
                    past -> MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                },
                textAlign = TextAlign.Start,
                modifier = Modifier.fillMaxWidth()
                    .clickable { PlayerManager.seekTo((line.timeMs + offsetMs).coerceAtLeast(0)) }
                    .heightIn(min = 40.dp)
                    .padding(vertical = 6.dp)
                    .wrapContentHeight(Alignment.CenterVertically)
            )
        }
        item { Spacer(Modifier.height(8.dp)) }
    }
    if (showResume) {
        Surface(
            onClick = {
                pausedUntil = 0L
                showResume = false
            },
            shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 8.dp)
        ) {
            Text(
                "Resume sync",
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
            )
        }
    }
    }
}

/** Full-screen lyrics (E3): same data, same tap-to-seek, large type. */
@Composable
private fun FullLyricsDialog(
    song: Song,
    data: LyricsData?,
    position: StateFlow<PlaybackPosition>,
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.fillMaxSize().padding(24.dp)) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(song.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold, maxLines = 1)
                        Text(song.artist ?: "",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Filled.Close, "Close lyrics")
                    }
                }
                Spacer(Modifier.height(16.dp))
                when {
                    data == null -> Box(Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                    data.synced -> SyncedLyricsView(data.lines, position, large = true)
                    else -> Text(
                        data.plainText.orEmpty(),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.fillMaxSize()
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }
}


/** ±0.5 s sync offset stepper; persisted per song. */
@Composable
private fun OffsetRow(offsetMs: Long, onChange: (Long) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            "Lyrics timing",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = { onChange((offsetMs - 500).coerceAtLeast(-10_000)) }) {
                Text("−0.5s")
            }
            Text(
                if (offsetMs == 0L) "In sync"
                else "%+.1fs".format(offsetMs / 1000.0),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            TextButton(onClick = { onChange((offsetMs + 500).coerceAtMost(10_000)) }) {
                Text("+0.5s")
            }
            if (offsetMs != 0L) {
                TextButton(onClick = { onChange(0L) }) { Text("Reset") }
            }
        }
    }
}

/** Manual LRCLIB search: edit title/artist, pick the right result. */
@Composable
private fun ManualLyricsDialog(
    song: Song,
    onDismiss: () -> Unit,
    onPicked: (LyricsData) -> Unit
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf(song.title) }
    var artist by remember { mutableStateOf(song.artist.orEmpty()) }
    var results by remember { mutableStateOf<List<LyricsCandidate>?>(null) }
    var searching by remember { mutableStateOf(false) }

    fun search() {
        if (title.isBlank() || searching) return
        searching = true
        scope.launch {
            results = try { Graph.lyrics.searchCandidates(title, artist) }
            catch (_: Exception) { emptyList() }
            searching = false
        }
    }
    LaunchedEffect(Unit) { search() }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Search lyrics manually") },
        text = {
            Column {
                OutlinedTextField(
                    value = title, onValueChange = { title = it },
                    label = { Text("Title") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = artist, onValueChange = { artist = it },
                    label = { Text("Artist") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { search() },
                    enabled = !searching && title.isNotBlank()
                ) {
                    Icon(Icons.Filled.Search, null, modifier = Modifier.padding(end = 8.dp))
                    Text(if (searching) "Searching…" else "Search")
                }
                Spacer(Modifier.height(12.dp))
                when {
                    searching && results == null -> Row(
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.padding(horizontal = 8.dp))
                        Text("Searching LRCLIB…")
                    }
                    results != null && results!!.isEmpty() -> Text(
                        "No results. Try a shorter title, or the artist's " +
                            "name in the other script (Roman / Gurmukhi).",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    results != null -> LazyColumn(Modifier.heightIn(max = 300.dp)) {
                        itemsIndexed(results!!, key = { i, c -> "$i-${c.title}-${c.artist}" }) { _, c ->
                            Column(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        val data = try {
                                            Graph.lyrics.applyManual(song.id, c)
                                        } catch (_: Exception) { null }
                                        if (data != null) onPicked(data)
                                        else UiEvents.show(
                                            "Couldn't save those lyrics",
                                            playerOnly = true
                                        )
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 8.dp)
                            ) {
                                Text(c.title, maxLines = 1,
                                    style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    listOfNotNull(
                                        c.artist.takeIf { it.isNotBlank() },
                                        c.album?.takeIf { it.isNotBlank() },
                                        if (c.durationSec > 0)
                                            "%d:%02d".format(c.durationSec / 60, c.durationSec % 60)
                                        else null,
                                        if (c.synced) "synced" else "plain"
                                    ).joinToString(" • "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
