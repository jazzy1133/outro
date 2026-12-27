package com.opus.music.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.opus.music.Session
import com.opus.music.network.Playlist
import com.opus.music.network.Song
import kotlinx.coroutines.launch

/**
 * Add songs to an existing playlist, or create a new one with them.
 * Failures surface as snackbars — never silent.
 */
@Composable
fun AddToPlaylistDialog(
    songs: List<Song>,
    playerOnly: Boolean = false,
    onDismiss: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var playlists by remember { mutableStateOf<List<Playlist>?>(null) }
    var loadFailed by remember { mutableStateOf(false) }
    var newName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        try {
            playlists = Session.music?.playlists().orEmpty()
        } catch (_: Exception) {
            loadFailed = true
            playlists = emptyList()
        }
    }

    fun finish(message: String) {
        UiEvents.show(message, playerOnly = playerOnly)
        onDismiss()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to playlist") },
        text = {
            Column {
                Text(
                    if (songs.size == 1) songs.first().title
                    else "${songs.size} songs",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                when {
                    playlists == null -> Row(
                        Modifier.fillMaxWidth().padding(vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator()
                        Spacer(Modifier.padding(horizontal = 8.dp))
                        Text("Loading playlists…")
                    }
                    loadFailed -> Text(
                        "Couldn't load playlists — check connection. " +
                            "You can still create a new one below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.error
                    )
                    playlists!!.isEmpty() -> Text(
                        "No playlists yet. Create your first one below.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> LazyColumn(Modifier.heightIn(max = 280.dp)) {
                        items(playlists!!, key = { it.id }) { playlist ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable(enabled = !busy) {
                                        busy = true
                                        scope.launch {
                                            try {
                                                Session.music?.updatePlaylist(
                                                    playlist.id,
                                                    add = songs.map { it.id }
                                                )
                                                finish("Added to ${playlist.name}")
                                            } catch (_: Exception) {
                                                busy = false
                                                UiEvents.show(
                                                    "Couldn't add to ${playlist.name} — check connection",
                                                    playerOnly = playerOnly
                                                )
                                            }
                                        }
                                    }
                                    .heightIn(min = 48.dp)
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(playlist.name, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${playlist.songCount} songs",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                OutlinedTextField(
                    value = newName,
                    onValueChange = { newName = it },
                    label = { Text("New playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = newName.isNotBlank() && !busy && songs.isNotEmpty(),
                onClick = {
                    busy = true
                    val name = newName.trim()
                    scope.launch {
                        try {
                            Session.music?.createPlaylist(name, songs.map { it.id })
                            finish("Created playlist $name")
                        } catch (_: Exception) {
                            busy = false
                            UiEvents.show(
                                "Couldn't create playlist — check connection",
                                playerOnly = playerOnly
                            )
                        }
                    }
                }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

/** Create an empty playlist (Library) or one from [songs] (save queue). */
@Composable
fun CreatePlaylistDialog(
    title: String,
    songs: List<Song> = emptyList(),
    playerOnly: Boolean = false,
    onDismiss: () -> Unit,
    onCreated: () -> Unit = {}
) {
    val scope = rememberCoroutineScope()
    var name by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                if (songs.isNotEmpty()) {
                    Text(
                        "${songs.size} songs will be added.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Playlist name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = name.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    val clean = name.trim()
                    scope.launch {
                        try {
                            Session.music?.createPlaylist(clean, songs.map { it.id })
                            UiEvents.show("Created playlist $clean", playerOnly = playerOnly)
                            onCreated()
                            onDismiss()
                        } catch (_: Exception) {
                            busy = false
                            UiEvents.show(
                                "Couldn't create playlist — check connection",
                                playerOnly = playerOnly
                            )
                        }
                    }
                }
            ) { Text("Create") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
