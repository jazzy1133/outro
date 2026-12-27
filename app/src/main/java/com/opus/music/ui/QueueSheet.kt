package com.opus.music.ui

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitVerticalTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlaylistPlay
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.opus.music.Graph
import com.opus.music.player.PlayerManager
import com.opus.music.ui.vm.QueueEntry
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * The queue as a detented sheet inside the player (Phase D4).
 *
 * Three detents — Peek (next-up bar, 84 dp), Half (48% of the screen),
 * Full (94%) — reached by dragging the header or tapping it to cycle.
 * It renders the SAME PlayerManager queue the old in-scroll section
 * did (clash C-5: one queue, new container), so Party Queue adds,
 * vote reorders and cast queue edits appear identically.
 *
 * Rows: tap plays, swipe right = play next, swipe left = remove —
 * both swipes offer Undo; long-press drag reorders with
 * animateItem glides on the rest of the list.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
fun QueueSheet(
    queue: List<QueueEntry>,
    currentIndex: Int,
    modifier: Modifier = Modifier,
    shuffle: Boolean = false
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptic = LocalHapticFeedback.current
    var showSaveQueue by remember { mutableStateOf(false) }
    var addToPlaylistSong by remember { mutableStateOf<com.opus.music.network.Song?>(null) }
    if (showSaveQueue) {
        CreatePlaylistDialog(
            title = "Save queue as playlist",
            songs = PlayerManager.queueSongs.value.filter { !it.id.startsWith("radio:") },
            playerOnly = true,
            onDismiss = { showSaveQueue = false }
        )
    }
    addToPlaylistSong?.let { song ->
        AddToPlaylistDialog(
            songs = listOf(song), playerOnly = true,
            onDismiss = { addToPlaylistSong = null }
        )
    }

    // Reorder state (moved here from the old in-scroll queue).
    var dragFrom by remember { mutableIntStateOf(-1) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    val rowHpx = with(density) { 64.dp.toPx() }
    val queueSize = queue.size
    val dragTo = if (dragFrom >= 0 && queueSize > 0)
        (dragFrom + (dragOffsetY / rowHpx).roundToInt()).coerceIn(0, queueSize - 1)
    else -1

    BoxWithConstraints(modifier.fillMaxWidth()) {
        val screenHpx = with(density) { maxHeight.toPx() }
        val peekPx = with(density) { 84.dp.toPx() }
        val halfPx = screenHpx * 0.48f
        val fullPx = screenHpx * 0.94f
        val sheetPx = remember { mutableFloatStateOf(0f) }
        if (sheetPx.floatValue == 0f) sheetPx.floatValue = peekPx
        val headerPx = with(density) { 56.dp.toPx() }

        // Snap animation job: a new finger grab (header drag or
        // list nested-scroll) cancels it instantly so the sheet
        // is interruptible/reversible mid-animation instead of
        // fighting the finger (1.4.8-test2).
        var snapJob by remember { mutableStateOf<Job?>(null) }
        fun snapTo(target: Float, velocity: Float = 0f) {
            snapJob?.cancel()
            snapJob = scope.launch {
                animate(
                    sheetPx.floatValue, target,
                    initialVelocity = velocity,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioNoBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                ) { v, _ -> sheetPx.floatValue = v }
            }
        }
        // Sheet follows the finger 1:1 (header drag below); on
        // release a fling carries to the next detent in that
        // direction, a slow release settles to the nearest
        // (1.4.8-test follow-then-snap). No bounce: NoBouncy spring.
        fun settle(velocity: Float = 0f) {
            val cur = sheetPx.floatValue
            val detents = listOf(peekPx, halfPx, fullPx)
            val target = when {
                velocity > 800f -> detents.firstOrNull { it > cur + 1f } ?: fullPx
                velocity < -800f -> detents.lastOrNull { it < cur - 1f } ?: peekPx
                else -> detents.minByOrNull { kotlin.math.abs(it - cur) } ?: peekPx
            }
            snapTo(target, velocity)
        }

        // ---- nested-scroll handoff (1.4.8-test2) ----
        // The queue list and the sheet share one vertical gesture,
        // standard bottom-sheet arbitration:
        //  - finger up: sheet expands to Full FIRST, then the
        //    list scrolls (so half -> full is a swipe, not a tap)
        //  - finger down: list scrolls back to its top first,
        //    leftover drag collapses the sheet 1:1
        //  - release/fling: sheet settles velocity+position aware
        // Horizontal row swipes and long-press reorder never enter
        // nested scroll (vertical only / scroll disabled in reorder).
        val listState = androidx.compose.foundation.lazy.rememberLazyListState()
        val sheetNestedScroll = remember(peekPx, halfPx, fullPx) {
            object : NestedScrollConnection {
                override fun onPreScroll(
                    available: Offset, source: NestedScrollSource
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val dy = available.y
                    val cur = sheetPx.floatValue
                    return when {
                        // Finger up (dy<0): expand sheet first.
                        dy < 0f && cur < fullPx - 0.5f -> {
                            snapJob?.cancel()
                            val consumed = maxOf(dy, -(fullPx - cur))
                            sheetPx.floatValue = cur - consumed
                            Offset(0f, consumed)
                        }
                        // Finger down (dy>0) with list already at
                        // top: collapse sheet first.
                        dy > 0f && cur > peekPx + 0.5f &&
                            !listState.canScrollBackward -> {
                            snapJob?.cancel()
                            val consumed = minOf(dy, cur - peekPx)
                            sheetPx.floatValue = cur - consumed
                            Offset(0f, consumed)
                        }
                        else -> Offset.Zero
                    }
                }

                override fun onPostScroll(
                    consumed: Offset, available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    if (source != NestedScrollSource.UserInput) return Offset.Zero
                    val dy = available.y
                    val cur = sheetPx.floatValue
                    // Leftover finger-down drag after the list hit
                    // its top mid-gesture: hand it to the sheet so
                    // the collapse continues without re-grabbing.
                    return if (dy > 0f && cur > peekPx + 0.5f) {
                        snapJob?.cancel()
                        val take = minOf(dy, cur - peekPx)
                        sheetPx.floatValue = cur - take
                        Offset(0f, take)
                    } else Offset.Zero
                }

                override suspend fun onPreFling(available: Velocity): Velocity {
                    val cur = sheetPx.floatValue
                    val between = detentsBetween(cur, peekPx, halfPx, fullPx)
                    // Sheet-height velocity: finger up = expand.
                    val sheetVel = -available.y
                    val sheetOwns = between ||
                        (sheetVel > 800f && cur < fullPx - 0.5f) ||
                        (sheetVel < -800f && cur > peekPx + 0.5f &&
                            !listState.canScrollBackward)
                    return if (sheetOwns) {
                        settle(sheetVel)
                        available
                    } else Velocity.Zero
                }

                override suspend fun onPostFling(
                    consumed: Velocity, available: Velocity
                ): Velocity {
                    val cur = sheetPx.floatValue
                    // List fling died at its top with downward
                    // leftover: collapse the sheet with it.
                    return if (available.y > 0f && cur > peekPx + 0.5f) {
                        settle(-available.y)
                        available
                    } else Velocity.Zero
                }
            }
        }

        Column(
            Modifier
                .fillMaxWidth()
                .height(with(density) { sheetPx.floatValue.toDp() })
                .shadow(16.dp, RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            // ---- header: drag handle + next-up summary ----
            Column(
                Modifier
                    .fillMaxWidth()
                    // ONE gesture handler for the header (1.4.8-test2).
                    // vc37 stacked a separate .clickable AFTER this
                    // pointerInput; the tap detector consumed the
                    // down in the Main pass before awaitFirstDown
                    // (requireUnconsumed) ever saw it, so the drag
                    // never started and tap-to-cycle was the only
                    // way up. Now: vertical drag follows the finger
                    // 1:1 (primary), a clean tap still cycles
                    // detents (secondary affordance only).
                    .pointerInput(peekPx, halfPx, fullPx) {
                        awaitEachGesture {
                            val down = awaitFirstDown()
                            // Grabbing the sheet kills any running
                            // snap so it can reverse mid-animation.
                            snapJob?.cancel()
                            val tracker = VelocityTracker()
                            tracker.addPosition(down.uptimeMillis, down.position)
                            var dragging = false
                            val slopChange =
                                awaitVerticalTouchSlopOrCancellation(down.id) { change, over ->
                                    if (over != 0f) {
                                        change.consume()
                                        dragging = true
                                        // Apply the overshoot so the
                                        // sheet starts moving WITH the
                                        // finger, not after a dead zone.
                                        sheetPx.floatValue =
                                            (sheetPx.floatValue - over)
                                                .coerceIn(peekPx, fullPx)
                                    }
                                }
                            if (!dragging) {
                                // No vertical slop: tap cycles
                                // detents if the finger lifts clean.
                                if (slopChange == null) {
                                    val cur = sheetPx.floatValue
                                    snapTo(
                                        when {
                                            cur < halfPx - 1f -> halfPx
                                            cur < fullPx - 1f -> fullPx
                                            else -> peekPx
                                        }
                                    )
                                }
                                return@awaitEachGesture
                            }
                            try {
                                val pid = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change =
                                        event.changes.firstOrNull { it.id == pid } ?: break
                                    tracker.addPosition(
                                        change.uptimeMillis, change.position
                                    )
                                    if (!change.pressed) break
                                    val dy = change.positionChange().y
                                    if (dy != 0f) {
                                        change.consume()
                                        sheetPx.floatValue =
                                            (sheetPx.floatValue - dy)
                                                .coerceIn(peekPx, fullPx)
                                    }
                                    if (event.changes.all { !it.pressed }) break
                                }
                            } finally {
                                // Sheet-height velocity: finger up
                                // (negative y velocity) expands.
                                settle(-tracker.calculateVelocity().y)
                            }
                        }
                    }
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Box(
                    Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier.width(40.dp).height(4.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                            )
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.semantics {
                        stateDescription =
                            "Queue, ${queue.size} songs. Swipe up or down to expand or collapse, or tap."
                    }
                ) {
                    Text(
                        "Up next",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
                    )
                    Spacer(Modifier.width(10.dp))
                    val next = queue.getOrNull(currentIndex + 1) ?: queue.firstOrNull()
                    Text(
                        when {
                            queue.isEmpty() -> "Queue is empty"
                            next != null -> next.title
                            else -> ""
                        },
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (queue.isNotEmpty()) {
                        Text(
                            "${queue.size}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        var headerMenu by remember { mutableStateOf(false) }
                        Box {
                            IconButton(onClick = { headerMenu = true }) {
                                Icon(Icons.Filled.MoreVert, "Queue options")
                            }
                            DropdownMenu(
                                expanded = headerMenu,
                                onDismissRequest = { headerMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = {
                                        Text(if (shuffle) "Shuffle: on" else "Shuffle: off")
                                    },
                                    onClick = {
                                        headerMenu = false
                                        PlayerManager.toggleShuffle()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Shuffle albums") },
                                    onClick = {
                                        headerMenu = false
                                        PlayerManager.shuffleUpcomingByAlbum()
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Save queue as playlist") },
                                    onClick = {
                                        headerMenu = false
                                        showSaveQueue = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("Clear upcoming") },
                                    onClick = {
                                        headerMenu = false
                                        // Remove everything except the
                                        // current song, back to front so
                                        // indices stay valid.
                                        for (i in queue.indices.reversed()) {
                                            if (i != currentIndex) {
                                                PlayerManager.removeAt(i)
                                            }
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }

            // ---- rows ----
            if (sheetPx.floatValue > peekPx + 2f && queue.isNotEmpty()) {
                var scrolledForExpand by remember { mutableStateOf(false) }
                LaunchedEffect(sheetPx.floatValue > halfPx - 1f) {
                    if (sheetPx.floatValue > halfPx - 1f && !scrolledForExpand) {
                        scrolledForExpand = true
                        try {
                            listState.scrollToItem(
                                (currentIndex - 2).coerceAtLeast(0)
                            )
                        } catch (_: Exception) { }
                    }
                    if (sheetPx.floatValue <= peekPx + 2f) {
                        scrolledForExpand = false
                    }
                }
                LazyColumn(
                    Modifier.fillMaxWidth().weight(1f)
                        .nestedScroll(sheetNestedScroll),
                    state = listState,
                    userScrollEnabled = dragFrom < 0
                ) {
                    itemsIndexed(
                        queue,
                        key = { i, e -> "$i-${e.id}" },
                        contentType = { _, _ -> "queue-row" }
                    ) { index, entry ->
                        val isCurrent = index == currentIndex
                        val isDragging = dragFrom == index
                        val dismissState = rememberSwipeToDismissBoxState(
                            confirmValueChange = { v ->
                                when (v) {
                                    SwipeToDismissBoxValue.EndToStart -> {
                                        val song = PlayerManager.queueSongs.value
                                            .firstOrNull { it.id == entry.id }
                                        PlayerManager.removeAt(index)
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        if (song != null) {
                                            UiEvents.show(
                                                "Removed ${entry.title}",
                                                actionLabel = "Undo",
                                                playerOnly = true
                                            ) {
                                                PlayerManager.insertAt(index, song, Graph.downloads)
                                            }
                                        }
                                        true
                                    }
                                    SwipeToDismissBoxValue.StartToEnd -> {
                                        val target = currentIndex + 1
                                        if (index > target) {
                                            PlayerManager.moveQueueItem(index, target)
                                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                            UiEvents.show(
                                                "Playing next: ${entry.title}",
                                                actionLabel = "Undo",
                                                playerOnly = true
                                            ) {
                                                PlayerManager.moveQueueItem(target, index)
                                            }
                                        }
                                        true
                                    }
                                    else -> false
                                }
                            }
                        )
                        SwipeToDismissBox(
                            state = dismissState,
                            modifier = Modifier.animateItem(),
                            backgroundContent = {
                                val dir = dismissState.dismissDirection
                                Box(
                                    Modifier.fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (dir == SwipeToDismissBoxValue.EndToStart)
                                                MaterialTheme.colorScheme.errorContainer
                                            else MaterialTheme.colorScheme.primaryContainer
                                        )
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = if (dir == SwipeToDismissBoxValue.EndToStart)
                                        Alignment.CenterEnd else Alignment.CenterStart
                                ) {
                                    Icon(
                                        if (dir == SwipeToDismissBoxValue.EndToStart)
                                            Icons.Filled.Delete else Icons.Filled.PlaylistPlay,
                                        if (dir == SwipeToDismissBoxValue.EndToStart) "Remove" else "Play next",
                                        tint = if (dir == SwipeToDismissBoxValue.EndToStart)
                                            MaterialTheme.colorScheme.onErrorContainer
                                        else MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        ) {
                            Column(Modifier.fillMaxWidth()) {
                                // Drag-reorder lift (1.4.8-test): dragged
                                // row scales to 105% with shadow; rows
                                // it passes slide one slot out of the
                                // way live, instead of an insertion line.
                                val slideTarget = when {
                                    dragFrom < 0 || isDragging -> 0f
                                    dragFrom < index && index <= dragTo -> -rowHpx
                                    dragFrom > index && index >= dragTo -> rowHpx
                                    else -> 0f
                                }
                                val slideY by androidx.compose.animation.core.animateFloatAsState(
                                    targetValue = slideTarget,
                                    animationSpec = androidx.compose.animation.core.tween(
                                        220, easing = MotionTokens.EaseOut
                                    ),
                                    label = "queueSlide"
                                )
                                val liftScale by androidx.compose.animation.core.animateFloatAsState(
                                    targetValue = if (isDragging) 1.05f else 1f,
                                    animationSpec = MotionTokens.press(),
                                    label = "queueLift"
                                )
                                Row(
                                    Modifier.fillMaxWidth()
                                        .height(64.dp)
                                        .offset {
                                            IntOffset(
                                                0,
                                                if (isDragging) dragOffsetY.toInt()
                                                else slideY.toInt()
                                            )
                                        }
                                        .zIndex(if (isDragging) 1f else 0f)
                                        .then(
                                            if (isDragging) Modifier.shadow(
                                                14.dp, RoundedCornerShape(12.dp), clip = false
                                            ) else Modifier
                                        )
                                        .graphicsLayer {
                                            scaleX = liftScale; scaleY = liftScale
                                        }
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isDragging || isCurrent)
                                                MaterialTheme.colorScheme.surfaceVariant
                                            else MaterialTheme.colorScheme.surface
                                        )
                                        .clickable { PlayerManager.skipTo(index) }
                                        .pointerInput(index) {
                                            detectDragGesturesAfterLongPress(
                                                onDragStart = {
                                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                    dragFrom = index
                                                    dragOffsetY = 0f
                                                },
                                                onDragEnd = {
                                                    val to = (index + (dragOffsetY / rowHpx).roundToInt())
                                                        .coerceIn(0, queueSize - 1)
                                                    dragFrom = -1
                                                    dragOffsetY = 0f
                                                    if (to != index && queueSize > 0) {
                                                        PlayerManager.moveQueueItem(index, to)
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                },
                                                onDragCancel = {
                                                    dragFrom = -1
                                                    dragOffsetY = 0f
                                                },
                                                onDrag = { change, dragAmount ->
                                                    change.consume()
                                                    dragOffsetY = (dragOffsetY + dragAmount.y).coerceIn(
                                                        -(index * rowHpx),
                                                        ((queueSize - 1 - index) * rowHpx)
                                                    )
                                                }
                                            )
                                        }
                                        .padding(horizontal = 12.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (entry.artwork != null) {
                                        val ctx = LocalContext.current
                                        val artReq = remember(entry.artwork) {
                                            coil.request.ImageRequest.Builder(ctx)
                                                .data(entry.artwork)
                                                .size(132, 132)
                                                .crossfade(false).build()
                                        }
                                        AsyncImage(
                                            artReq, null,
                                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                                            contentScale = ContentScale.Crop
                                        )
                                    } else {
                                        CoverArt(null, 44.dp, 8.dp)
                                    }
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(
                                            entry.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            color = if (isCurrent) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            entry.artist.orEmpty(), maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                    if (isCurrent) {
                                        val playingNow by PlayerManager.isPlaying
                                            .collectAsStateWithLifecycle()
                                        EqBars(isPlaying = playingNow)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    // Accessible alternative to the
                                    // swipe/drag gestures (F12): long-press
                                    // is taken by drag-reorder, so the menu
                                    // is a visible button.
                                    var rowMenu by remember { mutableStateOf(false) }
                                    Box {
                                        IconButton(onClick = { rowMenu = true }) {
                                            Icon(
                                                Icons.Filled.MoreVert,
                                                "More options for ${entry.title}"
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = rowMenu,
                                            onDismissRequest = { rowMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Play next") },
                                                enabled = index > currentIndex + 1,
                                                onClick = {
                                                    rowMenu = false
                                                    PlayerManager.moveQueueItem(
                                                        index, currentIndex + 1
                                                    )
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Move up") },
                                                enabled = index > 0,
                                                onClick = {
                                                    rowMenu = false
                                                    PlayerManager.moveQueueItem(
                                                        index, index - 1
                                                    )
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Move down") },
                                                enabled = index < queue.lastIndex,
                                                onClick = {
                                                    rowMenu = false
                                                    PlayerManager.moveQueueItem(
                                                        index, index + 1
                                                    )
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Add to playlist") },
                                                onClick = {
                                                    rowMenu = false
                                                    addToPlaylistSong =
                                                        PlayerManager.queueSongs.value
                                                            .firstOrNull { it.id == entry.id }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Start radio") },
                                                onClick = {
                                                    rowMenu = false
                                                    PlayerManager.queueSongs.value
                                                        .firstOrNull { it.id == entry.id }
                                                        ?.let { PlayerManager.startRadio(it) }
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Remove from queue") },
                                                onClick = {
                                                    rowMenu = false
                                                    PlayerManager.removeAt(index)
                                                }
                                            )
                                        }
                                    }
                                    Icon(
                                        Icons.Filled.DragHandle, "Reorder",
                                        modifier = Modifier.size(20.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                    )
                                }
                            }
                        }
                    }
                    item(key = "autoplay-card") {
                        AutoplayCard(currentIndex, queue.size)
                    }
                    item { Spacer(Modifier.height(16.dp)) }
                }
            }
            @Suppress("UNUSED_EXPRESSION") headerPx
        }
    }
}

/** True when [cur] is not resting on a detent (mid-drag/mid-snap). */
private fun detentsBetween(
    cur: Float, peek: Float, half: Float, full: Float
): Boolean =
    kotlin.math.abs(cur - peek) > 1f &&
        kotlin.math.abs(cur - half) > 1f &&
        kotlin.math.abs(cur - full) > 1f

/**
 * Autoplay card at the end of the queue (Plexamp pattern): choose what
 * happens when the queue runs out, before silence. Choice remembered.
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AutoplayCard(currentIndex: Int, queueSize: Int) {
    var mode by remember { mutableStateOf(Graph.settings.getAutoplayMode()) }
    val playNextEnd by PlayerManager.playNextEnd
        .collectAsStateWithLifecycle()
    Column(
        Modifier.fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(14.dp)
    ) {
        if (playNextEnd > currentIndex + 1) {
            Text(
                "Play-next songs are queued first, in the order you added them.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
        }
        Text(
            "When this queue ends",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold
        )
        Spacer(Modifier.height(8.dp))
        val modes = listOf("similar", "artist", "library", "silence")
        SlidingSegmented(
            options = listOf("Similar", "Artist", "Library", "Stop"),
            selected = modes.indexOf(mode).coerceAtLeast(0),
            onSelect = { i ->
                mode = modes[i]
                Graph.settings.setAutoplayMode(mode)
            }
        )
        Text(
            when (mode) {
                "artist" -> "More from the same artist keeps playing."
                "library" -> "Random songs from your library keep playing."
                "silence" -> "Playback stops at the end of the queue."
                else -> "Similar songs keep playing, like radio."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}
