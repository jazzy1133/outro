package com.opus.music.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material.icons.filled.QueueMusic
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.togetherWith
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.DisplayNames
import com.opus.music.data.SwipeActions
import com.opus.music.network.Album
import com.opus.music.network.Artist
import com.opus.music.network.Playlist
import com.opus.music.network.Song
import com.opus.music.player.PlayerManager
import com.opus.music.ui.vm.PlayerViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

/** Bumped whenever the offline set changes so rows refresh their download state. */
object DownloadEvents {
    val version = MutableStateFlow(0)
    fun bump() { version.value += 1 }
}

/**
 * Download/remove [song] with failures surfaced, never swallowed (F5).
 * [playerOnly] routes the snackbar to the player's host (the root host
 * is hidden behind the player dialog).
 */
fun kotlinx.coroutines.CoroutineScope.launchDownloadToggle(
    song: Song,
    downloaded: Boolean,
    playerOnly: Boolean = false
) {
    launch {
        try {
            val client = Session.client
            if (downloaded) {
                Graph.downloads.delete(song.id)
            } else if (client == null) {
                UiEvents.show(
                    "Couldn't download — not connected", playerOnly = playerOnly
                )
                return@launch
            } else {
                Graph.downloads.download(song, client.streamUrl(song.id, Graph.settings.getDownloadBitrate()))
            }
            DownloadEvents.bump()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (_: Exception) {
            UiEvents.show(
                if (downloaded) "Couldn't remove download"
                else "Couldn't download — check connection",
                actionLabel = "Retry",
                playerOnly = playerOnly
            ) { launchDownloadToggle(song, downloaded, playerOnly) }
        }
    }
}

@Composable
fun rememberIsDownloaded(songId: String): Boolean {
    // Map to this row's boolean BEFORE collecting: collecting the whole
    // id set recomposed every visible row on any download change.
    val flow = remember(songId) {
        Graph.downloads.downloadedIds
            .let { f -> kotlinx.coroutines.flow.flow {
                var last: Boolean? = null
                f.collect { val v = songId in it; if (v != last) { last = v; emit(v) } }
            } }
    }
    val downloaded by flow.collectAsStateWithLifecycle(initialValue = false)
    return downloaded
}

fun formatDuration(totalSeconds: Int): String {
    val m = totalSeconds / 60
    val s = totalSeconds % 60
    return "%d:%02d".format(m, s)
}

fun formatDurationMs(ms: Long): String = formatDuration((ms / 1000).toInt())

@Composable
fun CoverArt(
    url: String?,
    size: Dp,
    corner: Dp = 10.dp,
    modifier: Modifier = Modifier,
    coverId: String? = null,
    // fit=true shows the WHOLE artwork inside the square (album
    // header: 16:9 video-thumbnail covers were centre-cropped,
    // heads cut off). Default Crop unchanged everywhere else.
    fit: Boolean = false
) {
    Box(
        modifier.size(size).clip(RoundedCornerShape(corner))
            .background(MaterialTheme.colorScheme.surfaceVariant)
    ) {
        val px = with(LocalDensity.current) { size.toPx() }.toInt().coerceAtLeast(1)
        if (url == null && coverId == null) {
            Icon(Icons.Filled.MusicNote, null,
                modifier = Modifier.align(Alignment.Center).size(size * 0.45f),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        } else {
            CoverArtImage(url ?: "", px, coverId, Modifier.fillMaxSize(),
                if (fit) ContentScale.Fit else ContentScale.Crop)
        }
    }
}

/** Fill-width square art without BoxWithConstraints (R2). */
@Composable
fun CoverArtFill(url: String?, corner: Dp = 12.dp, coverId: String? = null) {
    Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(corner))
        .background(MaterialTheme.colorScheme.surfaceVariant)) {
        if (url == null && coverId == null) {
            Icon(Icons.Filled.MusicNote, null, modifier = Modifier.align(Alignment.Center).size(48.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        } else CoverArtImage(url ?: "", 384, coverId, Modifier.fillMaxSize())
    }
}

@Composable
private fun CoverArtImage(url: String, px: Int, coverId: String?, modifier: Modifier,
    contentScale: ContentScale = ContentScale.Crop) {
    val ctx = LocalContext.current
    val id = coverId ?: remember(url) {
        Regex("[?&]id=([^&]+)").find(url)?.groupValues?.get(1)?.let {
            try { java.net.URLDecoder.decode(it, "UTF-8") } catch (_: Exception) { it }
        }
    }
    // Cached cover art (saved at download time) wins: instant + offline.
    val cachedArt = remember(id) {
        try { Graph.downloads.cachedArtFile(id) } catch (_: Exception) { null }
    }
    if (cachedArt != null) {
        val fileRequest = remember(cachedArt.absolutePath, px) {
            coil.request.ImageRequest.Builder(ctx).data(cachedArt)
                .size(px, px).crossfade(0).build()
        }
        AsyncImage(model = fileRequest, contentDescription = null,
            modifier = modifier, contentScale = contentScale)
        return
    }
    if (url.isEmpty()) {
        Box(modifier, contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.MusicNote, null,
                modifier = Modifier.size(24.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f))
        }
        return
    }
    val bucket = when { px > 600 -> 1024; px > 300 -> 384; px > 200 -> 256; else -> 192 }
    val request = remember(url, px, id) {
        coil.request.ImageRequest.Builder(ctx).data(url).size(px, px)
            // No crossfade on list thumbs: an alpha animation per row
            // entering the viewport is pure scroll jank (1.5.1).
            .crossfade(if (px > 300) 120 else 0)
            .apply {
                if (id != null) {
                    memoryCacheKey("art-$id-$bucket"); diskCacheKey("art-$id-$bucket")
                    if (bucket > 192) placeholderMemoryCacheKey("art-$id-192")
                }
            }.build()
    }
    AsyncImage(model = request, contentDescription = null, modifier = modifier, contentScale = contentScale)
}

/** Warm Coil's cache for artwork just ahead of the viewport (1.5.1)
 * so rows arrive with art already decoded instead of popping in. */
@Composable
fun PrefetchArtwork(coverIds: List<String?>, sizePx: Int = 192) {
    val ctx = LocalContext.current
    val key = remember(coverIds) { coverIds.filterNotNull().distinct() }
    LaunchedEffect(key, sizePx) {
        val client = Session.client ?: return@LaunchedEffect
        val loader = coil.Coil.imageLoader(ctx)
        val bucket = when { sizePx > 600 -> 1024; sizePx > 300 -> 384; sizePx > 200 -> 256; else -> 192 }
        key.forEach { id ->
            val url = client.coverArtUrl(id, sizePx) ?: return@forEach
            loader.enqueue(
                coil.request.ImageRequest.Builder(ctx).data(url)
                    .size(sizePx, sizePx)
                    .memoryCacheKey("art-$id-$bucket")
                    .diskCacheKey("art-$id-$bucket")
                    .build()
            )
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun SectionHeader(title: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val haptics = LocalHapticFeedback.current
    Row(
        Modifier.fillMaxWidth()
            .then(if (onAction != null) Modifier.clickable {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onAction()
            } else Modifier)
            .padding(start = 20.dp, end = 12.dp, top = 22.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            title,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.weight(1f, fill = false)
        )
        if (onAction != null) {
            if (actionLabel != null) {
                Text(
                    actionLabel,
                    color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            Icon(
                Icons.Filled.ChevronRight, "Open $title",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(26.dp)
            )
        }
    }
}

@Composable
fun LoadingBox() {
    // Skeleton rows after a 300 ms show-delay (feel audit Q7): fast
    // loads flash nothing, slow loads match the list layout.
    SkeletonRows()
}

@Composable
fun ErrorBox(message: String, onRetry: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("Something went wrong", style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(8.dp))
        Text(message, style = MaterialTheme.typography.bodySmall)
        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onRetry) { Text("Retry") }
    }
}

@Composable
fun EmptyBox(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            if (icon != null) {
                Icon(
                    icon, null,
                    modifier = Modifier.size(48.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                )
                Spacer(Modifier.height(12.dp))
            }
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            if (actionLabel != null && onAction != null) {
                Spacer(Modifier.height(16.dp))
                OutlinedButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

/**
 * Song row with configurable horizontal swipe actions (settings → Swipe).
 * Same public signature as before; the inner content is unchanged.
 */
@Composable
fun SongRow(
    song: Song,
    onClick: () -> Unit,
    onGoAlbum: (() -> Unit)? = null,
    onGoArtist: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val downloaded = rememberIsDownloaded(song.id)
    val offsetState = remember(song.id) { androidx.compose.runtime.mutableFloatStateOf(0f) }
    val maxSwipe = with(density) { 120.dp.toPx() }
    val threshold = with(density) { 64.dp.toPx() }
    val swipeMap by Graph.settings.swipeActionsFlow.collectAsStateWithLifecycle()
    val leftAction = swipeMap[SwipeActions.KEY_SONG_LEFT] ?: Graph.settings.getSwipeAction(SwipeActions.KEY_SONG_LEFT)
    val rightAction = swipeMap[SwipeActions.KEY_SONG_RIGHT] ?: Graph.settings.getSwipeAction(SwipeActions.KEY_SONG_RIGHT)

    fun fire(action: String) {
        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        when (action) {
            SwipeActions.PLAY_NEXT -> PlayerManager.playNext(song, Graph.downloads)
            SwipeActions.ADD_TO_QUEUE -> PlayerManager.addToQueue(song, Graph.downloads)
            SwipeActions.DOWNLOAD -> scope.launchDownloadToggle(song, downloaded)
        }
    }

    // Reveal presentation (1.4.7-test3): ONE action per direction,
    // coloured by action (brass = queue, violet = play next, teal =
    // download), icon + label anchored to the side being revealed.
    // Direction sign is the only drag state read in composition
    // (derivedStateOf), so drag frames still don't recompose the row.
    val dragSign by remember(offsetState) {
        androidx.compose.runtime.derivedStateOf {
            when {
                offsetState.floatValue > 0f -> 1
                offsetState.floatValue < 0f -> -1
                else -> 0
            }
        }
    }
    val revealAction = if (dragSign < 0) leftAction else rightAction
    val scheme = MaterialTheme.colorScheme
    val (revealColor, revealContent, revealIcon) = when (revealAction) {
        SwipeActions.ADD_TO_QUEUE ->
            Triple(scheme.primary, scheme.onPrimary, Icons.Filled.QueueMusic)
        SwipeActions.PLAY_NEXT ->
            Triple(scheme.secondary, scheme.onSecondary, Icons.Filled.PlaylistPlay)
        SwipeActions.DOWNLOAD ->
            Triple(scheme.tertiary, scheme.onTertiary, Icons.Filled.Download)
        else ->
            Triple(scheme.surfaceVariant, scheme.onSurfaceVariant, null)
    }
    var returnJob by remember(song.id) { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var thresholdArmed by remember(song.id) { mutableStateOf(false) }
    fun settleBack() {
        returnJob?.cancel()
        returnJob = scope.launch {
            androidx.compose.animation.core.animate(
                initialValue = offsetState.floatValue,
                targetValue = 0f,
                animationSpec = androidx.compose.animation.core.spring(
                    dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
                    stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
                )
            ) { value, _ -> offsetState.floatValue = value }
        }
    }

    Box(modifier.fillMaxWidth()) {
        if (dragSign != 0) {
            Box(
                Modifier.matchParentSize()
                    .background(
                        androidx.compose.ui.graphics.Brush.horizontalGradient(
                            if (dragSign > 0)
                                listOf(revealColor, revealColor.copy(alpha = 0.82f))
                            else
                                listOf(revealColor.copy(alpha = 0.82f), revealColor)
                        )
                    )
                    .padding(horizontal = 20.dp),
                contentAlignment =
                    if (dragSign > 0) Alignment.CenterStart else Alignment.CenterEnd
            ) {
                if (revealIcon != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.graphicsLayer {
                            // Proportional reveal: label fades/scales in
                            // as the drag approaches the fire threshold.
                            val f = (kotlin.math.abs(offsetState.floatValue) / threshold)
                                .coerceIn(0f, 1f)
                            alpha = 0.35f + 0.65f * f
                            val s = 0.9f + 0.1f * f
                            scaleX = s; scaleY = s
                        }
                    ) {
                        Icon(
                            revealIcon, contentDescription = null,
                            tint = revealContent,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            SwipeActions.label(revealAction),
                            style = MaterialTheme.typography.labelLarge,
                            color = revealContent
                        )
                    }
                }
            }
        }
        Box(
            Modifier.fillMaxWidth()
                // graphicsLayer FIRST (1.4.7-test4): modifiers apply
                // outer-to-inner, so with background first the opaque
                // row surface stayed untranslated and covered the
                // reveal — blank black under a swiped row on device.
                .graphicsLayer { translationX = offsetState.floatValue }
                // Opaque row surface: reveal text can never bleed
                // through or overlap the row content.
                .background(MaterialTheme.colorScheme.background)
                .pointerInput(song.id) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            returnJob?.cancel()
                            thresholdArmed = false
                        },
                        onDragEnd = {
                            val action = if (offsetState.floatValue < 0f) leftAction else rightAction
                            if (kotlin.math.abs(offsetState.floatValue) >= threshold && action != SwipeActions.NONE) fire(action)
                            thresholdArmed = false
                            settleBack()
                        },
                        onDragCancel = {
                            thresholdArmed = false
                            settleBack()
                        }
                    ) { change, dragAmount ->
                        offsetState.floatValue = (offsetState.floatValue + dragAmount).coerceIn(-maxSwipe, maxSwipe)
                        val armed = kotlin.math.abs(offsetState.floatValue) >= threshold
                        if (armed && !thresholdArmed) {
                            // Threshold tick: the action will fire on release.
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        thresholdArmed = armed
                        change.consume()
                    }
                }
        ) {
            SongRowContent(song, downloaded, onClick, onGoAlbum, onGoArtist)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun SongRowContent(
    song: Song,
    downloaded: Boolean,
    onClick: () -> Unit,
    onGoAlbum: (() -> Unit)? = null,
    onGoArtist: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var menu by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var starred by remember(song.id, song.starred) { mutableStateOf(song.starred != null) }
    val scope = rememberCoroutineScope()
    val client = Session.client
    if (showAddToPlaylist) {
        AddToPlaylistDialog(songs = listOf(song), onDismiss = { showAddToPlaylist = false })
    }

    // Per-row booleans (1.5.1): collecting the raw global flows made
    // every visible row recompose on every track/progress change.
    val isCurrent by remember(song.id) {
        PlayerManager.currentSongId.let { f ->
            kotlinx.coroutines.flow.flow {
                var last: Boolean? = null
                f.collect { val v = it == song.id; if (v != last) { last = v; emit(v) } }
            }
        }
    }.collectAsStateWithLifecycle(initialValue = false)
    val playingNow by PlayerManager.isPlaying.collectAsStateWithLifecycle()
    // Long-press sink-then-lift (1.4.8-test): press sinks to 0.97,
    // long-press lifts to 1.03 with shadow and opens the same menu
    // as the overflow button. Horizontal swipe (parent) untouched:
    // it needs touch slop, long-press needs a still hold.
    val rowInteraction = remember { MutableInteractionSource() }
    val rowPressed by rowInteraction.collectIsPressedAsState()
    var lifted by remember(song.id) { mutableStateOf(false) }
    // Direct scale (1.5.1): an animateFloatAsState per row is an
    // animation object + frame clock subscription for every row.
    val rowScale = when { lifted -> 1.03f; rowPressed -> 0.97f; else -> 1f }
    // Download ring + success tick in-row (1.4.8-test).
    val downloading by remember(song.id) {
        Graph.downloads.activeDownloads.let { f ->
            kotlinx.coroutines.flow.flow {
                var last: Boolean? = null
                f.collect { val v = song.id in it; if (v != last) { last = v; emit(v) } }
            }
        }
    }.collectAsStateWithLifecycle(initialValue = false)
    val downloadFrac by remember(song.id) {
        Graph.downloads.downloadProgress.let { f ->
            kotlinx.coroutines.flow.flow {
                var last: Float? = null; var seen = false
                f.collect { val v = it[song.id]; if (!seen || v != last) { seen = true; last = v; emit(v) } }
            }
        }
    }.collectAsStateWithLifecycle(initialValue = null)
    var justDone by remember(song.id) { mutableStateOf(false) }
    var wasDownloaded by remember(song.id) { mutableStateOf(downloaded) }
    LaunchedEffect(downloaded) {
        if (!wasDownloaded && downloaded) {
            justDone = true
            kotlinx.coroutines.delay(1600)
            justDone = false
        }
        wasDownloaded = downloaded
    }
    Row(
        modifier.fillMaxWidth()
            .graphicsLayer { scaleX = rowScale; scaleY = rowScale }
            .then(
                if (lifted) Modifier.shadow(12.dp, RoundedCornerShape(14.dp), clip = false)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                else Modifier
            )
            .combinedClickable(
                interactionSource = rowInteraction, indication = null,
                onClick = onClick,
                onLongClick = {
                    lifted = true
                    menu = true
                }
            )
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(client?.coverArtUrl(song.coverArt, 160), 52.dp, 8.dp, coverId = song.coverArt)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                song.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isCurrent) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface
            )
            Text(
                listOfNotNull(song.artist, formatDuration(song.duration)).joinToString(" • "),
                maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall
            )
        }
        if (isCurrent) {
            EqBars(isPlaying = playingNow)
            Spacer(Modifier.width(6.dp))
        }
        when {
            justDone -> SuccessTick(playKey = justDone, size = 24.dp)
            downloading -> Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                val frac = downloadFrac
                if (frac != null) {
                    CircularProgressIndicator(
                        progress = { frac }, modifier = Modifier.size(24.dp),
                        strokeWidth = 2.5.dp, color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                } else {
                    OrbitRing(true, MaterialTheme.colorScheme.primary, Modifier.size(24.dp))
                }
                Icon(Icons.Filled.Download, "Downloading",
                    tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(13.dp))
            }
            downloaded -> Icon(Icons.Filled.Check, "Downloaded", tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(18.dp))
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    Icons.Filled.MoreVert, "More options for ${song.title}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false; lifted = false }) {
                DropdownMenuItem(text = { Text("Play next") }, onClick = {
                    menu = false
                    PlayerManager.playNext(song, Graph.downloads)
                })
                DropdownMenuItem(text = { Text("Add to queue") }, onClick = {
                    menu = false
                    PlayerManager.addToQueue(song, Graph.downloads)
                })
                DropdownMenuItem(text = { Text(if (downloaded) "Remove download" else "Download") }, onClick = {
                    menu = false
                    scope.launchDownloadToggle(song, downloaded)
                })
                DropdownMenuItem(text = { Text("Add to playlist") }, onClick = {
                    menu = false
                    showAddToPlaylist = true
                })
                DropdownMenuItem(text = { Text("Start radio") }, onClick = {
                    menu = false
                    PlayerManager.startRadio(song)
                })
                DropdownMenuItem(
                    text = { Text(if (starred) "Remove from favorites" else "Add to favorites") },
                    onClick = {
                        menu = false
                        PlayerManager.toggleFavorite(
                            song.copy(starred = if (starred) "starred" else null),
                            onDone = { starred = it },
                            onError = { UiEvents.show(it) }
                        )
                    }
                )
                onGoAlbum?.let {
                    DropdownMenuItem(text = { Text("Go to album") }, onClick = { menu = false; it() })
                }
                onGoArtist?.let {
                    DropdownMenuItem(text = { Text("Go to artist") }, onClick = { menu = false; it() })
                }
            }
        }
    }
}

@Composable
fun AlbumCard(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    fillWidth: Boolean = false,
    cardSize: Dp = 148.dp
) {
    val haptics = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale = if (pressed) 0.97f else 1f
    Column(
        (if (fillWidth) modifier.fillMaxWidth() else modifier.width(cardSize))
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .clickable(interactionSource = interaction, indication = null) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            }
    ) {
        // No per-card shadow (1.5.1): a 10dp shadow render node per
        // card in every rail/grid was a top scroll-jank source.
        Box {
            if (fillWidth) {
                CoverArtFill(Session.client?.coverArtUrl(album.coverArt, 384), 14.dp, album.coverArt)
            } else {
                CoverArt(Session.client?.coverArtUrl(album.coverArt, 384), cardSize, 14.dp, coverId = album.coverArt)
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            DisplayNames.albumTitle(album.name, album.artist),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyLarge
        )
        Text(
            DisplayNames.albumSubtitle(album.name, album.artist),
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
fun ArtistRow(artist: Artist, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(52.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center
        ) {
            val url = Session.client?.coverArtUrl(artist.coverArt, 160)
            if (url != null) {
                val ctx = LocalContext.current
                val request = remember(url, artist.coverArt) {
                    coil.request.ImageRequest.Builder(ctx)
                        .data(url).size(192, 192).crossfade(0)
                        .apply { artist.coverArt?.let {
                            memoryCacheKey("art-$it-192"); diskCacheKey("art-$it-192") } }
                        .build()
                }
                AsyncImage(request, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(artist.name.take(1).uppercase(), style = MaterialTheme.typography.titleLarge)
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(DisplayNames.artistName(artist.name), maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${artist.albumCount} albums", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun PlaylistRow(playlist: Playlist, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Row(
        modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CoverArt(Session.client?.coverArtUrl(playlist.coverArt, 160), 52.dp, 8.dp, coverId = playlist.coverArt)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(playlist.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("${playlist.songCount} songs", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun MiniPlayer(
    onTap: () -> Unit,
    artSlotModifier: Modifier = Modifier,
    hideArt: Boolean = false
) {
    val vm: PlayerViewModel = viewModel()
    val ui by vm.uiState.collectAsStateWithLifecycle()
    if (!ui.connected || ui.title.isEmpty()) return

    val density = LocalDensity.current
    val haptics = LocalHapticFeedback.current
    val threshold = with(density) { 48.dp.toPx() }
    val buffering by PlayerManager.isBuffering.collectAsStateWithLifecycle()
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    val casting = castState as? com.opus.music.cast.CastState.Casting

    fun fireMini(action: String) {
        when (action) {
            SwipeActions.OPEN_PLAYER -> onTap()
            SwipeActions.PLAY_PAUSE -> PlayerManager.togglePlayPause()
            SwipeActions.NEXT -> PlayerManager.next()
            SwipeActions.PREVIOUS -> PlayerManager.previous()
        }
    }

    // Tap still opens the player (Surface onClick); drags fire the
    // configured swipe actions without triggering the tap.
    Surface(
        onClick = onTap,
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.84f), // glass (1.5.0)
        // Alpha-copied colour defeats contentColorFor() matching, so
        // content colour fell back to black — the black play icon on
        // the dark pill in the device screenshot. Set it explicitly.
        contentColor = MaterialTheme.colorScheme.onSurface,
        shadowElevation = 14.dp,
        tonalElevation = 6.dp,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f), RoundedCornerShape(28.dp))
            .clip(RoundedCornerShape(28.dp))
            .pointerInput(Unit) {
            var total = Offset.Zero
            detectDragGestures(
                onDragStart = { total = Offset.Zero },
                onDragEnd = {
                    val dx = total.x
                    val dy = total.y
                    val key = when {
                        abs(dy) >= threshold && abs(dy) > abs(dx) ->
                            if (dy < 0) SwipeActions.KEY_MINI_UP else SwipeActions.KEY_MINI_DOWN
                        abs(dx) >= threshold && abs(dx) > abs(dy) ->
                            if (dx < 0) SwipeActions.KEY_MINI_LEFT else SwipeActions.KEY_MINI_RIGHT
                        else -> null
                    }
                    if (key != null) {
                        val action = Graph.settings.getSwipeAction(key)
                        if (action != SwipeActions.NONE) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            fireMini(action)
                        }
                    }
                },
                onDragCancel = { }
            ) { change, dragAmount ->
                change.consume()
                total += dragAmount
            }
        }
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().height(64.dp).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Art slot: during the expand morph the ONE flying
                // artwork (Nav overlay) sits exactly here, so the slot
                // itself stays empty to avoid a double image.
                Box(artSlotModifier.size(46.dp)) {
                    if (!hideArt) CoverArt(ui.artworkUrl, 46.dp, 10.dp)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    androidx.compose.animation.AnimatedContent(
                        targetState = ui.title,
                        transitionSpec = {
                            (androidx.compose.animation.fadeIn(MotionTokens.small()) +
                                androidx.compose.animation.slideInVertically(MotionTokens.small()) { it / 3 }) togetherWith
                                androidx.compose.animation.fadeOut(tween(110, easing = MotionTokens.EaseOut))
                        },
                        label = "miniTitle"
                    ) { title ->
                        MarqueeText(title, style = MaterialTheme.typography.bodyMedium)
                    }
                    if (casting != null) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                Icons.Filled.Speaker, null,
                                modifier = Modifier.size(14.dp),
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                casting.device.name,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    } else {
                        Text(ui.artist, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                    }
                }
                Box(contentAlignment = Alignment.Center) {
                    // Buffering orbit ring (1.4.8-test): arc orbits the
                    // button, glyph stays. Suppressed while casting.
                    OrbitRing(
                        active = buffering && casting == null,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(42.dp)
                    )
                    IconButton(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        PlayerManager.togglePlayPause()
                    }) {
                        PlayPauseIcon(
                            ui.isPlaying,
                            tint = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
                IconButton(onClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    PlayerManager.next()
                }) {
                    Icon(
                        Icons.Filled.SkipNext, "Next",
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
            MiniProgressLeaf(vm)
        }
    }
}

/**
 * Mini-player progress bar as a leaf composable (Phase C4): it alone
 * collects the 400 ms position flow, so position ticks recompose this
 * 2 dp bar instead of the whole mini player.
 */
@Composable
private fun MiniProgressLeaf(vm: PlayerViewModel) {
    val pos by vm.playbackPosition.collectAsStateWithLifecycle()
    val progress = if (pos.durationMs > 0)
        (pos.positionMs.toFloat() / pos.durationMs).coerceIn(0f, 1f) else 0f
    LinearProgressIndicator(
        progress = { progress },
        modifier = Modifier.fillMaxWidth().height(3.dp),
    )
}

/**
 * Speaker volume slider (F2): bound to CastManager.castVolume /
 * setCastVolume. Local drag state so a drag doesn't fire a network
 * volume-set per pixel — commits on release; hardware-key changes
 * still flow in through the StateFlow when not dragging.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun CastVolumeRow(deviceName: String, modifier: Modifier = Modifier) {
    val castVolume by com.opus.music.cast.CastManager.castVolume.collectAsStateWithLifecycle()
    var dragging by remember { mutableStateOf<Float?>(null) }
    Row(
        modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            Icons.Filled.VolumeUp, null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                deviceName,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium
            )
            val volThumb by animateFloatAsState(
                targetValue = if (dragging != null) 24f else 18f,
                animationSpec = MotionTokens.press(), label = "volThumb"
            )
            Slider(
                thumb = {
                    Box(
                        Modifier.size(volThumb.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                },
                value = dragging ?: castVolume.toFloat(),
                onValueChange = { dragging = it },
                onValueChangeFinished = {
                    dragging?.let {
                        com.opus.music.cast.CastManager.setCastVolume(it.roundToInt())
                    }
                    dragging = null
                },
                valueRange = 0f..100f,
                modifier = Modifier.semantics {
                    stateDescription = "Speaker volume ${(dragging ?: castVolume.toFloat()).roundToInt()} percent"
                }
            )
        }
        Spacer(Modifier.width(8.dp))
        Text(
            "${(dragging ?: castVolume.toFloat()).roundToInt()}%",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
