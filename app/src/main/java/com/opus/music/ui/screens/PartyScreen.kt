package com.opus.music.ui.screens

import android.widget.Toast
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.opus.music.network.Song
import com.opus.music.party.PartyQr
import com.opus.music.party.PartySession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PartyScreen(nav: NavController) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by PartySession.active.collectAsStateWithLifecycle()
    val url by PartySession.url.collectAsStateWithLifecycle()
    val version by PartySession.version.collectAsStateWithLifecycle()
    var maxAdds by remember { mutableIntStateOf(3) }
    var voting by remember { mutableStateOf(true) }
    var partyName by remember { mutableStateOf(PartySession.partyName) }
    var autoDj by remember { mutableStateOf(PartySession.autoDjEnabled) }
    var autoDjThreshold by remember { mutableIntStateOf(PartySession.autoDjThreshold) }

    // Refresh queue view when the session bumps its version.
    @Suppress("UNUSED_EXPRESSION") version
    val queue = remember(version, active) { PartySession.queueFor(PartySession.HOST_KEY) }
    val played = remember(version, active) { PartySession.playedSnapshot() }
    val guests = remember(version, active) { PartySession.guestCount() }
    val qr = remember(url, active) {
        url?.let { PartyQr.makeBitmap(it + "?c=" + PartySession.partyCode) }
    }

    // Host suggestions (H1): the same pool guests see, host adds free.
    var suggestions by remember { mutableStateOf<List<Song>>(emptyList()) }
    var suggestTick by remember { mutableIntStateOf(0) }
    LaunchedEffect(active, suggestTick) {
        if (active) {
            suggestions = withContext(Dispatchers.IO) { PartySession.recommendations() }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Party Queue") },
                navigationIcon = {
                    IconButton(onClick = { nav.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!active) {
                item {
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Filled.Group, null,
                                    tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(8.dp))
                                Text("Let friends add songs",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(
                                "Start a session and friends on your Wi-Fi scan the QR code " +
                                    "(or type the party code) to add songs to your queue — " +
                                    "no app needed. You stay in control of playback.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                item {
                    OutlinedTextField(
                        value = partyName,
                        onValueChange = { partyName = it },
                        label = { Text("Party name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                item {
                    StepperRow("Songs per guest", maxAdds) { maxAdds = it }
                }
                item {
                    SwitchRow(
                        "Guest voting", "Most-voted songs play next", voting
                    ) { voting = it }
                }
                item {
                    SwitchRow(
                        "Auto-DJ", "Tops the queue up from suggestions when guest picks run low",
                        autoDj
                    ) { autoDj = it }
                }
                if (autoDj) {
                    item {
                        StepperRow("Auto-DJ keeps at least", autoDjThreshold) { autoDjThreshold = it }
                    }
                }
                item {
                    Button(
                        onClick = {
                            PartySession.partyName = partyName.ifBlank { "Outro Party" }
                            PartySession.autoDjEnabled = autoDj
                            PartySession.autoDjThreshold = autoDjThreshold
                            val u = PartySession.start(ctx, maxAdds, voting)
                            if (u == null) {
                                Toast.makeText(ctx,
                                    "Couldn't start — connect to Wi-Fi first",
                                    Toast.LENGTH_LONG).show()
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Start party session") }
                }
            } else {
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(
                            Modifier.padding(16.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text("Guests scan to join",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(12.dp))
                            if (qr != null) {
                                Image(
                                    qr.asImageBitmap(), "Party QR code",
                                    Modifier.size(240.dp)
                                )
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(url.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text("Party code: ${PartySession.partyCode}",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold)
                            Text("for guests who can't scan",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(6.dp))
                            Text("$guests guest${if (guests == 1) "" else "s"} connected",
                                style = MaterialTheme.typography.bodyMedium)
                            val hearts = PartySession.reactionCount("heart")
                            val fires = PartySession.reactionCount("fire")
                            if (hearts + fires > 0) {
                                Spacer(Modifier.height(6.dp))
                                Text("❤️ $hearts   🔥 $fires  on this song",
                                    style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
                // ---- Host controls (H8) ----
                item {
                    Card(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp)) {
                            Text("Party controls",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))
                            OutlinedTextField(
                                value = partyName,
                                onValueChange = {
                                    partyName = it
                                    PartySession.partyName = it.ifBlank { "Outro Party" }
                                },
                                label = { Text("Party name") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(Modifier.height(8.dp))
                            SwitchRow("Auto-DJ", "Keep the music going from suggestions",
                                PartySession.autoDjEnabled) {
                                PartySession.autoDjEnabled = it
                                autoDj = it
                            }
                            if (PartySession.autoDjEnabled) {
                                StepperRow("Auto-DJ keeps at least",
                                    PartySession.autoDjThreshold) {
                                    PartySession.autoDjThreshold = it
                                    autoDjThreshold = it
                                }
                            }
                            StepperRow("Songs per guest", PartySession.policy.maxAddsPerGuest) {
                                PartySession.policy.maxAddsPerGuest = it
                                maxAdds = it
                            }
                            SwitchRow("Guest voting", "Most-voted songs play next",
                                PartySession.policy.votingEnabled) {
                                PartySession.policy.votingEnabled = it
                                voting = it
                            }
                            Spacer(Modifier.height(8.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedButton(onClick = { PartySession.clearUpcoming() }) {
                                    Text("Clear queue")
                                }
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val ok = withContext(Dispatchers.IO) {
                                                PartySession.saveAsPlaylist()
                                            }
                                            Toast.makeText(
                                                ctx,
                                                if (ok) "Saved as a playlist on your server"
                                                else "Couldn't save the playlist",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                ) { Text("Save the party") }
                            }
                        }
                    }
                }
                item {
                    Button(
                        onClick = { PartySession.stop() },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.error
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("End session") }
                }
                // ---- Suggestions (H1) ----
                if (suggestions.isNotEmpty()) {
                    item {
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Suggested for this party",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold)
                            OutlinedButton(onClick = { suggestTick++ }) { Text("Refresh") }
                        }
                    }
                    itemsIndexed(suggestions, key = { i, it -> "sug-$i-${it.id}" }) { _, s ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(s.title, maxLines = 1,
                                    style = MaterialTheme.typography.bodyMedium)
                                Text(s.artist ?: "", maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = {
                                PartySession.hostAdd(s)
                                suggestions = suggestions - s
                            }) {
                                Icon(Icons.Filled.Add, "Add suggestion")
                            }
                        }
                    }
                }
                // ---- Up next ----
                if (queue.isNotEmpty()) {
                    item {
                        Text("Up next",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold)
                    }
                    itemsIndexed(queue, key = { i, it -> "$i-${it.id}" }) { _, e ->
                        Row(
                            Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(e.title, maxLines = 1,
                                    style = MaterialTheme.typography.bodyMedium)
                                val sub = buildString {
                                    append(e.artist ?: "")
                                    if (e.byName != null) append(" · by ${e.byName}")
                                }
                                Text(sub, maxLines = 1,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            if (e.autoDj) {
                                Text("Auto-DJ",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(6.dp))
                            }
                            if (e.votes > 0) {
                                Text("\uD83D\uDC4D ${e.votes}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.primary)
                            }
                            IconButton(onClick = { PartySession.hostRemove(e.id) }) {
                                Icon(Icons.Filled.Close, "Remove from queue")
                            }
                        }
                    }
                } else {
                    item {
                        Text("Queue is empty — waiting for the first guest pick.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                // ---- Played tonight (H5) ----
                if (played.isNotEmpty()) {
                    item {
                        Text("Played tonight",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold)
                    }
                    items(played.size) { pi ->
                        val p = played[pi]
                        Column {
                            Text(p.title, maxLines = 1,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            val sub = buildString {
                                append(p.artist ?: "")
                                if (p.byName != null) append(" · by ${p.byName}")
                            }
                            Text(sub, maxLines = 1,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StepperRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(label)
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { if (value > 0) onChange(value - 1) }) {
                Icon(Icons.Filled.Remove, "Fewer")
            }
            Text("$value", style = MaterialTheme.typography.titleMedium)
            IconButton(onClick = { if (value < 20) onChange(value + 1) }) {
                Icon(Icons.Filled.Add, "More")
            }
        }
    }
}

@Composable
private fun SwitchRow(
    label: String,
    sub: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f)) {
            Text(label)
            Text(sub,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        com.opus.music.ui.StretchSwitch(checked = checked, onCheckedChange = onChange)
    }
}

/** Now Playing entry point for Party Queue. */
@Composable
fun PartyButton(nav: NavController, onBeforeNavigate: (() -> Unit)? = null) {
    IconButton(onClick = { onBeforeNavigate?.invoke(); nav.navigate(com.opus.music.ui.Routes.PARTY) }) {
        Icon(Icons.Filled.Group, "Party Queue")
    }
}
