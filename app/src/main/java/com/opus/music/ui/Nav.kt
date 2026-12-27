package com.opus.music.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.toSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.opus.music.Graph
import com.opus.music.Session
import com.opus.music.data.OfflineMix
import com.opus.music.ui.screens.AlbumScreen
import com.opus.music.ui.screens.ArtistScreen
import com.opus.music.ui.screens.DownloadsScreen
import com.opus.music.ui.screens.GenresScreen
import com.opus.music.ui.screens.HomeScreen
import com.opus.music.ui.screens.LibraryScreen
import com.opus.music.ui.screens.MixesScreen
import com.opus.music.ui.screens.NowPlayingScreen
import com.opus.music.ui.screens.PartyScreen
import com.opus.music.ui.screens.PlaylistScreen
import com.opus.music.ui.screens.RadioScreen
import com.opus.music.ui.screens.SearchScreen
import com.opus.music.ui.screens.SettingsScreen
import com.opus.music.ui.screens.SetupScreen
import com.opus.music.ui.screens.StatsScreen
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

object Routes {
    const val SETUP = "setup"
    const val MAIN = "main"
    const val HOME = "home"
    const val LIBRARY = "library"
    const val SEARCH = "search"
    const val DOWNLOADS = "downloads"
    const val NOW_PLAYING = "nowplaying"
    const val SETTINGS = "settings"
    const val PARTY = "party"
    const val MIXES = "mixes"
    const val RADIO = "radio"
    const val GENRES = "genres"
    const val STATS = "stats"

    fun artist(id: String) = "artist/" + android.net.Uri.encode(id)
    fun album(id: String) = "album/" + android.net.Uri.encode(id)
    fun playlist(id: String) = "playlist/" + android.net.Uri.encode(id)
}

@Composable
fun Nav() {
    val nav = rememberNavController()
    var ready by remember { mutableStateOf(false) }
    // Cold-start splash (plays once per process, tap skips) and the
    // first-run welcome gate. Both sit ABOVE the normal content; the
    // session restore below proceeds underneath the splash.
    var splashDone by remember { mutableStateOf(false) }
    var welcomeDone by remember { mutableStateOf(false) }
    val config by Graph.settings.configFlow.collectAsStateWithLifecycle(initialValue = null)
    val appCtx = LocalContext.current.applicationContext
    // Guards the one-per-process automatic mix sync (the effect below can
    // re-run when `config` resolves from its initial null).
    var mixKicked by remember { mutableStateOf(false) }

    LaunchedEffect(config) {
        Graph.settings.ensureInit()
        val restored = Graph.settings.configFlow.first()
        // Restore the network session from saved credentials; otherwise the
        // main screen would load with Session.music == null.
        if (restored != null && Session.music == null) {
            try { Session.open(restored) } catch (_: Exception) {
                // Corrupt saved URL must not crash-loop (S8): drop to Setup.
                try { Graph.settings.clear() } catch (_: Exception) {}
            }
        }
        // Opt-in update auto-check (default off, max 1/day, no nag).
        if (restored != null && Graph.settings.isUpdateAutoCheck() &&
            System.currentTimeMillis() - Graph.settings.getLastUpdateCheckMs() > 86_400_000L) {
            Graph.settings.setLastUpdateCheckMs(System.currentTimeMillis())
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val ver = appCtx.packageManager.getPackageInfo(appCtx.packageName, 0).versionName ?: "0"
                    val r = com.opus.music.data.UpdateChecker.check(ver)
                    if (r is com.opus.music.data.UpdateChecker.Result.UpdateAvailable) {
                        UiEvents.show("Outro ${r.release.version} is available — see Settings, About & help")
                    }
                } catch (_: Exception) {}
            }
        }
        ready = true
        // Smart Offline Mix: refresh the offline mix in the background once
        // the session exists (covers both app start with saved login and a
        // fresh login, which re-triggers this effect via `config`).
        // Runs at most once every 20h, Wi-Fi/unmetered only.
        if (restored != null && Session.music != null && !mixKicked) {
            mixKicked = true
            // Queue continuity: restore paused if nothing is queued.
            try { com.opus.music.player.PlayerManager.restoreQueueIfEmpty() } catch (_: Exception) { }
            CoroutineScope(Dispatchers.IO).launch {
                try { OfflineMix.syncIfNeeded(appCtx) } catch (_: Exception) { }
                try { com.opus.music.data.PinSync.sync(appCtx) } catch (_: Exception) { }
            }
        }
    }

    if (!ready) {
        // Session restore is quick; the window's brand background covers
        // this beat (returning users then get the splash overlay on the
        // main content below, first-run users get the welcome, which
        // carries the same animation — never both).
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        return
    }

    // First run (no saved server): the animated welcome heads the flow;
    // its "Get started" reveals the setup form underneath.
    if (config == null && !welcomeDone) {
        Box(Modifier.fillMaxSize()) {
            com.opus.music.ui.screens.WelcomeScreen(onGetStarted = {
                welcomeDone = true
                // The welcome carried the animation; don't replay the
                // standalone splash after setup completes.
                splashDone = true
            })
        }
        return
    }

    // Mini player lives at root level so it shows above every screen
    // (home, library, artist/album details, settings).
    // Hidden on the setup screen where there is no session yet, and hidden
    // on the Now Playing screen itself (tapping the mini player expands to
    // full player, so showing both is redundant).
    val backStackEntry by nav.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route

    // App-level snackbar host (F5): download/star/shuffle failures and
    // playback errors land here instead of being swallowed. Player-only
    // messages are rendered by Now Playing's own host (this one sits
    // behind the player dialog).
    // Toast stack (1.4.8-test): newest bottom, older shrink to 92%
    // behind it, max 3, auto-dismiss 4s, action + dismiss preserved.
    val rootToasts = remember {
        androidx.compose.runtime.mutableStateListOf<StackedToast>()
    }
    var toastSeq by remember { mutableStateOf(0L) }
    val toastScope = rememberCoroutineScope()
    fun pushToast(text: String, actionLabel: String?, onAction: (() -> Unit)?) {
        toastSeq += 1
        val toast = StackedToast(toastSeq, text, actionLabel, onAction)
        rootToasts.add(toast)
        while (rootToasts.size > 3) rootToasts.removeAt(0)
        toastScope.launch {
            kotlinx.coroutines.delay(4000)
            rootToasts.remove(toast)
        }
    }
    LaunchedEffect(Unit) {
        UiEvents.messages.collect { msg ->
            if (msg.playerOnly) return@collect
            pushToast(msg.text, msg.actionLabel, msg.onAction)
        }
    }
    LaunchedEffect(Unit) {
        com.opus.music.player.PlayerManager.playerErrors.collect { message ->
            pushToast(message, null, null)
        }
    }

    // Shared-element player overlay (1.4.7): player lives in THIS window
    // above the content; one progress value drives background dim/scale,
    // mini/nav exit, player rise, stagger and the flying artwork.
    val playerProgress = remember {
        androidx.compose.animation.core.Animatable(0f).apply { updateBounds(0f, 1f) }
    }
    var playerMounted by remember { mutableStateOf(false) }
    var playerExpanded by remember { mutableStateOf(false) }
    var miniArtRect by remember { mutableStateOf(Rect.Zero) }
    var fullArtRect by remember { mutableStateOf<Rect?>(null) }
    var miniTopPx by remember { mutableFloatStateOf(0f) }
    var playerCoords by remember { mutableStateOf<LayoutCoordinates?>(null) }
    val navScope = rememberCoroutineScope()
    fun expandPlayer() {
        playerMounted = true
        playerExpanded = true
        navScope.launch {
            if (Motion.reduceMotion()) { playerProgress.snapTo(1f); return@launch }
            // Let the player compose/measure its art slot first.
            if (playerProgress.value == 0f) repeat(2) { androidx.compose.runtime.withFrameNanos { } }
            playerProgress.animateTo(
                1f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 380f,
                    visibilityThreshold = 0.001f
                )
            )
        }
    }
    fun closePlayer() {
        playerExpanded = false
        navScope.launch {
            if (Motion.reduceMotion()) playerProgress.snapTo(0f)
            else playerProgress.animateTo(
                0f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = 500f,
                    visibilityThreshold = 0.001f
                )
            )
            if (!playerExpanded) { playerMounted = false; fullArtRect = null }
        }
    }

    val pendingRoute by AppRouter.pendingRoute.collectAsStateWithLifecycle()
    LaunchedEffect(pendingRoute, config) {
        if (pendingRoute != null && config != null) {
            val route = AppRouter.consumeRoute()
            if (route != null && currentRoute != route) {
                try { nav.navigate(route) } catch (_: Exception) { }
            }
        }
    }

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
    Column(
        Modifier.fillMaxSize().graphicsLayer {
            val p = playerProgress.value
            val sc = 1f - 0.06f * p
            scaleX = sc; scaleY = sc
        }
    ) {
        Box(Modifier.weight(1f)) {
            NavHost(nav, startDestination = if (config == null) Routes.SETUP else Routes.MAIN,
                enterTransition = { slideInHorizontally(tween(220)) { it / 4 } + fadeIn(tween(220)) },
                exitTransition = { fadeOut(tween(150)) },
                popEnterTransition = { fadeIn(tween(220)) },
                popExitTransition = { slideOutHorizontally(tween(220)) { it / 4 } + fadeOut(tween(150)) }) {
                composable(Routes.SETUP) {
                    SetupScreen(onDone = {
                        nav.navigate(Routes.MAIN) { popUpTo(Routes.SETUP) { inclusive = true } }
                    })
                }
                composable(Routes.MAIN) {
                    MainScreen(nav, { playerProgress.value }) {
                        MiniPlayerBar(
                            visible = config != null,
                            playerProgress = { playerProgress.value },
                            onTap = { expandPlayer() },
                            hideArt = playerMounted,
                            onMiniTop = { miniTopPx = it },
                            onArtRect = { miniArtRect = it }
                        )
                    }
                }
                composable(
                    "artist/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { ArtistScreen(id = it.arguments?.getString("id").orEmpty(), nav = nav) }
                composable(
                    "album/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { AlbumScreen(id = it.arguments?.getString("id").orEmpty(), nav = nav) }
                composable(
                    "playlist/{id}",
                    arguments = listOf(navArgument("id") { type = NavType.StringType })
                ) { PlaylistScreen(id = it.arguments?.getString("id").orEmpty(), nav = nav) }
                composable(Routes.SETTINGS) { SettingsScreen(nav) }
                // Deep link into a specific settings section, e.g. the Now
                // Playing speaker button jumps to "settings/speakers".
                composable(
                    "settings/{section}",
                    arguments = listOf(navArgument("section") { type = NavType.StringType })
                ) { backStackEntry ->
                    SettingsScreen(nav, initialSection = backStackEntry.arguments?.getString("section"))
                }
                composable(Routes.PARTY) { PartyScreen(nav) }
                composable(Routes.MIXES) { MixesScreen(nav) }
                composable(Routes.RADIO) { RadioScreen(nav) }
                composable(Routes.GENRES) { GenresScreen(nav) }
                composable(Routes.STATS) { StatsScreen(nav) }
            }
        }
        // On the main tabs the mini player lives INSIDE MainScreen's
        // bottom bar, ABOVE the nav pill (1.4.7-test3 fix: it used to
        // render below the nav). Everywhere else (detail/settings/…)
        // it sits at the root bottom as before. Only one instance is
        // composed at a time, so the morph rects stay unambiguous.
        if (currentRoute != Routes.MAIN) {
            MiniPlayerBar(
                visible = config != null,
                playerProgress = { playerProgress.value },
                onTap = { expandPlayer() },
                hideArt = playerMounted,
                onMiniTop = { miniTopPx = it },
                onArtRect = { miniArtRect = it }
            )
        }
    }
    // Background dim under the rising player.
    if (playerMounted) {
        Box(
            Modifier.fillMaxSize()
                .graphicsLayer { alpha = 0.4f * playerProgress.value }
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) { }
        )
        Box(
            Modifier.fillMaxSize()
                .onPlaced { playerCoords = it }
                .graphicsLayer {
                    val p = playerProgress.value
                    translationY = (1f - p) * miniTopPx.coerceAtLeast(1f)
                    alpha = (p / 0.15f).coerceIn(0f, 1f)
                }
        ) {
            NowPlayingScreen(
                nav = nav,
                overlayProgress = playerProgress,
                onClose = { closePlayer() },
                artSlotModifier = Modifier.onGloballyPositioned { c ->
                    // Player-local rect (layout space, untranslated);
                    // flying artwork adds (1-p)*miniTop itself.
                    playerCoords?.let { parent ->
                        fullArtRect = Rect(parent.localPositionOf(c, Offset.Zero), c.size.toSize())
                    }
                },
                stagger = { index ->
                    Modifier.graphicsLayer {
                        val start = when (index) { 0 -> 0.80f; 1 -> 0.86f; else -> 0.90f }
                        val end = when (index) { 0 -> 0.95f; 1 -> 0.98f; else -> 0.995f }
                        val f = ((playerProgress.value - start) / (end - start)).coerceIn(0f, 1f)
                        alpha = f
                        translationY = (1f - f) * 16.dp.toPx()
                    }
                }
            )
        }
        FlyingArtwork(
            progress = { playerProgress.value },
            miniRect = { miniArtRect },
            fullRect = { fullArtRect },
            miniTopPx = { miniTopPx },
            mounted = playerMounted
        )
    }
    StackedToastHost(
        toasts = rootToasts,
        onDismiss = { rootToasts.remove(it) },
        modifier = Modifier.align(Alignment.BottomCenter)
            .padding(bottom = if (currentRoute == Routes.MAIN) 184.dp else 92.dp)
    )
    }
    // Cold-start splash overlay (returning users only — first-run users
    // already saw the animation inside the welcome): the content above
    // is live underneath; the splash plays once and lifts.
    if (!splashDone && config != null) {
        SplashScreen(onFinished = { splashDone = true })
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

/**
 * Mini player + morph bookkeeping, shared by the two hosts: above the
 * nav pill inside MainScreen's bottom bar, and at the root bottom on
 * non-tab screens. Fades out by p=0.6 of the expand morph; reports its
 * top edge and artwork rect in root coordinates for the flying art.
 */
@Composable
private fun MiniPlayerBar(
    visible: Boolean,
    playerProgress: () -> Float,
    onTap: () -> Unit,
    hideArt: Boolean,
    onMiniTop: (Float) -> Unit,
    onArtRect: (Rect) -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(200)),
        exit = fadeOut(animationSpec = tween(200))
    ) {
        Box(
            Modifier
                .onGloballyPositioned { onMiniTop(it.positionInRoot().y) }
                .graphicsLayer {
                    // Gone by p=0.6 (about 100 ms into the morph).
                    alpha = 1f - (playerProgress() / 0.6f).coerceIn(0f, 1f)
                }
        ) {
            MiniPlayer(
                onTap = onTap,
                hideArt = hideArt,
                artSlotModifier = Modifier.onGloballyPositioned {
                    onArtRect(Rect(it.positionInRoot(), it.size.toSize()))
                }
            )
        }
    }
}

@Composable
fun MainScreen(
    rootNav: NavController,
    playerProgress: () -> Float = { 0f },
    miniPlayer: @Composable () -> Unit = {}
) {
    val tabs = listOf(
        Tab(Routes.HOME, "Home", Icons.Filled.Home),
        Tab(Routes.LIBRARY, "Library", Icons.Filled.LibraryMusic),
        Tab(Routes.SEARCH, "Search", Icons.Filled.Search),
        Tab(Routes.DOWNLOADS, "Offline", Icons.Filled.Download),
    )
    val nav = rememberNavController()
    val pendingTab by AppRouter.pendingTab.collectAsStateWithLifecycle()
    LaunchedEffect(pendingTab) {
        if (pendingTab != null) {
            val tab = AppRouter.consumeTab()
            if (tab != null) {
                try {
                    nav.navigate(tab) {
                        popUpTo(nav.graph.startDestinationId) { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                } catch (_: Exception) { }
            }
        }
    }

    val haptics = LocalHapticFeedback.current
    Scaffold(
        bottomBar = {
          Column {
            // Mini player ABOVE the nav pill (standard floating stack);
            // Scaffold padding then reserves room for both.
            miniPlayer()
            // Floating pill nav (Apple pattern, Outro identity).
            Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.96f),
                // Alpha-copied colour defeats contentColorFor() matching,
                // which left icons black-on-dark; set it explicitly.
                contentColor = MaterialTheme.colorScheme.onSurface,
                shadowElevation = 14.dp,
                tonalElevation = 6.dp,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    .graphicsLayer {
                        val f = (playerProgress() / 0.6f).coerceIn(0f, 1f)
                        alpha = 1f - f
                        translationY = f * size.height
                    }
                    .clip(RoundedCornerShape(28.dp))
            ) {
            NavigationBar(containerColor = Color.Transparent, tonalElevation = 0.dp) {
                val dest = nav.currentBackStackEntryAsState().value?.destination
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = dest?.route == tab.route,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            nav.navigate(tab.route) {
                                popUpTo(nav.graph.startDestinationId) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = { Icon(tab.icon, contentDescription = null) },
                        label = { Text(tab.label) },
                        colors = NavigationBarItemDefaults.colors(
                            indicatorColor = Color.Transparent,
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }
            }
            }
          }
        }
    ) { padding ->
        NavHost(
            nav,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(padding),
            enterTransition = { fadeIn(tween(200)) + slideInHorizontally(tween(200)) { it / 12 } },
            exitTransition = { fadeOut(tween(150)) }
        ) {
            composable(Routes.HOME) { HomeScreen(rootNav) }
            composable(Routes.LIBRARY) { LibraryScreen(rootNav) }
            composable(Routes.SEARCH) { SearchScreen(rootNav) }
            composable(Routes.DOWNLOADS) { DownloadsScreen(rootNav) }
        }
    }
}

/**
 * The ONE artwork during the expand/collapse morph: laid out at full
 * player size once, then only transformed (lerp mini rect -> full
 * rect) in the draw phase. Same CoverArt cache key as both slots, so
 * no reload/flicker. Hidden at rest (p>=0.999, player's own art shows)
 * and when closed.
 */
@Composable
private fun FlyingArtwork(
    progress: () -> Float,
    miniRect: () -> Rect,
    fullRect: () -> Rect?,
    miniTopPx: () -> Float,
    mounted: Boolean
) {
    if (!mounted) return
    val vm: com.opus.music.ui.vm.PlayerViewModel =
        androidx.lifecycle.viewmodel.compose.viewModel()
    val ui by vm.uiState.collectAsStateWithLifecycle()
    val full = fullRect() ?: return
    val mini = miniRect()
    if (mini == Rect.Zero || full.width <= 0f) return
    val density = LocalDensity.current
    val fullDp = with(density) { full.width.toDp() }
    Box(
        Modifier
            .graphicsLayer {
                val p = progress()
                alpha = if (p <= 0f || p >= 0.999f) 0f else 1f
                val targetTop = full.top + (1f - p) * miniTopPx()
                val left = mini.left + (full.left - mini.left) * p
                val top = mini.top + (targetTop - mini.top) * p
                val w = mini.width + (full.width - mini.width) * p
                transformOrigin = androidx.compose.ui.graphics.TransformOrigin(0f, 0f)
                translationX = left
                translationY = top
                scaleX = w / size.width.coerceAtLeast(1f)
                scaleY = scaleX
                val cornerPx = (10f + 10f * p) * density.density
                shape = RoundedCornerShape((cornerPx / scaleX.coerceAtLeast(0.01f)).let {
                    androidx.compose.ui.unit.Dp(it / density.density)
                })
                clip = true
            }
    ) {
        CoverArt(ui.artworkUrl, fullDp, 20.dp, coverId = ui.currentSong?.coverArt)
    }
}
