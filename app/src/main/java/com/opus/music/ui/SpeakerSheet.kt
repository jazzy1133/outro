package com.opus.music.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.opus.music.cast.CastManager
import com.opus.music.cast.CastState
import com.opus.music.player.PlayerManager

/**
 * Speaker picker sheet from the player (FE1): discovered Sonos /
 * Chromecast / AirPlay speakers, current device + volume + stop,
 * rescan. Same CastManager calls as Settings → Speakers; cast paths
 * themselves are untouched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SpeakerSheet(
    onDismiss: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val context = LocalContext.current
    val devices by CastManager.devices.collectAsStateWithLifecycle()
    val castState by CastManager.state.collectAsStateWithLifecycle()
    val queue by PlayerManager.queueSongs.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    LaunchedEffect(Unit) { CastManager.scan(context) }

    // Connect morph (1.4.8-test): Cast pill shrinks to a spinner,
    // then the success tick, then the sheet dismisses. CastManager
    // sets Casting optimistically and may flip to Error async, so
    // the morph waits a beat and checks the real state before the
    // tick; on Error the button resets and the error row shows.
    var connectingId by remember { mutableStateOf<String?>(null) }
    var connectDoneId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(connectingId) {
        val id = connectingId ?: return@LaunchedEffect
        delay(700)
        val st = CastManager.state.value
        if (st is CastState.Casting && st.device.id == id) {
            connectDoneId = id
            delay(650)
            onDismiss()
        } else {
            connectingId = null
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier.fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Speakers",
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { CastManager.scan(context) }) {
                    Icon(Icons.Filled.Refresh, "Scan again")
                }
            }
            Text(
                "Sonos, Chromecast and AirPlay on this Wi-Fi network",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
            Spacer(Modifier.height(8.dp))

            when (val st = castState) {
                is CastState.Scanning -> ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("Scanning for speakers…") },
                    trailingContent = {
                        CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                    }
                )
                is CastState.Casting -> {
                    ListItem(
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        leadingContent = {
                            Icon(Icons.Filled.Speaker, null,
                                tint = MaterialTheme.colorScheme.primary)
                        },
                        headlineContent = { Text("Casting to ${st.device.name}") },
                        supportingContent = { Text(st.songTitle, maxLines = 1) },
                        trailingContent = {
                            TextButton(onClick = { CastManager.stop() }) { Text("Stop") }
                        }
                    )
                    CastVolumeRow(
                        st.device.name,
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                    )
                }
                is CastState.Error -> ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(st.message, color = MaterialTheme.colorScheme.error)
                    },
                    trailingContent = {
                        TextButton(onClick = { CastManager.scan(context) }) { Text("Retry") }
                    }
                )
                else -> Unit
            }

            if (devices.isEmpty() && castState !is CastState.Scanning) {
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("No speakers found") },
                    supportingContent = {
                        Text("Make sure the speaker is on the same Wi-Fi network, then scan again.")
                    }
                )
            }
            devices.forEach { device ->
                val castingHere =
                    (castState as? CastState.Casting)?.device?.id == device.id
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    leadingContent = {
                        Icon(
                            Icons.Filled.Speaker, null,
                            tint = if (castingHere) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    },
                    headlineContent = { Text(device.name, maxLines = 1) },
                    supportingContent = {
                        Text(
                            if (queue.isEmpty()) "${device.kind.label} · play something first"
                            else device.kind.label
                        )
                    },
                    trailingContent = {
                        if (castingHere) {
                            TextButton(onClick = { CastManager.stop() }) { Text("Stop") }
                        } else {
                            ConnectMorphButton(
                                state = when {
                                    connectDoneId == device.id -> 2
                                    connectingId == device.id -> 1
                                    else -> 0
                                },
                                enabled = queue.isNotEmpty() && connectingId == null,
                                deviceName = device.name,
                                onClick = {
                                    val idx = PlayerManager.queueIndex().coerceAtLeast(0)
                                    connectingId = device.id
                                    CastManager.castTo(device, queue, idx)
                                }
                            )
                        }
                    }
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onOpenSettings,
                modifier = Modifier.padding(horizontal = 8.dp)
            ) { Text("All speaker settings") }
            Spacer(Modifier.height(24.dp))
        }
    }
}

/**
 * Connect morph button (1.4.8-test): brass pill -> spinner circle
 * -> success tick, width animates with the sheet curve, no bounce.
 * state: 0 idle, 1 connecting, 2 done.
 */
@Composable
private fun ConnectMorphButton(
    state: Int,
    enabled: Boolean,
    deviceName: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val width by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (state == 0) 92.dp else 52.dp,
        animationSpec = androidx.compose.animation.core.tween(
            320, easing = MotionTokens.EaseOut
        ),
        label = "connectMorphW"
    )
    Box(
        Modifier.width(width).height(48.dp)
            .clip(RoundedCornerShape(50))
            .background(
                when {
                    state == 2 -> Color(0xFF123528)
                    state == 1 -> scheme.surfaceVariant
                    enabled -> scheme.primary
                    else -> scheme.surfaceVariant
                }
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null, enabled = enabled && state == 0,
                onClick = onClick
            )
            .semantics {
                contentDescription = when (state) {
                    1 -> "Connecting to $deviceName"
                    2 -> "Connected to $deviceName"
                    else -> "Cast to $deviceName"
                }
            },
        contentAlignment = Alignment.Center
    ) {
        when (state) {
            1 -> CircularProgressIndicator(
                Modifier.size(24.dp), strokeWidth = 3.dp, color = scheme.primary
            )
            2 -> SuccessTick(playKey = state, size = 36.dp)
            else -> Text(
                "Cast", fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                color = if (enabled) scheme.onPrimary else scheme.onSurfaceVariant
            )
        }
    }
}
