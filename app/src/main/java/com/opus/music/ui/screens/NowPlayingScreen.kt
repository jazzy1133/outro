package com.opus.music.ui.screens

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.ui.zIndex
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.RepeatOne
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material.icons.filled.Speaker
import androidx.compose.material.icons.filled.Bedtime
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlaylistAdd
import androidx.compose.material.icons.filled.Radio
import androidx.compose.material.icons.filled.Replay10
import androidx.compose.material.icons.filled.Forward10
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.StarBorder
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Scaffold
import androidx.compose.material3.TextButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavController
import android.app.Activity
import android.view.WindowManager
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import coil.compose.AsyncImage
import com.opus.music.Graph
import com.opus.music.player.PlayerManager
import com.opus.music.ui.CastVolumeRow
import com.opus.music.ui.CoverArt
import com.opus.music.ui.UiEvents
import com.opus.music.ui.launchDownloadToggle
import com.opus.music.ui.formatDurationMs
import com.opus.music.ui.tabular
import com.opus.music.ui.PlayPauseIcon
import com.opus.music.ui.MarqueeText
import com.opus.music.ui.LitCircleButton
import com.opus.music.ui.MotionTokens
import androidx.compose.animation.togetherWith
import com.opus.music.ui.rememberIsDownloaded
import com.opus.music.ui.vm.PlayerViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.media3.common.Player as M3Player

@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun NowPlayingScreen(
    nav: NavController,
    overlayProgress: androidx.compose.animation.core.Animatable<Float, androidx.compose.animation.core.AnimationVector1D>? = null,
    onClose: (() -> Unit)? = null,
    artSlotModifier: Modifier = Modifier,
    stagger: (Int) -> Modifier = { Modifier }
) {
    val vm: PlayerViewModel = viewModel()
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    var favorite by remember(ui.songId) { mutableStateOf(ui.currentSong?.starred != null) }
    // Resync when the real song object arrives after a stale/null start;
    // an optimistic toggle doesn't change ui.currentSong.starred, so it
    // is never reverted by this effect.
    LaunchedEffect(ui.songId, ui.currentSong?.starred) {
        favorite = ui.currentSong?.starred != null
    }
    val buffering by PlayerManager.isBuffering.collectAsStateWithLifecycle()
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    val casting = castState as? com.opus.music.cast.CastState.Casting
    val downloaded = rememberIsDownloaded(ui.songId ?: "")
    // Download ring state (1.4.8-test): active set + real fraction.
    val activeDownloads by Graph.downloads.activeDownloads.collectAsStateWithLifecycle()
    val downloadProgress by Graph.downloads.downloadProgress.collectAsStateWithLifecycle()
    val downloading = (ui.songId ?: "") in activeDownloads
    var downloadJustDone by remember(ui.songId) { mutableStateOf(false) }
    var wasDownloaded by remember(ui.songId) { mutableStateOf(downloaded) }
    LaunchedEffect(downloaded) {
        if (!wasDownloaded && downloaded) {
            downloadJustDone = true
            delay(1600)
            downloadJustDone = false
        }
        wasDownloaded = downloaded
    }
    var showSpeakers by remember { mutableStateOf(false) }
    var showSleep by remember { mutableStateOf(false) }
    var showPlayerMenu by remember { mutableStateOf(false) }
    var showAddToPlaylist by remember { mutableStateOf(false) }
    var showRelated by remember { mutableStateOf(false) }
    var showRating by remember { mutableStateOf(false) }
    var showSignal by remember { mutableStateOf(false) }
    var showCoverHint by remember { mutableStateOf(!Graph.settings.isCoverHintSeen()) }
    val sleepMinutes by PlayerManager.sleepMinutes.collectAsStateWithLifecycle()
    // Sheet drag state: dragPx follows the finger live during the gesture;
    // on release the settle effect below springs it back or slides it
    // smoothly off-screen before collapsing. The state *objects* (not their
    // values) are passed to the gesture modifier so its pointer-input block
    // never restarts mid-drag on recomposition.
    val density = LocalDensity.current
    val screenHpx = with(density) { LocalConfiguration.current.screenHeightDp.dp.toPx() }
    // Starts off-screen so the enter animation (below) slides the sheet up
    // with no first-frame flash at resting position.
    val dragPx = remember(screenHpx) { mutableFloatStateOf(if (overlayProgress != null) 0f else screenHpx) }
    val dragActive = remember { mutableStateOf(false) }
    val settling = remember { mutableStateOf(false) }
    val dragVelocity = remember { mutableFloatStateOf(0f) }
    val settleTick = remember { mutableIntStateOf(0) }
    val dismissThresholdPx = 180f
    val haptic = LocalHapticFeedback.current

    // "classic" (art card + details below) or "immersive" (full-width art
    // with the title overlaid). Read when the screen opens.
    val playerLayout = remember { Graph.settings.getPlayerLayout() }

    // Morph (Phase D1/D6): one progress value — dragPx — drives the
    // artwork shrink + replica fade in the DRAW phase (graphicsLayer
    // lambdas read dragPx without recomposing). The artwork also
    // breathes with play state (1.0 playing / 0.94 paused), unless
    // reduce-motion is on.
    val reduceMotion = com.opus.music.ui.rememberReduceMotion()
    val artScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (ui.isPlaying) 1f else 0.94f,
        animationSpec = if (reduceMotion) androidx.compose.animation.core.snap()
        else spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "art-play-scale"
    )
    // Artwork-palette accent (Phase D6) for the transport + scrubber.
    // 1.4.7-test2: use the vivid-clamped accent DIRECTLY — the old
    // 60% blend over the dark surface is what made the play button,
    // seek thumb and waveform dull on dark/muted artwork. Null
    // (grey/too-muted art) falls back to theme brass at call sites.
    val accentArt by com.opus.music.ui.rememberArtworkAccent(ui.artworkUrl)
    val accentColor = accentArt?.let {
        Color(com.opus.music.ui.PaletteMath.vividify(it))
    }
    // Icon on the accent fill, chosen by contrast: white on vivid
    // blue/purple, dark ink on bright brass (was fixed dark ink).
    val accentIconColor = accentArt?.let {
        Color(com.opus.music.ui.PaletteMath.iconOn(
            com.opus.music.ui.PaletteMath.heroAccent(it)))
    } ?: MaterialTheme.colorScheme.onPrimary
    // Play-circle fill gets the stronger hero floor (test4); seek/
    // waveform keep accentColor's calmer window.
    val heroAccentColor = accentArt?.let {
        Color(com.opus.music.ui.PaletteMath.heroAccent(it))
    }

    // Dismiss: slide the sheet smoothly off the bottom, then close. Used by
    // the top-bar collapse button, the swipe-down settle, and (via the
    // dialog) the system back gesture is handled by nav itself.
    fun dismiss() {
        if (onClose != null) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClose()
            return
        }
        scope.launch {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            val vel = dragVelocity.floatValue
            if (kotlin.math.abs(vel) > 500f) {
                animate(
                    dragPx.floatValue, screenHpx,
                    initialVelocity = vel,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) { v, _ -> dragPx.floatValue = v }
            } else {
                animate(
                    dragPx.floatValue, screenHpx,
                    animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing)
                ) { v, _ -> dragPx.floatValue = v }
            }
            nav.popBackStack()
        }
    }

    LaunchedEffect(settleTick.intValue, dragActive.value) {
        if (settleTick.intValue == 0 || dragActive.value) return@LaunchedEffect
        if (dragPx.floatValue >= dismissThresholdPx) {
            dismiss()
        } else {
            settling.value = true
            animate(
                dragPx.floatValue, 0f,
                initialVelocity = dragVelocity.floatValue,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMedium
                )
            ) { v, _ -> dragPx.floatValue = v }
            settling.value = false
        }
    }

    // Enter animation: the sheet slides up on open. (The player is a dialog
    // destination, so the nav enterTransition can't do this for us.)
    // dragPx starts at screenHpx (see above), so this settles to resting.
    LaunchedEffect(Unit) {
        if (overlayProgress == null) {
            animate(
                dragPx.floatValue, 0f,
                animationSpec = tween(durationMillis = 320, easing = FastOutSlowInEasing)
            ) { v, _ -> dragPx.floatValue = v }
        }
    }
    // Overlay mode: while the finger (or settle spring) drives dragPx,
    // mirror it into the host progress so background dim/scale, mini
    // fade and the flying artwork all follow the same value.
    LaunchedEffect(overlayProgress) {
        val host = overlayProgress ?: return@LaunchedEffect
        androidx.compose.runtime.snapshotFlow {
            Triple(dragActive.value, settling.value, dragPx.floatValue)
        }.collect { (active, settle, px) ->
            if (active || settle) {
                host.snapTo((1f - px / screenHpx).coerceIn(0f, 1f))
            }
        }
    }

    // Predictive back (Phase D5): on Android 14+ the system back gesture
    // reports progress; drive the SAME morph value (dragPx) with it, so
    // the artwork is carried through the gesture. Completion pops via
    // the normal dismiss path; cancellation settles back with the
    // spring. If navigation-compose's own handler wins the gesture on
    // some build, this simply never fires and the animated dismiss
    // remains — no regression.
    androidx.activity.compose.PredictiveBackHandler(enabled = !dragActive.value) { flow ->
        try {
            flow.collect { event ->
                dragPx.floatValue = event.progress * screenHpx
                overlayProgress?.snapTo((1f - event.progress).coerceIn(0f, 1f))
            }
            dismiss()
        } catch (e: kotlinx.coroutines.CancellationException) {
            settleTick.intValue++
            throw e
        }
    }

    // Prevent Screen Lock: "when playing" / "always" keeps display on here.
    // The player is a dialog destination, so the flag must go on the dialog's
    // window (the visible one), not the activity window behind it. The dialog
    // must also not dim the screen behind it — swiping down should reveal
    // the previous screen at full brightness.
    val context = LocalContext.current
    val view = LocalView.current
    DisposableEffect(Unit) {
        val dialogWindow = (view.parent as? DialogWindowProvider)?.window
        dialogWindow?.let {
            it.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            it.setDimAmount(0f)
        }
        val target = dialogWindow ?: (context as? Activity)?.window
        val mode = try { Graph.settings.getPreventScreenLock() } catch (_: Exception) { "never" }
        if (mode == "always" || mode == "playing") {
            target?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            if (mode != "always") {
                target?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    // Player-only UiEvents + playback errors as a toast stack
    // (1.4.8-test): newest bottom, older shrink to 92% behind it.
    // The root host is hidden behind this dialog (F5).
    val playerToasts = remember {
        androidx.compose.runtime.mutableStateListOf<com.opus.music.ui.StackedToast>()
    }
    var toastSeq by remember { mutableStateOf(0L) }
    fun pushToast(text: String, actionLabel: String?, onAction: (() -> Unit)?) {
        toastSeq += 1
        val toast = com.opus.music.ui.StackedToast(toastSeq, text, actionLabel, onAction)
        playerToasts.add(toast)
        while (playerToasts.size > 3) playerToasts.removeAt(0)
        scope.launch {
            delay(4000)
            playerToasts.remove(toast)
        }
    }
    LaunchedEffect(Unit) {
        UiEvents.messages.collect { msg ->
            if (!msg.playerOnly) return@collect
            pushToast(msg.text, msg.actionLabel, msg.onAction)
        }
    }
    LaunchedEffect(Unit) {
        PlayerManager.playerErrors.collect { message ->
            pushToast(message, null, null)
        }
    }

    // The drag offset is applied as a render-thread layer transform rather
    // than a layout offset, so the swipe-down gesture never triggers
    // remeasurement and stays at full frame rate.
    Box(Modifier.fillMaxSize()) {
    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer { translationY = dragPx.floatValue }
    ) {
    // Artwork-driven ambient background: the current cover art, heavily
    // blurred, crossfading on track change, under a readability scrim that
    // melts into the theme background toward the bottom. An opaque base
    // first: the player is a dialog now, and the window behind it is the
    // real previous screen, which must only show during the swipe-down.
    val bg = MaterialTheme.colorScheme.background
    Box(Modifier.fillMaxSize().background(bg))
    // Cheap backdrop (Phase C7): the blur source is decoded at 96 px —
    // a 110 dp blur of a full-size image and of a 96 px image look the
    // same, but the small decode is nearly free and Coil's cache (keyed
    // by url+size) keeps one copy per artwork.
    val backdropReq = remember(ui.artworkUrl) {
        ui.artworkUrl?.let {
            coil.request.ImageRequest.Builder(context)
                .data(it).size(96, 96).crossfade(false).build()
        }
    }
    Crossfade(targetState = backdropReq, label = "artwork-background") { req ->
        if (req != null) {
            AsyncImage(
                model = req,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().blur(110.dp),
                contentScale = ContentScale.Crop,
                alpha = 0.55f
            )
        }
    }
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(
                0.0f to bg.copy(alpha = 0.45f),
                0.5f to bg.copy(alpha = 0.80f),
                1.0f to bg
            )
        )
    )
    Scaffold(
        containerColor = Color.Transparent,
        topBar = {
            Column {
                // Swipe-down handle: drag down here to collapse the full
                // player back to the mini player.
                Box(
                    Modifier
                        .fillMaxWidth()
                        .collapseDrag(dragPx, dragActive, settleTick, dragVelocity)
                        .padding(top = 8.dp, bottom = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .width(40.dp)
                            .height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f))
                    )
                }
                TopAppBar(
                    title = { Text("Now Playing", style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = {
                        IconButton(onClick = { dismiss() }) { Icon(Icons.Filled.KeyboardArrowDown, "Collapse") }
                    },
                    actions = { SpeakerButton { showSpeakers = true }; PartyButton(nav, onClose) },
                    colors = androidx.compose.material3.TopAppBarDefaults.topAppBarColors(
                        containerColor = Color.Transparent
                    ),
                    modifier = Modifier.collapseDrag(dragPx, dragActive, settleTick, dragVelocity)
                )
            }
        }
    ) { padding ->
        if (ui.title.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(padding).padding(32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text("Nothing playing", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Pick something from your library and it will show up here.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Scaffold
        }

        val listState = rememberLazyListState()
        val showAudiobookControls = remember(ui.songId) {
            PlayerManager.isCurrentAudiobook()
        }
        // Fit-to-screen artwork: fixed square art made the transport
        // row slide under the queue-sheet peek (test3), but its 548dp
        // reserve overcorrected — art shrank to ~252dp on the Oppo
        // (360x800) with big side gaps (test4 screenshot). Actual
        // non-art stack: handle+top bar ~80, spacers 18, badge ~28,
        // actions 48 (+-10 shares that row now), seek ~68, transport
        // 76 = ~328dp; +84dp queue peek = ~412. Reserve 452 leaves
        // ~40dp slack, so art = width-48 (312dp, near full width) and
        // transport bottom ~672dp vs peek top 716dp. Classic reserves
        // ~96dp more for the title block under the art.
        val cfg = LocalConfiguration.current
        val compact = cfg.screenHeightDp < 900
        val immersiveArt = minOf(
            (cfg.screenWidthDp - 48).dp,
            (cfg.screenHeightDp - 452).coerceIn(240, 380).dp
        )
        val classicArt = minOf(
            (cfg.screenWidthDp - 48).dp, 340.dp,
            (cfg.screenHeightDp - 548).coerceIn(220, 340).dp
        )
        LazyColumn(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 24.dp),
            state = listState,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            item {
                Spacer(Modifier.height(8.dp))
                if (playerLayout == "immersive") {
                    // Immersive: full-width artwork with the title/artist
                    // overlaid on a bottom scrim. Still a swipe target.
                    Box(
                        Modifier.size(immersiveArt)
                            .then(artSlotModifier)
                            .clip(RoundedCornerShape(24.dp))
                            .coverGestures(
                                onTapLyrics = {
                                    scope.launch {
                                        try { listState.animateScrollToItem(2) }
                                        catch (_: Exception) { }
                                    }
                                },
                                onDoubleTapFavorite = {
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    vm.toggleFavorite(
                                        onDone = { starring -> favorite = starring },
                                        onError = { message ->
                                            UiEvents.show(message, playerOnly = true)
                                        }
                                    )
                                },
                                onLongPressMenu = { showPlayerMenu = true },
                                onSwipeNext = { PlayerManager.next() },
                                onSwipePrevious = { PlayerManager.previous() }
                            )
                            .collapseDrag(dragPx, dragActive, settleTick, dragVelocity)
                            .graphicsLayer {
                                val f = (dragPx.floatValue / screenHpx).coerceIn(0f, 1f)
                                scaleX = (1f - 0.30f * f) * artScale
                                scaleY = scaleX
                            }
                    ) {
                        if (ui.artworkUrl != null) {
                            val artPx = with(density) {
                                LocalConfiguration.current.screenWidthDp.dp.toPx()
                            }.toInt().coerceAtLeast(1)
                            val artReq = remember(ui.artworkUrl, artPx) {
                                coil.request.ImageRequest.Builder(context)
                                    .data(ui.artworkUrl).size(artPx, artPx)
                                    .crossfade(false).build()
                            }
                            AsyncImage(
                                artReq, null,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                        } else {
                            Box(
                                Modifier.fillMaxSize()
                                    .background(MaterialTheme.colorScheme.surfaceVariant),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Filled.MusicNote, null,
                                    modifier = Modifier.size(96.dp),
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                                )
                            }
                        }
                        Box(
                            Modifier.fillMaxSize().background(
                                // Stronger scrim (test4): the old 0.72
                            // bottom-only gradient left artwork's own
                            // printed title readable through ours —
                            // double-text mess. Darken from 35% down
                            // to 0.88 so overlaid text owns the zone.
                            Brush.verticalGradient(
                                    0.0f to Color.Transparent,
                                    0.35f to Color.Transparent,
                                    0.62f to Color.Black.copy(alpha = 0.55f),
                                    1.0f to Color.Black.copy(alpha = 0.88f)
                                )
                            )
                        )
                        Column(Modifier.align(Alignment.BottomStart).padding(20.dp)) {
                            Text(
                                ui.title,
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    shadow = androidx.compose.ui.graphics.Shadow(
                                        Color.Black.copy(alpha = 0.6f),
                                        androidx.compose.ui.geometry.Offset(0f, 2f), 8f)),
                                color = Color.White,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                ui.artist,
                                style = MaterialTheme.typography.bodyLarge.copy(
                                    shadow = androidx.compose.ui.graphics.Shadow(
                                        Color.Black.copy(alpha = 0.6f),
                                        androidx.compose.ui.geometry.Offset(0f, 1f), 6f)),
                                color = Color.White.copy(alpha = 0.88f),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            if (ui.album.isNotBlank()) {
                                Text(
                                    ui.album,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color.White.copy(alpha = 0.85f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(if (compact) 10.dp else 16.dp))
                } else {
                    // Classic: artwork card with the details below it.
                    // The album art is a first-class swipe target: a downward drag
                    // starting here collapses the player. Upward drags are left
                    // unconsumed so the queue underneath still scrolls.
                    Box(
                        Modifier.then(artSlotModifier).coverGestures(
                                onTapLyrics = {
                                    scope.launch {
                                        try { listState.animateScrollToItem(2) }
                                        catch (_: Exception) { }
                                    }
                                },
                                onDoubleTapFavorite = {
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    vm.toggleFavorite(
                                        onDone = { starring -> favorite = starring },
                                        onError = { message ->
                                            UiEvents.show(message, playerOnly = true)
                                        }
                                    )
                                },
                                onLongPressMenu = { showPlayerMenu = true },
                                onSwipeNext = { PlayerManager.next() },
                                onSwipePrevious = { PlayerManager.previous() }
                            )
                            .collapseDrag(dragPx, dragActive, settleTick, dragVelocity)
                            .graphicsLayer {
                                val f = (dragPx.floatValue / screenHpx).coerceIn(0f, 1f)
                                scaleX = (1f - 0.30f * f) * artScale
                                scaleY = scaleX
                            }
                    ) {
                        CoverArt(ui.artworkUrl, classicArt, 20.dp, coverId = ui.currentSong?.coverArt)
                    }
                    Spacer(Modifier.height(if (compact) 14.dp else 24.dp))
                    // Track-change morph (Q3): fade + rise, direction
                    // from queue index movement; marquee for long titles.
                    var prevIndex by remember { mutableIntStateOf(ui.currentIndex) }
                    val dir = if (ui.currentIndex >= prevIndex) 1 else -1
                    LaunchedEffect(ui.currentIndex) { prevIndex = ui.currentIndex }
                    androidx.compose.animation.AnimatedContent(
                        targetState = ui.title,
                        transitionSpec = {
                            (androidx.compose.animation.fadeIn(MotionTokens.small()) +
                                androidx.compose.animation.slideInVertically(MotionTokens.small()) { dir * it / 4 }) togetherWith
                                androidx.compose.animation.fadeOut(tween(110, easing = MotionTokens.EaseOut))
                        },
                        label = "playerTitle",
                        modifier = Modifier.then(stagger(0))
                    ) { title ->
                        MarqueeText(
                            title,
                            style = MaterialTheme.typography.headlineSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.clickable(
                                enabled = ui.currentSong?.albumId != null
                            ) {
                                ui.currentSong?.albumId?.let {
                                    onClose?.invoke(); nav.navigate(com.opus.music.ui.Routes.album(it))
                                }
                            }
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        ui.artist,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable(
                            enabled = ui.currentSong?.artistId != null
                        ) {
                            ui.currentSong?.artistId?.let {
                                onClose?.invoke(); nav.navigate(com.opus.music.ui.Routes.artist(it))
                            }
                        }
                    )
                }
                // Immersive already overlays the album on the art.
                if (playerLayout != "immersive" && ui.album.isNotBlank()) {
                    Text(
                        ui.album,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (showCoverHint) {
                    Spacer(Modifier.height(10.dp))
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Cover gestures: swipe to skip, swipe up or tap for lyrics, " +
                                "double-tap to favorite, long-press for more.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            showCoverHint = false
                            Graph.settings.setCoverHintSeen()
                        }) { Text("Got it") }
                    }
                }

                // Truthful quality badge (Phase E1): shows only the
                // fields the server actually reported for this track —
                // no invented "Hi-Res" claims.
                ui.currentSong?.let { s ->
                    val bits = buildList {
                        (s.suffix?.takeIf { it.isNotBlank() }
                            ?: s.contentType?.substringAfterLast('/')
                                ?.takeIf { it.isNotBlank() })
                            ?.let { add(it.uppercase()) }
                        s.bitRate?.takeIf { it > 0 }
                            ?.let { add("$it kbps") }
                        s.sampleRate?.takeIf { it > 0 }
                            ?.let { add("%.1f kHz".format(it / 1000f)) }
                        s.bitDepth?.takeIf { it > 0 }
                            ?.let { add("$it-bit") }
                        s.replayGain?.let {
                            add("RG %.1f dB".format(it.trackGain ?: 0.0))
                        }
                    }
                    val source = when {
                        casting != null -> "Casting to ${casting.device.name}"
                        downloaded -> "Downloaded"
                        else -> "Streaming"
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        (bits + source).joinToString("  •  "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.clickable { showSignal = true }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
                Spacer(Modifier.height(8.dp))

                // Favorite + download (+-10s for long tracks shares
                // this row since test4 — it used to float in its own
                // disconnected row and cost 48dp of artwork height).
                Row(horizontalArrangement = Arrangement.spacedBy(
                    if ((ui.currentSong?.duration ?: 0) > 600 && !showAudiobookControls) 2.dp else 8.dp)) {
                    IconButton(
                        onClick = {
                            vm.toggleFavorite(
                                onDone = { starring -> favorite = starring },
                                onError = { message ->
                                    UiEvents.show(message, playerOnly = true)
                                }
                            )
                        },
                        modifier = Modifier.semantics {
                            stateDescription = if (favorite) "On" else "Off"
                        }
                    ) {
                        Crossfade(targetState = favorite, animationSpec = tween(150, easing = MotionTokens.EaseOut), label = "favMorph") { fav ->
                            Icon(
                                if (fav) Icons.Filled.Favorite else Icons.Filled.FavoriteBorder,
                                if (fav) "Remove from favorites" else "Add to favorites",
                                tint = if (fav) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    com.opus.music.ui.DownloadRingButton(
                        downloaded = downloaded,
                        downloading = downloading,
                        progress = downloadProgress[ui.songId ?: ""],
                        justDone = downloadJustDone,
                        onClick = {
                            val song = ui.currentSong ?: return@DownloadRingButton
                            if (!downloading) {
                                scope.launchDownloadToggle(song, downloaded, playerOnly = true)
                            }
                        },
                        modifier = Modifier.semantics {
                            stateDescription = when {
                                downloading -> "Downloading"
                                downloaded -> "Downloaded"
                                else -> "Not downloaded"
                            }
                        }
                    )
                    if ((ui.currentSong?.duration ?: 0) > 600 && !showAudiobookControls) {
                        IconButton(onClick = { PlayerManager.seekBack() }) {
                            Icon(Icons.Filled.Replay10, "Back 10 seconds",
                                Modifier.size(26.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                        }
                        IconButton(onClick = { PlayerManager.seekForward() }) {
                            Icon(Icons.Filled.Forward10, "Forward 10 seconds",
                                Modifier.size(26.dp),
                                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.85f))
                        }
                    }
                    IconButton(
                        onClick = { showSleep = true },
                        modifier = Modifier.semantics {
                            stateDescription =
                                if (sleepMinutes != null) "On, $sleepMinutes minutes"
                                else "Off"
                        }
                    ) {
                        Icon(
                            Icons.Filled.Bedtime,
                            if (sleepMinutes != null)
                                "Sleep timer on, $sleepMinutes minutes"
                            else "Sleep timer",
                            tint = if (sleepMinutes != null)
                                MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Box {
                        IconButton(onClick = { showPlayerMenu = true }) {
                            Icon(
                                Icons.Filled.MoreVert, "More player options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(
                            expanded = showPlayerMenu,
                            onDismissRequest = { showPlayerMenu = false }
                        ) {
                            DropdownMenuItem(
                                text = { Text("Add to playlist") },
                                leadingIcon = { Icon(Icons.Filled.PlaylistAdd, null) },
                                onClick = {
                                    showPlayerMenu = false
                                    showAddToPlaylist = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Start radio") },
                                leadingIcon = { Icon(Icons.Filled.Radio, null) },
                                onClick = {
                                    showPlayerMenu = false
                                    ui.currentSong?.let { PlayerManager.startRadio(it) }
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Related songs") },
                                leadingIcon = { Icon(Icons.Filled.Radio, null) },
                                onClick = {
                                    showPlayerMenu = false
                                    showRelated = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("Rate this song") },
                                leadingIcon = { Icon(Icons.Filled.Star, null) },
                                onClick = {
                                    showPlayerMenu = false
                                    showRating = true
                                }
                            )
                            if (ui.currentSong?.albumId != null) {
                                DropdownMenuItem(
                                    text = { Text("Go to album") },
                                    onClick = {
                                        showPlayerMenu = false
                                        ui.currentSong?.albumId?.let {
                                            onClose?.invoke(); nav.navigate(com.opus.music.ui.Routes.album(it))
                                        }
                                    }
                                )
                            }
                            if (ui.currentSong?.artistId != null) {
                                DropdownMenuItem(
                                    text = { Text("Go to artist") },
                                    onClick = {
                                        showPlayerMenu = false
                                        ui.currentSong?.artistId?.let {
                                            onClose?.invoke(); nav.navigate(com.opus.music.ui.Routes.artist(it))
                                        }
                                    }
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Signal path") },
                                onClick = {
                                    showPlayerMenu = false
                                    showSignal = true
                                }
                            )
                        }
                    }
                }

                // Seek bar (leaf: collects the isolated position flow,
                // so ticks recompose only this block — Phase C4). The
                // waveform contour (F2) appears once on-device analysis
                // has cached one for this track.
                val waveSong = ui.currentSong
                var wavePeaks by remember(ui.songId) {
                    mutableStateOf<FloatArray?>(
                        waveSong?.let {
                            com.opus.music.player.WaveformRepository
                                .peaks(context, it.id)
                        }
                    )
                }
                LaunchedEffect(ui.songId) {
                    val s = waveSong ?: return@LaunchedEffect
                    com.opus.music.player.WaveformRepository
                        .ensure(context, s)
                    var tries = 0
                    while (wavePeaks == null && tries < 30) {
                        delay(2000)
                        wavePeaks = com.opus.music.player.WaveformRepository
                            .peaks(context, s.id)
                        tries++
                    }
                }
                Box(Modifier.then(stagger(1))) { SeekBarLeaf(vm, peaks = wavePeaks, accent = accentColor) }
                Spacer(Modifier.height(if (compact) 2.dp else 8.dp))

                // Main controls
                Row(
                    Modifier.fillMaxWidth().then(stagger(2)),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(contentAlignment = Alignment.BottomCenter) {
                        IconButton(
                            onClick = { PlayerManager.toggleShuffle() },
                            modifier = Modifier.semantics {
                                stateDescription = if (ui.shuffle) "On" else "Off"
                            }
                        ) {
                            Icon(
                                Icons.Filled.Shuffle, "Shuffle",
                                Modifier.size(26.dp),
                                // Inactive = clear secondary, not the
                                // dim grey that read as disabled (test4).
                                tint = if (ui.shuffle) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                            )
                        }
                        if (ui.shuffle) Box(
                            Modifier.size(5.dp).clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                    IconButton(onClick = {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        PlayerManager.previous()
                    }, modifier = Modifier.size(52.dp)) {
                        Icon(Icons.Filled.SkipPrevious, "Previous", Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Box(contentAlignment = Alignment.Center) {
                    // Buffering orbit ring (1.4.8-test): arc orbits
                    // OUTSIDE the lit circle; glyph stays visible.
                    // Suppressed while casting, as before.
                    com.opus.music.ui.OrbitRing(
                        active = buffering && casting == null,
                        color = heroAccentColor ?: MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(90.dp)
                    )
                    LitCircleButton(
                        base = heroAccentColor ?: MaterialTheme.colorScheme.primary,
                        contentColor = accentIconColor,
                        size = 76.dp,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            PlayerManager.togglePlayPause()
                        },
                        onLongClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            PlayerManager.stopAndClear()
                            UiEvents.show("Stopped and queue cleared", playerOnly = true)
                        },
                        modifier = Modifier.semantics {
                            stateDescription = if (ui.isPlaying) "Playing" else "Paused"
                        }
                    ) {
                        PlayPauseIcon(ui.isPlaying, Modifier.size(40.dp),
                            tint = accentIconColor)
                    }
                    }
                    Box(
                        Modifier.size(52.dp)
                            .clip(CircleShape)
                            .combinedClickable(
                                onClick = {
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.TextHandleMove
                                    )
                                    PlayerManager.next()
                                },
                                onLongClick = {
                                    haptic.performHapticFeedback(
                                        HapticFeedbackType.LongPress
                                    )
                                    if (!PlayerManager.skipToNextAlbum()) {
                                        UiEvents.show(
                                            "No next album in the queue",
                                            playerOnly = true
                                        )
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Filled.SkipNext, "Next, long-press for next album", Modifier.size(36.dp), tint = MaterialTheme.colorScheme.onSurface)
                    }
                    Box(contentAlignment = Alignment.BottomCenter) {
                    IconButton(
                        onClick = {
                            PlayerManager.cycleRepeat()
                            UiEvents.show(
                                when (ui.repeatMode) {
                                    M3Player.REPEAT_MODE_OFF -> "Repeat all"
                                    M3Player.REPEAT_MODE_ALL -> "Repeat one"
                                    else -> "Repeat off"
                                },
                                playerOnly = true
                            )
                        },
                        modifier = Modifier.semantics {
                            stateDescription = when (ui.repeatMode) {
                                M3Player.REPEAT_MODE_ONE -> "Repeat one"
                                M3Player.REPEAT_MODE_ALL -> "Repeat all"
                                else -> "Off"
                            }
                        }
                    ) {
                        val (icon, active) = when (ui.repeatMode) {
                            M3Player.REPEAT_MODE_ONE -> Icons.Filled.RepeatOne to true
                            M3Player.REPEAT_MODE_ALL -> Icons.Filled.Repeat to true
                            else -> Icons.Filled.Repeat to false
                        }
                        Icon(
                            icon,
                            when (ui.repeatMode) {
                                M3Player.REPEAT_MODE_ONE -> "Repeat one, tap to turn off"
                                M3Player.REPEAT_MODE_ALL -> "Repeat all, tap for repeat one"
                                else -> "Repeat off, tap to repeat all"
                            },
                            modifier = Modifier.size(26.dp),
                            tint = if (active) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.78f)
                        )
                    }
                    if (ui.repeatMode != M3Player.REPEAT_MODE_OFF) Box(
                        Modifier.size(5.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary)
                    )
                    }
                }

                // Speaker volume while casting (F2) — hardware keys work
                // too, but the slider is discoverable.
                if (casting != null) {
                    Spacer(Modifier.height(12.dp))
                    CastVolumeRow(casting.device.name)
                }

                // Ambient contour visualizer (Phase F4): bars sampled
                // from the cached loudness contour around the playhead —
                // no mic permission, no Visualizer API. Animates only
                // while playing; frozen under reduce-motion.
                if (wavePeaks != null) {
                    Spacer(Modifier.height(if (compact) 12.dp else 20.dp))
                    ContourVisualizer(vm, wavePeaks!!, accentColor)
                }
                Spacer(Modifier.height(if (compact) 12.dp else 24.dp))
            }

            // Audiobook mode: speed cycler + bookmark button.
            if (ui.currentSong != null && showAudiobookControls) {
                item {
                    AudiobookControls(ui.currentSong!!)
                    Spacer(Modifier.height(8.dp))
                }
            }

            // Synced lyrics (tap a line to seek).
            if (ui.currentSong != null) {
                item {
                    LyricsSection(ui.currentSong!!, vm.playbackPosition)
                    Spacer(Modifier.height(8.dp))
                }
            }

            // The queue itself moved into the detented QueueSheet
            // overlaying the player's bottom (Phase D4) — same
            // PlayerManager queue, new container (clash C-5).
            item { Spacer(Modifier.height(144.dp)) }
        }
    }
    // Detented queue sheet (Phase D4): rides inside the translated
    // player so it collapses with it; peek shows next-up, drag the
    // handle to half or full.
    com.opus.music.ui.QueueSheet(
        queue = ui.queue,
        currentIndex = ui.currentIndex,
        shuffle = ui.shuffle,
        modifier = Modifier.align(Alignment.BottomCenter)
    )
    } // end swipe-dismiss Box
    // Morph landing replica (Phase D1): as the collapse progresses a
    // mini-player lookalike fades in at the screen's bottom, so the
    // gesture lands visually ON the real MiniPlayer that takes over
    // after the pop.
    if (ui.title.isNotEmpty() && overlayProgress == null) {
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer {
                    val f = (dragPx.floatValue / screenHpx).coerceIn(0f, 1f)
                    alpha = ((f - 0.55f) / 0.45f).coerceIn(0f, 1f)
                }
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CoverArt(ui.artworkUrl, 44.dp, 8.dp, coverId = ui.currentSong?.coverArt)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ui.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                    Text(ui.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                }
                Icon(
                    if (ui.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    null, Modifier.size(28.dp)
                )
            }
        }
    }
    com.opus.music.ui.StackedToastHost(
        toasts = playerToasts,
        onDismiss = { playerToasts.remove(it) },
        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 84.dp)
    )
    if (showSpeakers) {
        com.opus.music.ui.SpeakerSheet(
            onDismiss = { showSpeakers = false },
            onOpenSettings = {
                showSpeakers = false
                onClose?.invoke(); nav.navigate("settings/speakers")
            }
        )
    }
    if (showSleep) SleepTimerDialog { showSleep = false }
    if (showAddToPlaylist) {
        ui.currentSong?.let { song ->
            com.opus.music.ui.AddToPlaylistDialog(
                songs = listOf(song), playerOnly = true,
                onDismiss = { showAddToPlaylist = false }
            )
        }
    }
    if (showRelated) {
        ui.currentSong?.let { song ->
            RelatedSongsDialog(song) { showRelated = false }
        }
    }
    if (showRating) {
        ui.currentSong?.let { song ->
            RatingDialog(song) { showRating = false }
        }
    }
    if (showSignal) {
        ui.currentSong?.let { song ->
            SignalPathDialog(song, downloaded, casting?.device?.name) {
                showSignal = false
            }
        }
    }
    } // end morph root Box
}

/**
 * Pull-down-to-collapse gesture shared by the full player's drag handle, top
 * bar, and album artwork.
 *
 * Only downward drags are claimed: an upward drag is deliberately left
 * unconsumed so a scrolling parent (the queue list) keeps working when the
 * gesture starts on the artwork. The sheet offset is driven live through
 * [dragPx]; [dragActive] guards the settle effect while a finger is down and
 * [settleTick] triggers it on release. The state *objects* are used as
 * pointer-input keys (stable identities), so the gesture block never
 * restarts mid-drag when their values change on recomposition.
 */
private fun Modifier.collapseDrag(
    dragPx: MutableFloatState,
    dragActive: MutableState<Boolean>,
    settleTick: MutableIntState,
    velocityPx: MutableFloatState,
    maxPx: Float = 800f,
): Modifier = pointerInput(dragPx, dragActive, settleTick) {
    awaitEachGesture {
        val down = awaitFirstDown()
        var dragging = false
        awaitVerticalTouchSlopOrCancellation(down.id) { change, overSlop ->
            if (overSlop > 0f) {
                change.consume()
                dragging = true
            }
        }
        if (!dragging) return@awaitEachGesture
        dragActive.value = true
        // Velocity tracking (Phase D1): the settle/dismiss springs are
        // seeded with the finger's release velocity, so the sheet keeps
        // the gesture's momentum instead of restarting from zero.
        var vel = 0f
        var lastT = down.uptimeMillis
        try {
            val pid = down.id
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == pid } ?: break
                if (!change.pressed) break
                val dy = change.positionChange().y
                if (dy != 0f) {
                    change.consume()
                    // Rubber-banding: past maxPx the sheet resists
                    // (excess counts for only 35%).
                    val raw = dragPx.floatValue + dy
                    dragPx.floatValue = when {
                        raw > maxPx -> maxPx + (raw - maxPx) * 0.35f
                        raw < 0f -> 0f
                        else -> raw
                    }
                    val dt = (change.uptimeMillis - lastT).coerceAtLeast(1)
                    val inst = dy / dt * 1000f
                    vel = vel * 0.65f + inst * 0.35f
                    lastT = change.uptimeMillis
                }
                if (event.changes.all { !it.pressed }) break
            }
        } finally {
            velocityPx.floatValue = vel
            dragActive.value = false
            settleTick.intValue++
        }
    }
}

/**
 * Now Playing entry point for speaker casting. Jumps straight to the
 * Speakers settings section (Sonos / Chromecast / AirPlay discovery) so the
 * cast control is one tap away from the player. Tinted primary while a
 * cast session is active.
 */
@Composable
private fun SpeakerButton(onClick: () -> Unit) {
    val castState by com.opus.music.cast.CastManager.state.collectAsStateWithLifecycle()
    val active = castState is com.opus.music.cast.CastState.Casting
    IconButton(onClick = onClick) {
        Icon(
            Icons.Filled.Speaker, "Speakers",
            tint = if (active) MaterialTheme.colorScheme.primary
                   else MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * Seek bar + time labels as a leaf composable (Phase C4): the only part
 * of the player that collects the 400 ms position flow.
 * Phase D3: the thumb grows while scrubbing and a haptic tick fires
 * every 5 s boundary crossed. Phase F2: when a loudness contour exists
 * for the track, the track renders as waveform bars (progress-tinted);
 * until then it's the standard track.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBarLeaf(
    vm: PlayerViewModel,
    peaks: FloatArray? = null,
    accent: Color? = null
) {
    val pos by vm.playbackPosition.collectAsStateWithLifecycle()
    var override by remember { mutableStateOf<Float?>(null) }
    val haptic = LocalHapticFeedback.current
    var lastTickBucket by remember { mutableIntStateOf(-1) }
    val duration = pos.durationMs.coerceAtLeast(1)
    val scrubbing = override != null
    val thumbSize by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (scrubbing) 24.dp else 18.dp,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "scrubber-thumb"
    )
    val primary = accent ?: MaterialTheme.colorScheme.primary
    val sliderColors = androidx.compose.material3.SliderDefaults.colors(
        thumbColor = primary,
        activeTrackColor = primary
    )
    Column(Modifier.fillMaxWidth()) {
        Slider(
            value = override ?: pos.positionMs.toFloat()
                .coerceIn(0f, duration.toFloat()),
            onValueChange = { v ->
                override = v
                val bucket = (v / 5000f).toInt()
                if (bucket != lastTickBucket) {
                    lastTickBucket = bucket
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                }
            },
            onValueChangeFinished = {
                override?.let { PlayerManager.seekTo(it.toLong()) }
                override = null
                lastTickBucket = -1
            },
            valueRange = 0f..duration.toFloat(),
            modifier = Modifier.fillMaxWidth(),
            colors = sliderColors,
            thumb = {
                Box(
                    Modifier.size(thumbSize)
                        .clip(CircleShape)
                        .background(primary)
                )
            },
            track = { state ->
                if (peaks != null && peaks.isNotEmpty()) {
                    WaveformTrack(state, peaks, primary, scrubbing = scrubbing)
                } else {
                    // Track thickens while grabbed (1.4.8-test).
                    val trackH by androidx.compose.animation.core.animateDpAsState(
                        targetValue = if (scrubbing) 7.dp else 4.dp,
                        animationSpec = MotionTokens.press(), label = "seekTrackH"
                    )
                    val frac = if (state.valueRange.endInclusive > state.valueRange.start)
                        (state.value - state.valueRange.start) /
                            (state.valueRange.endInclusive - state.valueRange.start)
                    else 0f
                    Box(
                        Modifier.fillMaxWidth().height(trackH)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            Modifier.fillMaxWidth(frac.coerceIn(0f, 1f)).height(trackH)
                                .clip(CircleShape).background(primary)
                        )
                    }
                }
            }
        )
        var showRemaining by remember { mutableStateOf(true) }
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                formatDurationMs(override?.toLong() ?: pos.positionMs),
                style = MaterialTheme.typography.bodySmall.tabular()
            )
            // Tap toggles total <-> -remaining.
            Box(
                Modifier
                    .clickable { showRemaining = !showRemaining }
                    .padding(horizontal = 8.dp, vertical = 12.dp)
                    .semantics {
                        stateDescription =
                            if (showRemaining) "Showing time remaining"
                            else "Showing total time"
                    }
            ) {
                Text(
                    if (showRemaining) {
                        val remain = (pos.durationMs -
                            (override?.toLong() ?: pos.positionMs)).coerceAtLeast(0)
                        "-" + formatDurationMs(remain)
                    } else {
                        formatDurationMs(pos.durationMs)
                    },
                    style = MaterialTheme.typography.bodySmall.tabular()
                )
            }
        }
    }
}

/** Waveform bars as the slider's track (drawn from the cached contour). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaveformTrack(
    state: androidx.compose.material3.SliderState,
    peaks: FloatArray,
    activeColor: Color,
    scrubbing: Boolean = false
) {
    val inactive = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
    val frac = if (state.valueRange.endInclusive > state.valueRange.start)
        (state.value - state.valueRange.start) /
            (state.valueRange.endInclusive - state.valueRange.start)
    else 0f
    val waveH by androidx.compose.animation.core.animateDpAsState(
        targetValue = if (scrubbing) 36.dp else 30.dp,
        animationSpec = MotionTokens.press(), label = "waveH"
    )
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(waveH)) {
        val n = peaks.size
        if (n == 0) return@Canvas
        val slot = size.width / n
        val barW = (slot * 0.55f).coerceAtLeast(1.5f)
        val midY = size.height / 2f
        for (i in 0 until n) {
            val h = (peaks[i].coerceIn(0.05f, 1f)) * size.height
            val x = i * slot + (slot - barW) / 2f
            drawRoundRect(
                color = if (i.toFloat() / n <= frac) activeColor else inactive,
                topLeft = androidx.compose.ui.geometry.Offset(x, midY - h / 2f),
                size = androidx.compose.ui.geometry.Size(barW, h),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
            )
        }
    }
}

/**
 * Ambient visualizer (Phase F4): bars sampled from the cached
 * loudness contour around the playhead. Driven by analysis data —
 * NOT the Android Visualizer API (which would need RECORD_AUDIO).
 * Animates only while playing (battery); frozen under reduce-motion.
 */
@Composable
private fun ContourVisualizer(
    vm: PlayerViewModel,
    peaks: FloatArray,
    accent: Color?
) {
    val pos by vm.playbackPosition.collectAsStateWithLifecycle()
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val reduce = com.opus.music.ui.rememberReduceMotion()
    var phase by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(ui.isPlaying, reduce) {
        if (!ui.isPlaying || reduce) return@LaunchedEffect
        while (true) {
            delay(90)
            phase += 0.45f
        }
    }
    val barColor = accent ?: MaterialTheme.colorScheme.primary
    val frac = if (pos.durationMs > 0)
        (pos.positionMs.toFloat() / pos.durationMs).coerceIn(0f, 1f)
    else 0f
    androidx.compose.foundation.Canvas(Modifier.fillMaxWidth().height(30.dp)) {
        if (peaks.isEmpty()) return@Canvas
        val bars = 36
        val bw = size.width / bars
        val center = (frac * peaks.size).toInt()
        for (i in 0 until bars) {
            val idx = (center - bars / 2 + i).coerceIn(0, peaks.size - 1)
            val base = peaks[idx]
            val wob = if (ui.isPlaying && !reduce)
                0.78f + 0.22f * kotlin.math.sin(phase + i * 0.55f)
            else 1f
            val h = (base * wob * size.height).coerceAtLeast(2f)
            drawRoundRect(
                color = barColor.copy(alpha = 0.25f + 0.55f * base),
                topLeft = androidx.compose.ui.geometry.Offset(
                    i * bw + bw * 0.22f, (size.height - h) / 2f
                ),
                size = androidx.compose.ui.geometry.Size(bw * 0.56f, h),
                cornerRadius = androidx.compose.ui.geometry
                    .CornerRadius(bw * 0.28f, bw * 0.28f)
            )
        }
    }
}


/**
 * Fixed cover gestures (Poweramp/Plexamp pattern, no settings maze):
 * tap = lyrics, double-tap = favorite, long-press = menu,
 * swipe left/right = next/previous, swipe up = lyrics.
 * Downward drags are left to collapseDrag; every gesture has a
 * visible button alternative.
 */
private fun Modifier.coverGestures(
    onTapLyrics: () -> Unit,
    onDoubleTapFavorite: () -> Unit,
    onLongPressMenu: () -> Unit,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit
): Modifier = this
    .pointerInput(onTapLyrics, onDoubleTapFavorite, onLongPressMenu) {
        detectTapGestures(
            onTap = { onTapLyrics() },
            onDoubleTap = { onDoubleTapFavorite() },
            onLongPress = { onLongPressMenu() }
        )
    }
    .pointerInput(onSwipeNext, onSwipePrevious, onTapLyrics) {
        awaitEachGesture {
            val down = awaitFirstDown()
            var totalX = 0f
            var totalY = 0f
            var claimed = false
            awaitTouchSlopOrCancellation(down.id) { change, overSlop ->
                val dx = change.position.x - down.position.x
                val dy = change.position.y - down.position.y
                // Claim only horizontal or upward drags; downward is
                // the collapse gesture's territory.
                if (kotlin.math.abs(dx) > kotlin.math.abs(dy) || dy < 0f) {
                    change.consume()
                    claimed = true
                    totalX = dx
                    totalY = dy
                }
            }
            if (!claimed) return@awaitEachGesture
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!change.pressed) break
                change.consume()
                totalX = change.position.x - down.position.x
                totalY = change.position.y - down.position.y
                if (event.changes.all { !it.pressed }) break
            }
            val threshold = 72f
            when {
                totalX <= -threshold &&
                    kotlin.math.abs(totalX) > kotlin.math.abs(totalY) -> onSwipeNext()
                totalX >= threshold &&
                    kotlin.math.abs(totalX) > kotlin.math.abs(totalY) -> onSwipePrevious()
                totalY <= -threshold -> onTapLyrics()
            }
        }
    }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SleepTimerDialog(onDismiss: () -> Unit) {
    val active by PlayerManager.sleepMinutes.collectAsStateWithLifecycle()
    val endsAt by PlayerManager.sleepEndsAt.collectAsStateWithLifecycle()
    var endOfTrack by remember {
        mutableStateOf(Graph.settings.isSleepEndOfTrack())
    }
    val casting = com.opus.music.cast.CastManager.isCasting
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Sleep timer") },
        text = {
            Column {
                if (active != null && endsAt != null) {
                    val minsLeft = ((endsAt!! - System.currentTimeMillis()) / 60_000L)
                        .coerceAtLeast(0)
                    Text(
                        "On — about $minsLeft min left" +
                            if (casting) ". The speaker will pause." else ".",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(15, 30, 60, 90).forEach { mins ->
                        FilterChip(
                            selected = active == mins,
                            onClick = {
                                Graph.settings.setSleepEndOfTrack(endOfTrack)
                                PlayerManager.setSleepTimer(
                                    mins,
                                    fadeMinutes = Graph.settings.getSleepFadeMin(),
                                    endOfTrack = endOfTrack
                                )
                                onDismiss()
                            },
                            label = { Text("${mins}m") }
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FilterChip(
                        selected = endOfTrack,
                        onClick = { endOfTrack = !endOfTrack },
                        label = { Text("End of track") }
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Finish the current song first",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        },
        confirmButton = {
            if (active != null) {
                TextButton(onClick = {
                    PlayerManager.setSleepTimer(null)
                    onDismiss()
                }) { Text("Turn off") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun RelatedSongsDialog(
    seed: com.opus.music.network.Song,
    onDismiss: () -> Unit
) {
    var songs by remember(seed.id) {
        mutableStateOf<List<com.opus.music.network.Song>?>(null)
    }
    LaunchedEffect(seed.id) {
        songs = try {
            com.opus.music.player.RadioEngine.similarTo(seed, setOf(seed.id), 20)
        } catch (_: Exception) { emptyList() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Related songs") },
        text = {
            val list = songs
            when {
                list == null -> Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center
                ) { CircularProgressIndicator() }
                list.isEmpty() -> Text(
                    "No related songs found on your server yet."
                )
                else -> Column(
                    Modifier.height(360.dp)
                ) {
                    androidx.compose.foundation.lazy.LazyColumn {
                        itemsIndexed(list, key = { i, s -> "$i-${s.id}" }) { _, song ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        PlayerManager.playSongs(
                                            list, list.indexOf(song), Graph.downloads
                                        )
                                        onDismiss()
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CoverArt(
                                    com.opus.music.Session.client
                                        ?.coverArtUrl(song.coverArt, 200),
                                    44.dp, 8.dp, coverId = song.coverArt
                                )
                                Spacer(Modifier.width(10.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(song.title, maxLines = 1,
                                        overflow = TextOverflow.Ellipsis)
                                    Text(
                                        song.artist.orEmpty(), maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = {
                                    PlayerManager.playNext(song, Graph.downloads)
                                    UiEvents.show(
                                        "Playing next: ${song.title}",
                                        playerOnly = true
                                    )
                                }) {
                                    Icon(Icons.Filled.PlaylistAdd, "Play next")
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                PlayerManager.startRadio(seed)
                onDismiss()
            }) { Text("Start radio") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}

@Composable
private fun RatingDialog(
    song: com.opus.music.network.Song,
    onDismiss: () -> Unit
) {
    var rating by remember(song.id) { mutableIntStateOf(song.userRating ?: 0) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rate this song") },
        text = {
            Column {
                Text(
                    song.title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    (1..5).forEach { star ->
                        IconButton(onClick = {
                            rating = if (rating == star) 0 else star
                            val chosen = rating
                            PlayerManager.updateQueueSongRating(song.id, chosen)
                            scope.launch {
                                try {
                                    com.opus.music.Session.music
                                        ?.setRating(song.id, chosen)
                                    UiEvents.show(
                                        if (chosen == 0) "Rating cleared"
                                        else "Rated $chosen of 5",
                                        playerOnly = true
                                    )
                                } catch (_: Exception) {
                                    UiEvents.show(
                                        "Couldn't save the rating",
                                        playerOnly = true
                                    )
                                }
                            }
                        }) {
                            Icon(
                                if (star <= rating) Icons.Filled.Star
                                else Icons.Filled.StarBorder,
                                "Rate $star",
                                tint = if (star <= rating)
                                    MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                }
                Text(
                    "Ratings live on your server and help mixes pick better.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Done") }
        }
    )
}

@Composable
private fun SignalPathDialog(
    song: com.opus.music.network.Song,
    downloaded: Boolean,
    castDevice: String?,
    onDismiss: () -> Unit
) {
    val streamBitrate = Graph.settings.getStreamBitrate()
    val rows = buildList {
        add("Song" to song.title)
        song.suffix?.takeIf { it.isNotBlank() }?.let {
            add("Format" to it.uppercase())
        }
        song.bitRate?.takeIf { it > 0 }?.let { add("File bitrate" to "$it kbps") }
        song.sampleRate?.takeIf { it > 0 }?.let {
            add("Sample rate" to "%.1f kHz".format(it / 1000f))
        }
        song.bitDepth?.takeIf { it > 0 }?.let { add("Bit depth" to "$it-bit") }
        add(
            "Source" to when {
                castDevice != null -> "Your server → $castDevice"
                downloaded -> "Downloaded on this phone"
                streamBitrate > 0 -> "Streaming at up to $streamBitrate kbps"
                else -> "Streaming original quality"
            }
        )
        add(
            "Crossfade" to Graph.settings.getCrossfadeSec().let {
                if (it <= 0) "Off" else "${it}s (same-album tracks never overlap)"
            }
        )
        add(
            "ReplayGain" to when (Graph.settings.getReplayGainMode()) {
                "album" -> "Album"
                "off" -> "Off"
                else -> "Track"
            }
        )
        add("EQ" to if (Graph.settings.isEqEnabled()) "On" else "Off")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Signal path") },
        text = {
            Column {
                rows.forEach { (label, value) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp)
                    ) {
                        Text(
                            label,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.width(110.dp)
                        )
                        Text(value, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        }
    )
}
