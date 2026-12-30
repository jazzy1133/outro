package com.opus.music.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Info
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.opus.music.Graph
import com.opus.music.ui.AdaptiveFlowRow
import com.opus.music.Session
import com.opus.music.data.Account
import com.opus.music.data.MusicRepository
import com.opus.music.data.ServerConfig
import com.opus.music.data.SettingsRepository
import com.opus.music.data.SubsonicException
import com.opus.music.data.SwipeActions
import com.opus.music.network.SubsonicClient
import com.opus.music.player.EqualizerEngine
import kotlin.math.roundToInt
import com.opus.music.player.PlayerManager
import com.opus.music.ui.CastVolumeRow
import com.opus.music.ui.Routes
import com.opus.music.ui.theme.ThemeController
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val BITRATE_OPTIONS = listOf(
    0 to "Original (no transcoding)",
    320 to "320 kbps",
    192 to "192 kbps",
    128 to "128 kbps",
)

private val SLEEP_OPTIONS = listOf(
    null to "Off",
    15 to "15 minutes",
    30 to "30 minutes",
    60 to "1 hour",
    90 to "1.5 hours",
)

private val SCREEN_LOCK_OPTIONS = listOf(
    "never" to "Never",
    "playing" to "When Playing",
    "always" to "Always",
)

private val REPLAYGAIN_OPTIONS = listOf(
    "off" to "Off",
    "track" to "Per song",
    "album" to "Per album",
)

private val CROSSFADE_OPTIONS = listOf(
    0 to "Off",
    2 to "Short (2 seconds)",
    4 to "4 seconds",
    6 to "6 seconds",
    8 to "8 seconds",
    12 to "12 seconds",
)

private val SLEEP_FADE_OPTIONS = listOf(1, 3, 5, 10)

private val MIX_SIZE_OPTIONS = listOf(25, 50, 100, SettingsRepository.MIX_UNLIMITED)

private fun mixSizeLabel(n: Int): String =
    if (n == SettingsRepository.MIX_UNLIMITED) "Unlimited" else "$n"

private fun bitrateLabel(bitrate: Int): String =
    BITRATE_OPTIONS.firstOrNull { it.first == bitrate }?.second ?: "Original (no transcoding)"

private fun screenLockLabel(value: String): String =
    SCREEN_LOCK_OPTIONS.firstOrNull { it.first == value }?.second ?: "Never"


// ---- Settings search registry (fluidity research §2). Titles must match
// row text in this file; scripts/test_143.py enforces registry sync. ----
data class SettingEntry(val title: String, val section: String, val sectionLabel: String, val keywords: String)
val SETTINGS_REGISTRY = listOf(
    SettingEntry("Add account", "account", "Account & server", "account server login sign in"),
    SettingEntry("Log out", "account", "Account & server", "account server login logout sign out"),
    SettingEntry("Changes waiting to sync", "account", "Account & server", "sync outbox pending star scrobble"),
    SettingEntry("Theme", "appearance", "Appearance", "dark light theme appearance"),
    SettingEntry("Accent colour", "appearance", "Appearance", "accent color brass colour picker"),
    SettingEntry("Use wallpaper colours", "appearance", "Appearance", "dynamic color material you wallpaper theme"),
    SettingEntry("Player layout", "appearance", "Appearance", "classic immersive player layout"),
    SettingEntry("High-quality cover art", "appearance", "Appearance", "artwork cover art quality data"),
    SettingEntry("Reduce motion", "appearance", "Appearance", "animation motion splash"),
    SettingEntry("Keep screen on", "appearance", "Appearance", "prevent screen lock awake display"),
    SettingEntry("Home sections", "appearance", "Appearance", "home sections rails order hide show stations pinned"),
    SettingEntry("Sound quality when streaming", "playback", "Playback", "streaming quality bitrate data kbps"),
    SettingEntry("Tell the server what I played", "playback", "Playback", "scrobble history play count navidrome"),
    SettingEntry("Gapless playback", "playback", "Playback", "gapless pause between songs"),
    SettingEntry("Crossfade", "playback", "Playback", "crossfade blend songs"),
    SettingEntry("ReplayGain", "playback", "Playback", "replaygain loud quiet volume even"),
    SettingEntry("Sleep timer", "playback", "Playback", "sleep timer stop fade"),
    SettingEntry("When the queue ends", "playback", "Playback", "autoplay keep playing similar artist library radio queue end"),
    SettingEntry("Equalizer", "sound", "Sound & equalizer", "eq equalizer bass treble bands"),
    SettingEntry("Headphone profile", "sound", "Sound & equalizer", "headphone autoeq correction profile"),
    SettingEntry("Preamp", "sound", "Sound & equalizer", "preamp volume loud eq"),
    SettingEntry("Volume boost", "sound", "Sound & equalizer", "volume boost loud louder"),
    SettingEntry("Skip silence", "sound", "Sound & equalizer", "skip silence trim quiet"),
    SettingEntry("Compressor", "sound", "Sound & equalizer", "compressor loud quiet noisy"),
    SettingEntry("Downloaded songs", "offline", "Offline & downloads", "offline cache storage space downloaded"),
    SettingEntry("Auto-download played songs", "offline", "Offline & downloads", "auto download offline played wifi data"),
    SettingEntry("Auto-download storage limit", "offline", "Offline & downloads", "storage cap limit gb space auto download"),
    SettingEntry("Auto-download on Wi-Fi only", "offline", "Offline & downloads", "wifi wi-fi mobile data auto download"),
    SettingEntry("Smart Offline Mix", "offline", "Offline & downloads", "smart mix offline favorites download"),
    SettingEntry("Mix size", "offline", "Offline & downloads", "mix size unlimited"),
    SettingEntry("Wi-Fi only", "offline", "Offline & downloads", "wifi wi-fi mobile data mix"),
    SettingEntry("Last synced", "offline", "Offline & downloads", "sync mix last synced"),
    SettingEntry("Clear downloads", "offline", "Offline & downloads", "clear delete downloads cache storage"),
    SettingEntry("Download quality", "offline", "Offline & downloads", "download quality bitrate kbps original"),
    SettingEntry("Keep favorites downloaded", "offline", "Offline & downloads", "keep favorites downloaded pin offline wifi"),
    SettingEntry("Pre-cache upcoming songs", "offline", "Offline & downloads", "pre-cache precache keep ahead upcoming wifi tunnel"),
    SettingEntry("Sync kept downloads now", "offline", "Offline & downloads", "sync pins kept downloads favorites wifi"),
    SettingEntry("Scan for speakers", "speakers", "Speakers & casting", "cast chromecast airplay sonos homepod speaker scan"),
    SettingEntry("Swipe up", "gestures", "Gestures", "gesture swipe mini player"),
    SettingEntry("Swipe down", "gestures", "Gestures", "gesture swipe mini player"),
    SettingEntry("Swipe left", "gestures", "Gestures", "gesture swipe mini player"),
    SettingEntry("Swipe right", "gestures", "Gestures", "gesture swipe mini player"),
    SettingEntry("Swipe left on a song", "gestures", "Gestures", "gesture swipe song download queue"),
    SettingEntry("Swipe right on a song", "gestures", "Gestures", "gesture swipe song download queue"),
    SettingEntry("Check for updates", "about", "About & help", "update version github release"),
    SettingEntry("Automatically check for updates", "about", "About & help", "update auto check version"),
    SettingEntry("Send diagnostics", "about", "About & help", "support diagnostics help crash log"),
    SettingEntry("Open-source licenses", "about", "About & help", "license licenses open source"),
    SettingEntry("Diagnostics", "about", "About & help", "diagnostics airplay log probe frame stats"),
    SettingEntry("Export settings", "about", "About & help", "export backup settings transfer json"),
    SettingEntry("Import settings", "about", "About & help", "import restore settings transfer json"),
)
fun normalizeSettingsSection(s: String?): String? = when (s) {
    "display", "artwork" -> "appearance"
    "library" -> "offline"
    "player" -> "playback"
    "equalizer", "sound" -> "sound"
    "swipe" -> "gestures"
    "support", "license", "about" -> "about"
    else -> s
}
fun searchSettings(query: String): List<SettingEntry> {
    val q = query.trim().lowercase(); if (q.isEmpty()) return emptyList()
    return SETTINGS_REGISTRY.filter {
        it.title.lowercase().contains(q) || it.keywords.contains(q) || it.sectionLabel.lowercase().contains(q)
    }.sortedByDescending { it.title.lowercase().startsWith(q) }
}
val LocalSettingsHighlight = compositionLocalOf<String?> { null }
val LocalSettingsAnchor = compositionLocalOf<((String, Float) -> Unit)?> { null }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(nav: NavController, initialSection: String? = null) {
    var section by rememberSaveable { mutableStateOf(normalizeSettingsSection(initialSection)) }
    var highlight by rememberSaveable { mutableStateOf<String?>(null) }
    val scrollState = rememberScrollState()
    val scope = rememberCoroutineScope()
    // Deep-linked (e.g. player speaker button): Back returns to the
    // caller instead of dropping into the Settings list (F10).
    var fromDeepLink by rememberSaveable { mutableStateOf(initialSection != null) }

    fun goBack() {
        when {
            section != null && fromDeepLink -> nav.popBackStack()
            section != null -> section = null
            else -> nav.popBackStack()
        }
    }
    androidx.activity.compose.BackHandler(enabled = section != null) { goBack() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when (section) {
                            "account" -> "Account & server"
                            "appearance" -> "Appearance"
                            "playback" -> "Playback"
                            "sound" -> "Sound & equalizer"
                            "offline" -> "Offline & downloads"
                            "speakers" -> "Speakers & casting"
                            "gestures" -> "Gestures"
                            "about" -> "About & help"
                            else -> "Settings"
                        },
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.titleLarge
                    )
                },
                navigationIcon = {
                    IconButton(onClick = { goBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        }
    ) { padding ->
        CompositionLocalProvider(
            LocalSettingsHighlight provides highlight,
            LocalSettingsAnchor provides { title, y ->
                if (title == highlight) scope.launch {
                    scrollState.animateScrollTo((scrollState.value + y - 180).toInt().coerceAtLeast(0))
                }
            }
        ) {
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(scrollState).padding(16.dp)
                .widthIn(max = 640.dp)
        ) {
            if (highlight != null && section != null) {
                Text("› " + highlight!!, color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(8.dp))
            }
            when (section) {
                null -> SettingsMainList(onOpen = { sec, hl ->
                    fromDeepLink = false
                    highlight = hl
                    section = sec
                })
                "account" -> AccountSection(nav)
                "appearance" -> DisplaySection()
                "offline" -> LibrarySection()
                "playback" -> PlayerSection()
                "sound" -> { EqualizerSection(); Spacer(Modifier.height(16.dp)); SoundSection() }
                "speakers" -> SpeakersSection()
                "gestures" -> SwipeSection()
                "about" -> AboutSection()
            }
            Spacer(Modifier.height(32.dp))
        }
        }
    }
}

@Composable
private fun SettingsCard(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f))
            .padding(vertical = 4.dp)
    ) {
        content()
    }
}

@Composable
private fun anchorModifier(title: String): Modifier {
    val highlight = LocalSettingsHighlight.current
    val anchor = LocalSettingsAnchor.current
    val bg = if (title == highlight) MaterialTheme.colorScheme.primaryContainer else Color.Transparent
    return Modifier.background(bg).onGloballyPositioned { c ->
        if (title == highlight) anchor?.invoke(title, c.positionInRoot().y)
    }
}

@Composable
private fun SettingsRow(
    title: String,
    value: String? = null,
    subtitle: String? = null,
    icon: ImageVector? = null,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().then(anchorModifier(title)).clickable(onClick = onClick)
            .heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center
            ) {
                Icon(icon, contentDescription = null, Modifier.size(20.dp),
                    tint = MaterialTheme.colorScheme.primary)
            }
            Spacer(Modifier.width(12.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (value != null) {
            Text(value, style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary)
        } else {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Whole-row toggleable switch row (skill bundle A). */
@Composable
private fun SettingsSwitchRow(
    title: String, supporting: String?, checked: Boolean, onCheckedChange: (Boolean) -> Unit
) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = if (supporting != null) ({ Text(supporting) }) else null,
        trailingContent = { com.opus.music.ui.StretchSwitch(checked = checked, onCheckedChange = null) },
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier.then(anchorModifier(title))
            .toggleable(value = checked, role = Role.Switch) { onCheckedChange(it) }
            .heightIn(min = 56.dp)
    )
}

/** Whole-row selectable radio option (skill bundle A). */
@Composable
private fun OptionRow(label: String, selected: Boolean, subtitle: String? = null, onSelect: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .selectable(selected = selected, role = Role.RadioButton) { onSelect() }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(label)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsSubhead(text: String) {
    Text(text, style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
}

@Composable
private fun SettingsMainList(onOpen: (String, String?) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val versionName = rememberVersionName()
    val active = remember { Graph.settings.getActiveAccount() }
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    OutlinedTextField(
        value = query, onValueChange = { query = it },
        label = { Text("Search settings") },
        placeholder = { Text("Try eq, wifi, cast, dark…") },
        singleLine = true, modifier = Modifier.fillMaxWidth()
    )
    Spacer(Modifier.height(16.dp))
    if (query.isNotBlank()) {
        val results = searchSettings(query)
        if (results.isEmpty()) {
            Text("No settings match ‘$query’", style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Equalizer", "Downloads", "Speakers").forEach { chip ->
                    FilterChip(selected = false, onClick = { query = chip }, label = { Text(chip) })
                }
            }
        } else {
            SettingsCard {
                results.forEachIndexed { i, entry ->
                    if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
                    SettingsRow(entry.title, subtitle = entry.sectionLabel + " › " + entry.title) {
                        onOpen(entry.section, entry.title)
                    }
                }
            }
        }
        return
    }
    SettingsCard {
        SettingsRow("Account & server", icon = Icons.Filled.AccountCircle, subtitle = active?.label ?: "No account") { onOpen("account", null) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Appearance", icon = Icons.Filled.Palette,
            subtitle = (if (Graph.settings.getThemeMode() == "light") "Light" else "Dark") +
                " · " + if (Graph.settings.getPlayerLayout() == "immersive") "Immersive player" else "Classic player"
        ) { onOpen("appearance", null) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Playback", icon = Icons.Filled.PlayCircle,
            subtitle = bitrateLabel(Graph.settings.getStreamBitrate()) +
                if (Graph.settings.getCrossfadeSec() > 0) " · Crossfade ${Graph.settings.getCrossfadeSec()}s" else " · Crossfade off"
        ) { onOpen("playback", null) }
    }
    Spacer(Modifier.height(16.dp))
    SettingsCard {
        SettingsRow("Sound & equalizer", icon = Icons.Filled.GraphicEq,
            subtitle = if (Graph.settings.isEqEnabled()) "EQ on" else "EQ off") { onOpen("sound", null) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Offline & downloads", icon = Icons.Filled.Download,
            subtitle = if (Graph.settings.isAutoDownloadPlayedEnabled())
                "Auto-download on · limit " + capLabel(Graph.settings.getAutoDownloadCapGb())
                else "Auto-download off") { onOpen("offline", null) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Speakers & casting", icon = Icons.Filled.Speaker,
            subtitle = when (val st = castState) {
                is com.opus.music.cast.CastState.Casting -> "Casting to " + st.device.name
                else -> "Not casting"
            }) { onOpen("speakers", null) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Gestures", icon = Icons.Filled.Gesture, subtitle = "Swipe actions") { onOpen("gestures", null) }
    }
    Spacer(Modifier.height(16.dp))
    SettingsCard {
        SettingsRow("About & help", icon = Icons.Filled.Info, subtitle = "Outro $versionName") { onOpen("about", null) }
    }
}

private fun capLabel(gb: Int): String = if (gb < 0) "Unlimited" else "$gb GB"

@Composable
private fun AccountSection(nav: NavController) {
    val scope = rememberCoroutineScope()
    var accounts by remember { mutableStateOf(Graph.settings.getAccounts()) }
    var activeId by remember { mutableStateOf(Graph.settings.getActiveAccount()?.id) }
    var showAdd by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf<Account?>(null) }
    var busy by remember { mutableStateOf(false) }

    fun refresh() {
        accounts = Graph.settings.getAccounts()
        activeId = Graph.settings.getActiveAccount()?.id
    }

    /** Swap the live session to another saved account, then reload the library. */
    fun activate(acc: Account) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                // S3 safe subset: stop cast/party/queue/outbox carry-over.
                try { com.opus.music.cast.CastManager.stop() } catch (_: Exception) {}
                try { com.opus.music.party.PartySession.stop() } catch (_: Exception) {}
                PlayerManager.clearQueueAndStop()
                try { Graph.writeBack.clearAll() } catch (_: Exception) {}
                try { Graph.settings.clearPins() } catch (_: Exception) {}
                Session.open(acc.toConfig())
                Graph.settings.setActiveAccountId(acc.id)
            } catch (_: Exception) {
            }
            refresh()
            busy = false
            nav.navigate(Routes.MAIN) { popUpTo(Routes.MAIN) { inclusive = true } }
        }
    }

    fun removeAccount(acc: Account) {
        scope.launch {
            try {
                try { com.opus.music.cast.CastManager.stop() } catch (_: Exception) {}
                try { com.opus.music.party.PartySession.stop() } catch (_: Exception) {}
                PlayerManager.clearQueueAndStop()
                try { Graph.settings.clearPins() } catch (_: Exception) {}
                val next = Graph.settings.removeAccount(acc.id)
                if (next == null) {
                    Session.close()
                    nav.navigate(Routes.SETUP) { popUpTo(Routes.MAIN) { inclusive = true } }
                } else {
                    Session.open(next.toConfig())
                    nav.navigate(Routes.MAIN) { popUpTo(Routes.MAIN) { inclusive = true } }
                }
            } catch (_: Exception) {
            }
            refresh()
        }
    }

    // Write-back backlog visibility (F8).
    val pending = remember {
        try { Graph.writeBack.pendingCount() } catch (_: Exception) { 0 }
    }
    if (pending > 0) {
        SettingsCard {
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Changes waiting to sync") },
                supportingContent = {
                    Text("$pending waiting — stars and scrobbles made offline will send when the server is reachable")
                }
            )
        }
        Spacer(Modifier.height(16.dp))
    }

    SettingsCard {
        if (accounts.isEmpty()) {
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent), headlineContent = { Text("No accounts yet") })
        } else {
            accounts.forEachIndexed { i, acc ->
                val selected = acc.id == activeId
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(acc.label) },
                    supportingContent = { Text("${acc.username} • ${acc.baseUrl}") },
                    leadingContent = {
                        RadioButton(selected = selected, onClick = { if (!selected) activate(acc) })
                    },
                    trailingContent = {
                        IconButton(onClick = { confirmRemove = acc }) {
                            Icon(Icons.Filled.Delete, contentDescription = "Remove account")
                        }
                    },
                    modifier = Modifier.selectable(selected = selected, enabled = !selected && !busy, role = Role.RadioButton) { activate(acc) }
                )
                if (i < accounts.lastIndex) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
        }
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(
        onClick = { showAdd = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.padding(end = 8.dp))
        Text("Add account")
    }
    Spacer(Modifier.height(8.dp))
    OutlinedButton(
        onClick = {
            scope.launch {
                try { com.opus.music.cast.CastManager.stop() } catch (_: Exception) {}
                try { com.opus.music.party.PartySession.stop() } catch (_: Exception) {}
                PlayerManager.clearQueueAndStop()
                try { Graph.writeBack.clearAll() } catch (_: Exception) {}
                try { Graph.settings.clearPins() } catch (_: Exception) {}
                Graph.settings.clear()
                Session.close()
                nav.navigate(Routes.SETUP) {
                    popUpTo(Routes.MAIN) { inclusive = true }
                }
            }
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Log out")
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Switching accounts keeps your downloads, settings and playback tweaks. Logging out removes all saved accounts from this device.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    if (showAdd) {
        AddAccountDialog(
            onDismiss = { showAdd = false },
            onAdded = {
                refresh()
                nav.navigate(Routes.MAIN) { popUpTo(Routes.MAIN) { inclusive = true } }
            }
        )
    }

    confirmRemove?.let { acc ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            title = { Text("Remove account?") },
            text = { Text("Remove \"${acc.label}\" from this device? Your downloads stay on the device.") },
            confirmButton = {
                TextButton(onClick = { confirmRemove = null; removeAccount(acc) }) { Text("Remove") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun AddAccountDialog(onDismiss: () -> Unit, onAdded: () -> Unit) {
    val scope = rememberCoroutineScope()
    var label by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var testing by remember { mutableStateOf(false) }
    var passwordVisible by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current

    AlertDialog(
        onDismissRequest = { if (!testing) onDismiss() },
        title = { Text("Add account") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = label, onValueChange = { label = it },
                    label = { Text("Name (optional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = url, onValueChange = { url = it },
                    label = { Text("Server URL") }, singleLine = true,
                    placeholder = { Text("https://music.example.com") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next
                    ),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = username, onValueChange = { username = it },
                    label = { Text("Username") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(
                        onNext = { focusManager.moveFocus(FocusDirection.Down) }
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = password, onValueChange = { password = it },
                    label = { Text("Password") }, singleLine = true,
                    visualTransformation = if (passwordVisible) VisualTransformation.None
                        else PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Password, imeAction = ImeAction.Done
                    ),
                    trailingIcon = {
                        IconButton(onClick = { passwordVisible = !passwordVisible }) {
                            Icon(
                                if (passwordVisible) Icons.Filled.VisibilityOff
                                else Icons.Filled.Visibility,
                                if (passwordVisible) "Hide password" else "Show password"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (testing) return@TextButton
                    val u = com.opus.music.ui.vm.normalizeServerUrl(url)
                    if (u.isBlank() || username.isBlank() || password.isEmpty()) {
                        error = "Please fill in server URL, username and password."
                        return@TextButton
                    }
                    testing = true
                    error = null
                    scope.launch {
                        try {
                            val repo = MusicRepository(SubsonicClient(ServerConfig(u, username.trim(), password)))
                            repo.ping()
                            repo.getUser(username.trim())
                            val acc = Graph.settings.addAccount(label.trim(), u, username.trim(), password)
                            Session.open(acc.toConfig())
                            onAdded()
                        } catch (e: Exception) {
                            error = com.opus.music.ui.vm.mapConnectError(e)
                        } finally {
                            testing = false
                        }
                    }
                },
                enabled = !testing
            ) { Text(if (testing) "Checking…" else "Add") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !testing) { Text("Cancel") }
        }
    )
}

@Composable
private fun AccentPickerRow() {
    var accentName by remember { mutableStateOf(Graph.settings.getAccentName()) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text("Accent colour", style = MaterialTheme.typography.bodyLarge)
        Text(
            accentName + " · brass is the classic default",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(10.dp))
        AdaptiveFlowRow {
            ThemeController.ACCENTS.forEach { (name, color) ->
                val selected = accentName == name
                Box(
                    Modifier.size(40.dp).clip(CircleShape).background(color)
                        .then(if (selected) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier)
                        .clickable {
                            accentName = name
                            Graph.settings.setAccentName(name)
                            ThemeController.setAccent(name)
                        }
                        .semantics { contentDescription = "Accent $name" }
                )
            }
        }
    }
}

@Composable
private fun DisplaySection() {
    var themeMode by remember { mutableStateOf(Graph.settings.getThemeMode()) }
    var showThemeDialog by remember { mutableStateOf(false) }
    var dynamicColor by remember { mutableStateOf(Graph.settings.isDynamicColor()) }
    var reduceMotion by remember { mutableStateOf(Graph.settings.isReduceMotion()) }
    var playerLayout by remember { mutableStateOf(Graph.settings.getPlayerLayout()) }
    var showLayoutDialog by remember { mutableStateOf(false) }
    val dynamicSupported = android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.S
    SettingsCard {
        Row(
            Modifier.fillMaxWidth().clickable { showThemeDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Theme", style = MaterialTheme.typography.bodyLarge)
                Text(
                    ThemeController.label(themeMode),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
        if (dynamicSupported) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsSwitchRow("Use wallpaper colours", "Match colours to your wallpaper (Material You dynamic color)", dynamicColor) { dynamicColor = it; Graph.settings.setDynamicColor(it); ThemeController.setDynamic(it) }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        AccentPickerRow()
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.fillMaxWidth().clickable { showLayoutDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Player layout", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (playerLayout == "immersive") "Immersive" else "Classic",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Reduce motion", "Calms player animations, the splash and the visualizer. Also follows your system animator setting.", reduceMotion) { reduceMotion = it; Graph.settings.setReduceMotion(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        ArtworkRow()
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        KeepScreenOnRow()
    }
    Spacer(Modifier.height(16.dp))
    HomeSectionsEditor()
    ResetSectionButton("appearance", "appearance") {
        themeMode = Graph.settings.getThemeMode()
        dynamicColor = Graph.settings.isDynamicColor()
        reduceMotion = Graph.settings.isReduceMotion()
        playerLayout = Graph.settings.getPlayerLayout()
        ThemeController.set(themeMode)
        ThemeController.setDynamic(dynamicColor)
    }
    if (showThemeDialog) {
        AlertDialog(
            onDismissRequest = { showThemeDialog = false },
            title = { Text("Theme") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        ThemeController.DARK to "Dark",
                        ThemeController.LIGHT to "Light"
                    ).forEach { (value, label) ->
                        OptionRow(label, themeMode == value) { themeMode = value; Graph.settings.setThemeMode(value); ThemeController.set(value); showThemeDialog = false }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Dark is the classic jazzy look. Light is a clean white theme.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showThemeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showLayoutDialog) {
        AlertDialog(
            onDismissRequest = { showLayoutDialog = false },
            title = { Text("Player layout") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        "classic" to "Classic",
                        "immersive" to "Immersive"
                    ).forEach { (value, label) ->
                        OptionRow(label, playerLayout == value, if (value == "immersive") "Full-width artwork with the title on top" else "Artwork card with details below") { playerLayout = value; Graph.settings.setPlayerLayout(value); showLayoutDialog = false }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showLayoutDialog = false }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun LibrarySection() {
    val scope = rememberCoroutineScope()
    var clearedTick by remember { mutableStateOf(0) }
    val bytes by produceState(initialValue = 0L, clearedTick) {
        value = try { Graph.downloads.totalBytes() } catch (_: Exception) { 0L }
    }
    var autoDownload by remember { mutableStateOf(Graph.settings.isAutoDownloadPlayedEnabled()) }
    var mixEnabled by remember { mutableStateOf(Graph.settings.isOfflineMixEnabled()) }
    var mixSize by remember { mutableStateOf(Graph.settings.getOfflineMixSize()) }
    var wifiOnly by remember { mutableStateOf(Graph.settings.isOfflineMixWifiOnly()) }
    var lastSync by remember { mutableStateOf(Graph.stats.getLastMixSync()) }
    var syncing by remember { mutableStateOf(false) }
    var capGb by remember { mutableStateOf(Graph.settings.getAutoDownloadCapGb()) }
    var showCapDialog by remember { mutableStateOf(false) }
    var autoWifiOnly by remember { mutableStateOf(Graph.settings.isAutoDownloadWifiOnly()) }
    var showClearConfirm by remember { mutableStateOf(false) }
    var syncMsg by remember { mutableStateOf<String?>(null) }
    var downloadBitrate by remember { mutableStateOf(Graph.settings.getDownloadBitrate()) }
    var showDownloadQuality by remember { mutableStateOf(false) }
    var keepFavorites by remember { mutableStateOf(Graph.settings.isKeepFavoritesDownloaded()) }
    var precache by remember { mutableStateOf(Graph.settings.isPrecacheNext()) }
    var precacheCount by remember { mutableStateOf(Graph.settings.getPrecacheCount()) }
    var pinSyncing by remember { mutableStateOf(false) }
    var pinMsg by remember { mutableStateOf<String?>(null) }
    val ctx = LocalContext.current

    val mb = bytes / (1024.0 * 1024.0)

    SettingsCard {
        ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Downloaded songs") },
            supportingContent = { Text(String.format("%.1f MB downloaded", mb)) }
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Auto-download played songs", "Saved after a few seconds of playing", autoDownload) { autoDownload = it; Graph.settings.setAutoDownloadPlayedEnabled(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Auto-download storage limit", value = capLabel(capGb),
            subtitle = "Oldest auto-downloads are removed first. Songs you download yourself are never removed.") { showCapDialog = true }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Auto-download on Wi-Fi only", "Off: played songs download on mobile data too", autoWifiOnly) { autoWifiOnly = it; Graph.settings.setAutoDownloadWifiOnly(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Download quality", value = bitrateLabel(downloadBitrate),
            subtitle = "Quality for downloads, pins and pre-cached songs") { showDownloadQuality = true }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Keep favorites downloaded",
            "Loved songs stay on this phone, synced on Wi-Fi. Counts toward the storage limit.",
            keepFavorites) {
            keepFavorites = it
            Graph.settings.setKeepFavoritesDownloaded(it)
            if (it) scope.launch {
                try { com.opus.music.data.PinSync.sync(ctx) } catch (_: Exception) {}
                com.opus.music.ui.DownloadEvents.bump()
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Pre-cache upcoming songs",
            "Keep the next songs ready on Wi-Fi, for tunnels and dead zones.",
            precache) { precache = it; Graph.settings.setPrecacheNext(it) }
        if (precache) {
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Keep ahead") },
                supportingContent = {
                    AdaptiveFlowRow(Modifier.padding(top = 6.dp)) {
                        listOf(2, 5, 15).forEach { n ->
                            OutlinedButton(
                                onClick = {
                                    precacheCount = n
                                    Graph.settings.setPrecacheCount(n)
                                },
                                colors = if (precacheCount == n)
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.primaryContainer
                                    ) else ButtonDefaults.outlinedButtonColors()
                            ) { Text("$n", maxLines = 1, softWrap = false) }
                        }
                    }
                }
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Sync kept downloads now",
            subtitle = pinMsg ?: "Pinned albums, playlists and favorites, on Wi-Fi") {
            if (!pinSyncing) {
                pinSyncing = true
                pinMsg = "Syncing…"
                scope.launch {
                    val res = try { com.opus.music.data.PinSync.sync(ctx) }
                    catch (_: Exception) { null }
                    pinMsg = when {
                        res == null -> "Sync failed — check your connection."
                        res.message == "waiting for wi-fi" -> "Waiting for Wi-Fi."
                        res.message == "not logged in" -> "Log in first."
                        res.downloaded > 0 -> "Synced: ${res.downloaded} new song(s) downloaded."
                        else -> "Everything kept is already downloaded."
                    }
                    com.opus.music.ui.DownloadEvents.bump()
                    clearedTick++
                    pinSyncing = false
                }
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Smart Offline Mix", "Auto-download favorites & most-played on Wi-Fi", mixEnabled) { mixEnabled = it; Graph.settings.setOfflineMixEnabled(it) }
        if (mixEnabled) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Mix size") },
                supportingContent = {
                    AdaptiveFlowRow(Modifier.padding(top = 6.dp)) {
                        MIX_SIZE_OPTIONS.forEach { n ->
                            OutlinedButton(
                                onClick = {
                                    mixSize = n
                                    Graph.settings.setOfflineMixSize(n)
                                },
                                colors = if (mixSize == n) ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                ) else ButtonDefaults.outlinedButtonColors()
                            ) { Text(mixSizeLabel(n), maxLines = 1, softWrap = false) }
                        }
                    }
                }
            )
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsSwitchRow("Wi-Fi only", "Never use mobile data for the mix", wifiOnly) { wifiOnly = it; Graph.settings.setOfflineMixWifiOnly(it) }
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Last synced") },
                supportingContent = {
                    Text(
                        if (lastSync == 0L) "Never"
                        else java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
                            .format(java.util.Date(lastSync))
                    )
                },
                trailingContent = {
                    OutlinedButton(
                        onClick = {
                            if (syncing) return@OutlinedButton
                            syncing = true
                            syncMsg = null
                            scope.launch {
                                val res = try {
                                    com.opus.music.data.OfflineMix.syncIfNeeded(ctx, force = true)
                                } catch (e: Exception) {
                                    com.opus.music.data.OfflineMix.SyncResult(0, 0, "error")
                                }
                                lastSync = try { Graph.stats.getLastMixSync() } catch (_: Exception) { lastSync }
                                syncMsg = when (res.message) {
                                    "ok" -> "Synced: ${res.downloaded} new song(s) downloaded."
                                    "disabled" -> "Turn the mix on first."
                                    "not logged in" -> "Log in first."
                                    "waiting for wi-fi" -> "Waiting for Wi-Fi."
                                    else -> "Sync: ${res.message}"
                                }
                                syncing = false
                            }
                        },
                        enabled = !syncing
                    ) { Text(if (syncing) "Syncing…" else "Sync now") }
                }
            )
        }
    }
    if (syncMsg != null) {
        Spacer(Modifier.height(8.dp))
        Text(
            syncMsg!!,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(
        onClick = { showClearConfirm = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Text("Clear downloads")
    }
    if (clearedTick > 0 && bytes == 0L) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Downloads cleared.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    ResetSectionButton("offline", "offline & downloads") {
        autoDownload = Graph.settings.isAutoDownloadPlayedEnabled()
        mixEnabled = Graph.settings.isOfflineMixEnabled()
        mixSize = Graph.settings.getOfflineMixSize()
        wifiOnly = Graph.settings.isOfflineMixWifiOnly()
        capGb = Graph.settings.getAutoDownloadCapGb()
        autoWifiOnly = Graph.settings.isAutoDownloadWifiOnly()
        downloadBitrate = Graph.settings.getDownloadBitrate()
        keepFavorites = Graph.settings.isKeepFavoritesDownloaded()
        precache = Graph.settings.isPrecacheNext()
        precacheCount = Graph.settings.getPrecacheCount()
    }
    if (showCapDialog) {
        AlertDialog(
            onDismissRequest = { showCapDialog = false },
            title = { Text("Auto-download storage limit") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(1, 2, 5, 10, 20, -1).forEach { gb ->
                        OptionRow(capLabel(gb), capGb == gb) {
                            capGb = gb
                            Graph.settings.setAutoDownloadCapGb(gb)
                            showCapDialog = false
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Oldest auto-downloads are removed first. Songs you download yourself and kept-downloaded pins are never removed.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCapDialog = false }) { Text("Close") }
            }
        )
    }
    if (showDownloadQuality) {
        AlertDialog(
            onDismissRequest = { showDownloadQuality = false },
            title = { Text("Download quality") },
            text = {
                Column(Modifier.selectableGroup()) {
                    BITRATE_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, downloadBitrate == value) {
                            downloadBitrate = value
                            Graph.settings.setDownloadBitrate(value)
                            showDownloadQuality = false
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Applies to new downloads. Songs already downloaded keep their quality.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showDownloadQuality = false }) { Text("Close") }
            }
        )
    }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear all downloads?") },
            text = {
                Text(
                    "Every downloaded song and cached cover will be removed from this phone. " +
                        "Your library on the server is untouched, and kept favorites can sync again on Wi-Fi."
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showClearConfirm = false
                    scope.launch {
                        try { Graph.downloads.clearAll() } catch (_: Exception) {}
                        com.opus.music.ui.DownloadEvents.bump()
                        clearedTick++
                    }
                }) { Text("Clear downloads") }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun PlayerSection() {
    var bitrate by remember { mutableStateOf(Graph.settings.getStreamBitrate()) }
    var scrobble by remember { mutableStateOf(Graph.settings.isScrobbleEnabled()) }
    var gapless by remember { mutableStateOf(Graph.settings.isGaplessEnabled()) }
    var crossfade by remember { mutableStateOf(Graph.settings.getCrossfadeSec()) }
    var replayGain by remember { mutableStateOf(Graph.settings.getReplayGainMode()) }
    var showBitrateDialog by remember { mutableStateOf(false) }
    var showCrossfadeDialog by remember { mutableStateOf(false) }
    var showReplayGainDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var autoplayMode by remember { mutableStateOf(Graph.settings.getAutoplayMode()) }
    var showAutoplayDialog by remember { mutableStateOf(false) }
    val sleepEndsAt by PlayerManager.sleepEndsAt.collectAsStateWithLifecycle()
    val sleepMinutes by PlayerManager.sleepMinutes.collectAsStateWithLifecycle()

    SettingsCard {
        Row(
            Modifier.fillMaxWidth().clickable { showBitrateDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Sound quality when streaming", style = MaterialTheme.typography.bodyLarge)
                Text(
                    bitrateLabel(bitrate),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Tell the server what I played", "Updates play counts and history on Navidrome (scrobbling)", scrobble) { scrobble = it; Graph.settings.setScrobbleEnabled(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Gapless playback", "No pause between songs", gapless) { gapless = it; Graph.settings.setGaplessEnabled(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow(
            "When the queue ends",
            value = when (autoplayMode) {
                "artist" -> "Artist"
                "library" -> "Library"
                "silence" -> "Stop"
                else -> "Similar"
            },
            subtitle = "Autoplay keeps music going after the last song"
        ) { showAutoplayDialog = true }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.fillMaxWidth().clickable { showCrossfadeDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Crossfade", style = MaterialTheme.typography.bodyLarge)
                Text(
                    CROSSFADE_OPTIONS.firstOrNull { it.first == crossfade }?.second ?: "Off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.fillMaxWidth().clickable { showReplayGainDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("ReplayGain", style = MaterialTheme.typography.bodyLarge)
                Text(
                    REPLAYGAIN_OPTIONS.firstOrNull { it.first == replayGain }?.second ?: "Track gain",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Row(
            Modifier.fillMaxWidth().clickable { showSleepDialog = true }
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Sleep timer", style = MaterialTheme.typography.bodyLarge)
                Text(
                    if (sleepEndsAt != null) {
                        val mins = ((sleepEndsAt!! - System.currentTimeMillis()) / 60000).coerceAtLeast(1)
                        "Stops in ~$mins min"
                    } else "Off",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f))
        }
    }

    if (showBitrateDialog) {
        AlertDialog(
            onDismissRequest = { showBitrateDialog = false },
            title = { Text("Sound quality when streaming") },
            text = {
                Column(Modifier.selectableGroup()) {
                    BITRATE_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, bitrate == value) { bitrate = value; Graph.settings.setStreamBitrate(value); showBitrateDialog = false }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Applies to songs played next. Downloaded songs always play at original quality.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showBitrateDialog = false }) { Text("Close") }
            }
        )
    }

    if (showCrossfadeDialog) {
        AlertDialog(
            onDismissRequest = { showCrossfadeDialog = false },
            title = { Text("Crossfade") },
            text = {
                Column(Modifier.selectableGroup()) {
                    CROSSFADE_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, crossfade == value) { crossfade = value; Graph.settings.setCrossfadeSec(value); PlayerManager.refreshCrossfade(); showCrossfadeDialog = false }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Songs blend into each other like a DJ set. Consecutive tracks from the same album never overlap, so gapless albums stay intact.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showCrossfadeDialog = false }) { Text("Close") }
            }
        )
    }

    if (showReplayGainDialog) {
        AlertDialog(
            onDismissRequest = { showReplayGainDialog = false },
            title = { Text("ReplayGain") },
            text = {
                Column(Modifier.selectableGroup()) {
                    REPLAYGAIN_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, replayGain == value) { replayGain = value; Graph.settings.setReplayGainMode(value); showReplayGainDialog = false }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Levels loud and quiet tracks to the same volume using the gain values stored on your server. Applied before the equalizer, peak-safe.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showReplayGainDialog = false }) { Text("Close") }
            }
        )
    }

    if (showSleepDialog) {
        var pendingMinutes by remember { mutableStateOf(sleepMinutes ?: 30) }
        var fadeMin by remember { mutableStateOf(Graph.settings.getSleepFadeMin()) }
        var endOfTrack by remember { mutableStateOf(Graph.settings.isSleepEndOfTrack()) }
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            title = { Text("Sleep timer") },
            text = {
                Column(Modifier.selectableGroup()) {
                    Text("Stop after",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    SLEEP_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, value != null && pendingMinutes == value) { if (value == null) { PlayerManager.setSleepTimer(null); showSleepDialog = false } else pendingMinutes = value }
                    }
                    Spacer(Modifier.height(8.dp))
                    Text("Fade out over",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    AdaptiveFlowRow(Modifier.fillMaxWidth()) {
                        SLEEP_FADE_OPTIONS.forEach { m ->
                            val sel = fadeMin == m
                            OutlinedButton(
                                onClick = { fadeMin = m },
                                colors = if (sel) ButtonDefaults.outlinedButtonColors(
                                    containerColor = MaterialTheme.colorScheme.primaryContainer
                                ) else ButtonDefaults.outlinedButtonColors()
                            ) { Text("${m}m", maxLines = 1, softWrap = false) }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth().clickable { endOfTrack = !endOfTrack }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("Stop at end of current track")
                        com.opus.music.ui.StretchSwitch(checked = endOfTrack, onCheckedChange = { endOfTrack = it })
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    Graph.settings.setSleepFadeMin(fadeMin)
                    Graph.settings.setSleepEndOfTrack(endOfTrack)
                    PlayerManager.setSleepTimer(pendingMinutes, fadeMin, endOfTrack)
                    showSleepDialog = false
                }) { Text("Start") }
            },
            dismissButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Cancel") }
            }
        )
    }
    if (showAutoplayDialog) {
        AlertDialog(
            onDismissRequest = { showAutoplayDialog = false },
            title = { Text("When the queue ends") },
            text = {
                Column(Modifier.selectableGroup()) {
                    listOf(
                        "similar" to ("Similar songs" to "Keep playing like radio"),
                        "artist" to ("Same artist" to "More from the current artist"),
                        "library" to ("Library radio" to "Random songs from your library"),
                        "silence" to ("Stop" to "Playback ends with the queue")
                    ).forEach { (value, labels) ->
                        OptionRow(labels.first, autoplayMode == value, labels.second) {
                            autoplayMode = value
                            Graph.settings.setAutoplayMode(value)
                            showAutoplayDialog = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAutoplayDialog = false }) { Text("Close") }
            }
        )
    }
    ResetSectionButton("playback", "playback") {
        bitrate = Graph.settings.getStreamBitrate()
        scrobble = Graph.settings.isScrobbleEnabled()
        gapless = Graph.settings.isGaplessEnabled()
        crossfade = Graph.settings.getCrossfadeSec()
        replayGain = Graph.settings.getReplayGainMode()
        autoplayMode = Graph.settings.getAutoplayMode()
        PlayerManager.refreshCrossfade()
    }
}

@Composable
private fun EqualizerSection() {
    var enabled by remember { mutableStateOf(Graph.settings.isEqEnabled()) }
    var preset by remember { mutableStateOf(Graph.settings.getEqPreset()) }
    var bands by remember { mutableStateOf(Graph.settings.getEqBands()) }

    val freqs = EqualizerEngine.BAND_FREQUENCIES_HZ

    SettingsCard {
        SettingsSwitchRow("Equalizer", "Built-in 5-band EQ, applied live", enabled) { enabled = it; PlayerManager.setEqEnabled(it) }
        if (enabled) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
                Text(
                    "Presets",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (preset == -1) {
                        PresetChip("Custom", selected = true, onClick = {})
                    }
                    EqualizerEngine.presets.forEachIndexed { i, p ->
                        PresetChip(
                            p.name,
                            selected = preset == i,
                            onClick = {
                                preset = i
                                bands = p.bands
                                PlayerManager.setEqPreset(i)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().height(264.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly
                ) {
                    bands.forEachIndexed { i, mb ->
                        VerticalEqSlider(
                            valueMb = mb,
                            freqLabel = if (freqs[i] >= 1000) "${freqs[i] / 1000} kHz" else "${freqs[i]} Hz",
                            onValueChange = { v ->
                                bands = bands.toMutableList().also { it[i] = v }
                            },
                            onValueChangeFinished = {
                                preset = -1
                                PlayerManager.setEqBands(bands)
                            }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                TextButton(
                    onClick = {
                        preset = 0
                        bands = EqualizerEngine.presets[0].bands
                        PlayerManager.setEqPreset(0)
                    },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) { Text("Reset to flat") }
            }
        }
    }
    if (!enabled) {
        Spacer(Modifier.height(8.dp))
        Text(
            "Turn it on to shape the sound. Outro plays bit-perfect audio with the equalizer off.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PresetChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label) })
}

/**
 * A mixer-style vertical EQ slider: tap-to-jump plus drag, absolute position
 * mapping, quantized to 0.1 dB. Consumes vertical moves so it never fights
 * the parent settings scroll.
 */
@Composable
private fun VerticalEqSlider(
    valueMb: Int,
    freqLabel: String,
    onValueChange: (Int) -> Unit,
    onValueChangeFinished: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val maxMb = EqualizerEngine.MAX_DB_MB.toFloat()
    val latestChange by rememberUpdatedState(onValueChange)
    val latestFinished by rememberUpdatedState(onValueChangeFinished)
    val frac = ((valueMb / maxMb) + 1f) / 2f // 0..1, 0.5 = 0 dB

    Column(modifier.fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            String.format(java.util.Locale.US, "%+.1f dB", valueMb / 100f),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.width(64.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(Modifier.height(6.dp))
        BoxWithConstraints(
            Modifier
                .width(56.dp)
                .weight(1f)
            .semantics {
                contentDescription = "$freqLabel equalizer"
                progressBarRangeInfo = ProgressBarRangeInfo(frac, 0f..1f)
                setProgress { target ->
                    val raw = (target.coerceIn(0f, 1f) * 2f - 1f) * maxMb
                    latestChange((raw / 10f).roundToInt() * 10)
                    latestFinished()
                    true
                }
            }
            .pointerInput(freqLabel) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        down.consume()
                        val h = size.height.toFloat()
                        fun setFromY(y: Float) {
                            val f = (1f - y / h).coerceIn(0f, 1f)
                            val raw = (f * 2f - 1f) * maxMb
                            val stepped = (raw / 10f).roundToInt() * 10
                            latestChange(stepped.coerceIn(-maxMb.toInt(), maxMb.toInt()))
                        }
                        setFromY(down.position.y)
                        val pid = down.id
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == pid } ?: break
                            if (!change.pressed) break
                            change.consume()
                            setFromY(change.position.y)
                        }
                        latestFinished()
                    }
                }
        ) {
            val trackH = maxHeight
            val center = trackH / 2
            val thumbY = trackH * (1f - frac)
            val fillTop = minOf(center, thumbY)
            val fillH = (if (center > thumbY) center - thumbY else thumbY - center).coerceAtLeast(4.dp)
            // Track
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
            )
            // Fill from the 0 dB center line to the thumb
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = fillTop)
                    .width(6.dp)
                    .height(fillH)
                    .clip(RoundedCornerShape(3.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
            // 0 dB detent line
            Box(
                Modifier
                    .align(Alignment.Center)
                    .width(20.dp)
                    .height(2.dp)
                    .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
            )
            // Thumb fader cap
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .offset(y = (thumbY - 11.dp).coerceAtLeast(0.dp))
                    .width(36.dp)
                    .height(22.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.primary)
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            freqLabel,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
@Composable
private fun SoundSection() {
    var profileName by remember { mutableStateOf(Graph.settings.getHeadphoneProfile()) }
    var showProfileDialog by remember { mutableStateOf(false) }
    var preamp by remember { mutableStateOf(Graph.settings.getEqPreamp()) }
    var boost by remember { mutableStateOf(Graph.settings.getVolumeBoost()) }
    var skipSilence by remember { mutableStateOf(Graph.settings.isSkipSilence()) }
    var compressor by remember { mutableStateOf(Graph.settings.getCompressor()) }
    var showCompDialog by remember { mutableStateOf(false) }

    SettingsCard {
        SettingsRow(
            "Headphone profile",
            profileName.ifEmpty { "None" }
        ) { showProfileDialog = true }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Preamp",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    String.format(java.util.Locale.US, "%+.1f dB", preamp / 100f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = preamp.toFloat(),
                onValueChange = { preamp = it.toInt() },
                onValueChangeFinished = { PlayerManager.setEqPreamp(preamp) },
                valueRange = -1200f..1200f,
                steps = 239
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Volume boost",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    String.format(java.util.Locale.US, "+%.1f dB", boost / 100f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Slider(
                value = boost.toFloat(),
                onValueChange = { boost = it.toInt() },
                onValueChangeFinished = { PlayerManager.setVolumeBoost(boost) },
                valueRange = 0f..1000f,
                steps = 99
            )
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Skip silence", "Trim silent parts inside tracks", skipSilence) { skipSilence = it; PlayerManager.setSkipSilence(it) }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow(
            "Compressor",
            com.opus.music.player.CompressorController.PRESET_NAMES[compressor]
        ) { showCompDialog = true }
    }

    if (showProfileDialog) {
        AlertDialog(
            onDismissRequest = { showProfileDialog = false },
            title = { Text("Headphone profile") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()).selectableGroup()) {
                    OptionRow("None", profileName.isEmpty()) { val restore = Graph.settings.getHeadphonePrevBands() ?: List(5) { 0 }; Graph.settings.setHeadphonePrevBands(null); profileName = ""; Graph.settings.setHeadphoneProfile(""); PlayerManager.setEqBands(restore); showProfileDialog = false }
                    com.opus.music.player.HeadphoneProfiles.profiles.forEach { p ->
                        OptionRow(p.name, profileName == p.name) { if (Graph.settings.getHeadphoneProfile().isEmpty()) { Graph.settings.setHeadphonePrevBands(Graph.settings.getEqBands()) }; profileName = p.name; Graph.settings.setHeadphoneProfile(p.name); if (!Graph.settings.isEqEnabled()) { PlayerManager.setEqEnabled(true) }; PlayerManager.setEqBands(p.bandsMb); showProfileDialog = false }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showProfileDialog = false }) { Text("Close") }
            }
        )
    }

    if (showCompDialog) {
        AlertDialog(
            onDismissRequest = { showCompDialog = false },
            title = { Text("Compressor") },
            text = {
                Column(Modifier.selectableGroup()) {
                    com.opus.music.player.CompressorController.PRESET_NAMES.forEachIndexed { i, name ->
                        OptionRow(name, compressor == i) { compressor = i; PlayerManager.setCompressor(i); showCompDialog = false }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showCompDialog = false }) { Text("Close") }
            }
        )
    }
    ResetSectionButton("sound", "sound") {
        PlayerManager.applySoundSettings()
    }
}

@Composable
private fun SpeakersSection() {
    val context = LocalContext.current
    val devices by com.opus.music.cast.CastManager.devices.collectAsStateWithLifecycle()
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    val queue by PlayerManager.queueSongs.collectAsStateWithLifecycle()

    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.opus.music.cast.CastManager.scan(context)
    }

    SettingsCard {
        when (val st = castState) {
            is com.opus.music.cast.CastState.Scanning -> {
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("Scanning for speakers…") },
                    trailingContent = {
                        CircularProgressIndicator(
                            modifier = Modifier.size(24.dp),
                            strokeWidth = 3.dp
                        )
                    }
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            is com.opus.music.cast.CastState.Casting -> {
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text("Casting to ${st.device.name}") },
                    supportingContent = { Text(st.songTitle) },
                    trailingContent = {
                        TextButton(onClick = { com.opus.music.cast.CastManager.stop() }) {
                            Text("Stop")
                        }
                    }
                )
                CastVolumeRow(
                    st.device.name,
                    Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            is com.opus.music.cast.CastState.Error -> {
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(st.message, color = MaterialTheme.colorScheme.error)
                    }
                )
                HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            }
            else -> {}
        }
        ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Scan for speakers") },
            supportingContent = { Text("Sonos, Chromecast and AirPlay speakers on this Wi-Fi network") },
            trailingContent = {
                TextButton(onClick = { com.opus.music.cast.CastManager.scan(context) }) {
                    Text("Scan")
                }
            }
        )
        if (devices.isNotEmpty()) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            devices.forEach { device ->
                val castingHere =
                    (castState as? com.opus.music.cast.CastState.Casting)?.device?.id == device.id
                ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = { Text(device.name) },
                    supportingContent = {
                        Text(
                            if (queue.isEmpty()) "${device.kind.label} · play something first"
                            else device.kind.label
                        )
                    },
                    trailingContent = {
                        if (castingHere) {
                            TextButton(onClick = { com.opus.music.cast.CastManager.stop() }) {
                                Text("Stop")
                            }
                        } else {
                            TextButton(
                                enabled = queue.isNotEmpty(),
                                onClick = {
                                    val idx = PlayerManager.queueIndex().coerceAtLeast(0)
                                    com.opus.music.cast.CastManager.castTo(device, queue, idx)
                                }
                            ) { Text("Cast") }
                        }
                    }
                )
            }
        } else if (castState !is com.opus.music.cast.CastState.Scanning) {
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("No speakers found") },
                supportingContent = { Text("Make sure the speaker is on the same Wi-Fi network") }
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Casting sends the current queue to the speaker — playback controls " +
            "keep working from the player and the queue.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))
    // Build label — so a screenshot always shows which APK produced it.
    Text(
        "Outro ${rememberVersionName()}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.85f)
    )
}

/** Version from the package manager — single source of truth (F11). */
@Composable
private fun rememberVersionName(): String {
    val context = LocalContext.current
    return remember {
        runCatching {
            val pm = context.packageManager
            val info = if (android.os.Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(
                    context.packageName,
                    android.content.pm.PackageManager.PackageInfoFlags.of(0),
                )
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(context.packageName, 0)
            }
            info.versionName
        }.getOrNull() ?: "unknown"
    }
}

@Composable
private fun rememberRaopLogText(): String {
    var text by androidx.compose.runtime.remember {
        androidx.compose.runtime.mutableStateOf(
            com.opus.music.cast.raop.RaopLogger.snapshot()
        )
    }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val listener: () -> Unit = {
            text = com.opus.music.cast.raop.RaopLogger.snapshot()
        }
        com.opus.music.cast.raop.RaopLogger.addListener(listener)
        onDispose { com.opus.music.cast.raop.RaopLogger.removeListener(listener) }
    }
    return text
}

@Composable
private fun RaopLogSection() {
    val context = LocalContext.current
    val logText = rememberRaopLogText()
    val scroll = rememberScrollState()

    // Auto-scroll to the newest lines when the log grows.
    androidx.compose.runtime.LaunchedEffect(logText) {
        scroll.animateScrollTo(scroll.maxValue)
    }

    SettingsCard {
        ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("AirPlay connection log") },
            supportingContent = {
                Text("Exactly what the phone sent the HomePod, and what it replied")
            },
        )
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(240.dp)
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .verticalScroll(scroll)
        ) {
            Text(
                logText.ifEmpty { "Empty — tap Cast on an AirPlay speaker and the handshake will be recorded here." },
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = FontFamily.Monospace,
                    fontSize = 11.sp,
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                        as android.content.ClipboardManager
                    cm.setPrimaryClip(
                        android.content.ClipData.newPlainText("Outro AirPlay log", logText)
                    )
                    android.widget.Toast.makeText(context, "Log copied", android.widget.Toast.LENGTH_SHORT).show()
                },
                enabled = logText.isNotEmpty(),
            ) { Text("Copy") }
            OutlinedButton(
                onClick = {
                    val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(android.content.Intent.EXTRA_SUBJECT, "Outro AirPlay connection log")
                        putExtra(android.content.Intent.EXTRA_TEXT, logText)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(share, "Share log")
                    )
                },
                enabled = logText.isNotEmpty(),
            ) { Text("Share") }
            TextButton(
                onClick = { com.opus.music.cast.raop.RaopLogger.clear() },
                enabled = logText.isNotEmpty(),
            ) { Text("Clear") }
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(
                onClick = {
                    android.widget.Toast.makeText(
                        context,
                        "AirPlay 2 probe started — watch the log",
                        android.widget.Toast.LENGTH_SHORT,
                    ).show()
                    Thread {
                        com.opus.music.cast.ap2.Ap2Probe.runProbe(context.applicationContext)
                    }.start()
                },
            ) { Text("Run AirPlay 2 pairing probe") }
        }
    }
}

@Composable
private fun SwipeSection() {
    var tick by remember { mutableStateOf(0) }
    var pickKey by remember { mutableStateOf<String?>(null) }

    val miniKeys = listOf(
        SwipeActions.KEY_MINI_UP,
        SwipeActions.KEY_MINI_DOWN,
        SwipeActions.KEY_MINI_LEFT,
        SwipeActions.KEY_MINI_RIGHT
    )
    val songKeys = listOf(SwipeActions.KEY_SONG_LEFT, SwipeActions.KEY_SONG_RIGHT)

    fun actionLabel(key: String): String {
        @Suppress("UNUSED_EXPRESSION")
        tick
        return SwipeActions.label(Graph.settings.getSwipeAction(key))
    }

    SettingsCard {
        Text(
            "Mini player",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        miniKeys.forEachIndexed { i, key ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(SwipeActions.gestureLabel(key), actionLabel(key)) { pickKey = key }
        }
    }
    Spacer(Modifier.height(16.dp))
    SettingsCard {
        Text(
            "Song list",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        songKeys.forEachIndexed { i, key ->
            if (i > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow(SwipeActions.gestureLabel(key), actionLabel(key)) { pickKey = key }
        }
    }
    Spacer(Modifier.height(16.dp))
    SettingsCard {
        Text(
            "Cover gestures",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
        )
        Text(
            "On the album cover in the player: swipe left or right to skip, " +
                "swipe up or tap for lyrics, double-tap to favorite, " +
                "long-press for more options, swipe down to collapse. " +
                "Long-press play to stop and clear the queue; " +
                "long-press next to jump to the next album.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
        )
    }
    ResetSectionButton("gestures", "gesture") { tick++ }
    Spacer(Modifier.height(8.dp))
    Text(
        "Tip: swipe a song row and hold to see what will happen before you let go.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    pickKey?.let { key ->
        val options = SwipeActions.allowedFor(key)
        val selected = Graph.settings.getSwipeAction(key)
        AlertDialog(
            onDismissRequest = { pickKey = null },
            title = { Text(SwipeActions.gestureLabel(key)) },
            text = {
                Column(Modifier.selectableGroup()) {
                    options.forEach { opt ->
                        OptionRow(SwipeActions.label(opt), selected == opt) { Graph.settings.setSwipeAction(key, opt); tick++; pickKey = null }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { pickKey = null }) { Text("Close") }
            }
        )
    }
}

@Composable
private fun ArtworkRow() {
    var highQuality by remember { mutableStateOf(Graph.settings.isArtworkHighQuality()) }
    SettingsSwitchRow("High-quality cover art", "Sharper covers, uses more data", highQuality) {
        highQuality = it; Graph.settings.setArtworkHighQuality(it)
    }
}

@Composable
private fun KeepScreenOnRow() {
    val context = LocalContext.current
    var screenLock by remember { mutableStateOf(Graph.settings.getPreventScreenLock()) }
    var showDialog by remember { mutableStateOf(false) }
    SettingsRow("Keep screen on", value = screenLockLabel(screenLock)) { showDialog = true }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("Keep screen on") },
            text = {
                Column(Modifier.selectableGroup()) {
                    SCREEN_LOCK_OPTIONS.forEach { (value, label) ->
                        OptionRow(label, screenLock == value) {
                            screenLock = value
                            Graph.settings.setPreventScreenLock(value)
                            (context as? Activity)?.window?.let { win ->
                                if (value == "always") win.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                                else win.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                            }
                            showDialog = false
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showDialog = false }) { Text("Close") } }
        )
    }
}

@Composable
private fun SupportSection() {
    val context = LocalContext.current
    val versionName = rememberVersionName()
    SettingsCard {
        ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Send diagnostics") },
            supportingContent = {
                Text("Share version, sync state and the AirPlay log with whoever is helping you")
            },
            trailingContent = {
                TextButton(onClick = {
                    val pending = try {
                        Graph.writeBack.pendingCount()
                    } catch (_: Exception) { 0 }
                    val crash = try {
                        val f = java.io.File(context.filesDir, "crash.log")
                        if (f.exists()) f.readText().take(4000) else ""
                    } catch (_: Exception) { "" }
                    val log = try {
                        com.opus.music.cast.raop.RaopLogger.snapshot()
                    } catch (_: Exception) { "" }
                    val body = buildString {
                        appendLine("Outro $versionName")
                        appendLine("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})")
                        appendLine("Changes waiting to sync: $pending")
                        if (crash.isNotBlank()) {
                            appendLine()
                            appendLine("Last crash:")
                            appendLine(crash)
                        }
                        if (log.isNotBlank()) {
                            appendLine()
                            appendLine("AirPlay log:")
                            appendLine(log.takeLast(8000))
                        }
                    }
                    val share = android.content.Intent(
                        android.content.Intent.ACTION_SEND
                    ).apply {
                        type = "text/plain"
                        putExtra(
                            android.content.Intent.EXTRA_SUBJECT,
                            "Outro diagnostics"
                        )
                        putExtra(android.content.Intent.EXTRA_TEXT, body)
                    }
                    context.startActivity(
                        android.content.Intent.createChooser(share, "Send diagnostics")
                    )
                }) { Text("Send") }
            }
        )
    }
    Spacer(Modifier.height(8.dp))
    Text(
        "Found a bug? Note what you were doing and which screen you were on — it helps fix things fast. Diagnostics never include your server password.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun LicenseSection() {
    Text(
        "Outro is built with open-source libraries: Jetpack Compose, Media3, Coil, OkHttp, and Kotlinx Serialization. Thanks to their authors.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

@Composable
private fun AboutSection() {
    val versionName = rememberVersionName()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var updateMsg by remember { mutableStateOf<String?>(null) }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    var autoCheck by remember { mutableStateOf(Graph.settings.isUpdateAutoCheck()) }
    var showLicense by remember { mutableStateOf(false) }
    var backupMsg by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            scope.launch {
                backupMsg = try {
                    val json = Graph.settings.exportSettingsJson()
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(json.toByteArray(Charsets.UTF_8))
                        } ?: throw IllegalStateException("No output stream")
                    }
                    "Settings exported. Passwords and accounts are never included."
                } catch (_: Exception) {
                    "Export failed — try another location."
                }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                backupMsg = try {
                    val text = withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)?.use { input ->
                            val bytes = input.readBytes()
                            if (bytes.size > 256 * 1024) {
                                throw IllegalStateException("File too large")
                            }
                            String(bytes, Charsets.UTF_8)
                        } ?: throw IllegalStateException("No input stream")
                    }
                    val count = Graph.settings.importSettingsJson(text)
                    if (count < 0) {
                        "That file isn't an Outro settings backup."
                    } else {
                        ThemeController.set(Graph.settings.getThemeMode())
                        ThemeController.setDynamic(Graph.settings.isDynamicColor())
                        PlayerManager.applySoundSettings()
                        PlayerManager.refreshCrossfade()
                        autoCheck = Graph.settings.isUpdateAutoCheck()
                        "Imported $count settings. Reopen a section to see its values."
                    }
                } catch (_: Exception) {
                    "Import failed — the file couldn't be read."
                }
            }
        }
    }
    Text(
        "Outro $versionName — a modern Subsonic client for Navidrome.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(16.dp))
    SettingsCard {
        SettingsRow("Check for updates", subtitle = updateMsg ?: "Stable releases only") {
            if (!checking) {
                checking = true; updateMsg = "Checking…"; updateUrl = null
                scope.launch {
                    val r = com.opus.music.data.UpdateChecker.check(versionName)
                    Graph.settings.setLastUpdateCheckMs(System.currentTimeMillis())
                    when (r) {
                        is com.opus.music.data.UpdateChecker.Result.UpdateAvailable -> {
                            updateMsg = "Outro ${r.release.version} is available"
                            updateUrl = r.release.url
                        }
                        is com.opus.music.data.UpdateChecker.Result.UpToDate ->
                            updateMsg = "You're on the latest stable version"
                        is com.opus.music.data.UpdateChecker.Result.Failed ->
                            updateMsg = r.message
                    }
                    checking = false
                }
            }
        }
        if (updateUrl != null) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            SettingsRow("Download update", subtitle = "Opens GitHub in your browser") {
                try {
                    context.startActivity(android.content.Intent(
                        android.content.Intent.ACTION_VIEW, android.net.Uri.parse(updateUrl)))
                } catch (_: Exception) {}
            }
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsSwitchRow("Automatically check for updates", "At most once a day, no nagging", autoCheck) {
            autoCheck = it; Graph.settings.setUpdateAutoCheck(it)
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Export settings",
            subtitle = "Backup as JSON — passwords and accounts never included") {
            exportLauncher.launch("outro-settings.json")
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Import settings",
            subtitle = backupMsg ?: "Restore from an Outro settings backup") {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }
        HorizontalDivider(Modifier.padding(horizontal = 16.dp))
        SettingsRow("Open-source licenses") { showLicense = !showLicense }
        if (showLicense) {
            Text(
                "Outro is built with open-source libraries: Jetpack Compose, Media3, Coil, OkHttp, and Kotlinx Serialization. Thanks to their authors.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    SupportSection()
    Spacer(Modifier.height(16.dp))
    DiagnosticsSection()
}

/**
 * Debug surfaces (AirPlay log/probe, frame stats) live here, collapsed
 * by default, instead of in the user-facing Speakers/Player sections
 * (F10) — still one tap away when debugging.
 */
@Composable
private fun DiagnosticsSection() {
    var expanded by rememberSaveable { mutableStateOf(false) }
    var jankStats by remember { mutableStateOf(Graph.settings.isJankStatsEnabled()) }
    SettingsCard {
        ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
            headlineContent = { Text("Diagnostics") },
            supportingContent = { Text("AirPlay log, pairing probe and frame stats") },
            trailingContent = {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Hide" else "Show")
                }
            },
            modifier = Modifier.clickable { expanded = !expanded }
        )
        if (expanded) {
            HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            ListItem(colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text("Frame stats (test builds)") },
                supportingContent = {
                    Text(
                        Graph.settings.jankSummaryText()
                            ?: "Collects janky-frame counts while you use the app. Takes effect next launch."
                    )
                },
                trailingContent = { com.opus.music.ui.StretchSwitch(checked = jankStats, onCheckedChange = null) },
                modifier = Modifier.toggleable(value = jankStats, role = Role.Switch) {
                    jankStats = it; Graph.settings.setJankStatsEnabled(it)
                }
            )
        }
    }
    if (expanded) {
        Spacer(Modifier.height(16.dp))
        RaopLogSection()
    }
}


/** Per-section restore defaults with confirm (plain, no maze). */
@Composable
private fun ResetSectionButton(section: String, label: String, onReset: () -> Unit = {}) {
    var confirm by remember { mutableStateOf(false) }
    Spacer(Modifier.height(16.dp))
    OutlinedButton(onClick = { confirm = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Restore $label defaults")
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Restore $label defaults?") },
            text = { Text("Only this section returns to its defaults. Accounts, downloads and other sections stay as they are.") },
            confirmButton = {
                TextButton(onClick = {
                    Graph.settings.resetSection(section)
                    confirm = false
                    onReset()
                }) { Text("Restore") }
            },
            dismissButton = {
                TextButton(onClick = { confirm = false }) { Text("Cancel") }
            }
        )
    }
}


/** Home rails show/hide + reorder, in one plain list. */
@Composable
private fun HomeSectionsEditor() {
    var order by remember { mutableStateOf(Graph.settings.getHomeRailsOrder()) }
    var hidden by remember { mutableStateOf(Graph.settings.getHomeRailsHidden()) }
    SettingsCard {
        SettingsSubhead("Home sections")
        Text(
            "Choose what shows on Home and in which order.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )
        order.forEachIndexed { index, id ->
            if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 16.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        com.opus.music.data.HomeRails.label(id),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    Text(
                        if (id in hidden) "Hidden" else "Shown",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                TextButton(
                    enabled = index > 0,
                    onClick = {
                        order = com.opus.music.data.HomeRails.move(order, id, -1)
                        Graph.settings.setHomeRailsOrder(order)
                    }
                ) { Text("Up") }
                TextButton(
                    enabled = index < order.lastIndex,
                    onClick = {
                        order = com.opus.music.data.HomeRails.move(order, id, 1)
                        Graph.settings.setHomeRailsOrder(order)
                    }
                ) { Text("Down") }
                com.opus.music.ui.StretchSwitch(
                    checked = id !in hidden,
                    onCheckedChange = { shown ->
                        Graph.settings.setHomeRailHidden(id, !shown)
                        hidden = Graph.settings.getHomeRailsHidden()
                    }
                )
            }
        }
        if (hidden.containsAll(com.opus.music.data.HomeRails.ALL)) {
            Text(
                "All home sections are hidden. Home still shows your greeting, Surprise me and Continue listening.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
            )
        }
    }
}
