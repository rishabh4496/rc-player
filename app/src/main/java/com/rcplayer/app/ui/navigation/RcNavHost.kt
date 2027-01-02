package com.rcplayer.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.rcplayer.app.data.update.UpdateController
import com.rcplayer.app.ui.update.UpdateAnnouncement
import com.rcplayer.app.ui.update.UpdateBanner
import com.rcplayer.app.ui.update.UpdateScreen
import com.rcplayer.app.ui.components.RcRevealScrim
import androidx.compose.runtime.remember
import androidx.compose.runtime.movableContentOf
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import kotlin.math.abs
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.contracts.RcNavStyle
import com.rcplayer.app.core.contracts.RcTransition
import com.rcplayer.app.ui.components.RcTopTabs
import com.rcplayer.app.ui.components.rcBackdrop
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBottomNavBar
import com.rcplayer.app.ui.components.RcDestination
import com.rcplayer.app.ui.components.RcNavRail
import com.rcplayer.app.ui.lab.PictureLabViewModel
import com.rcplayer.app.ui.lab.SettingsPictureLabScreen
import com.rcplayer.app.ui.library.HomeLibraryScreen
import com.rcplayer.app.ui.library.LibraryViewModel
import com.rcplayer.app.data.library.TmdbLibraryService
import com.rcplayer.app.ui.network.FavoritesScreen
import com.rcplayer.app.ui.network.NetworkHubScreen
import com.rcplayer.app.ui.network.NetworkHubViewModel
import com.rcplayer.app.ui.player.PlayerScreen
import com.rcplayer.app.ui.player.PlayerViewModel

enum class RcRoute(val key: String) {
    HOME("home"),
    FAVORITES("favorites"),
    LIBRARY_SMB("library_smb"),
    RECENT("recent"),
    SETTINGS("settings"),
    PLAYER("player"),
}

@Composable
fun RcNavHost(
    libraryViewModel: LibraryViewModel,
    networkHubViewModel: NetworkHubViewModel,
    playerViewModel: PlayerViewModel,
    pictureLabViewModel: PictureLabViewModel,
    tmdbLibraryService: TmdbLibraryService? = null,
    exoPlayer: ExoPlayer?,
    onPickLocalFiles: () -> Unit,
    onRequestMediaPermission: () -> Unit = {},
    onOpenAppSettings: () -> Unit = {},
    onOpenLink: (String) -> Unit = {},
    openPlayerRequest: Boolean = false,
    onPlayerRequestConsumed: () -> Unit = {},
    onStartPlayback: () -> Unit,
    onStopPlayback: () -> Unit = {},
    onRequestToggleOrientation: () -> Unit,
    onPlayerVisibilityChanged: (Boolean) -> Unit,
    initialShortcutTarget: String? = null,
    initialShortcutHostId: String? = null,
    onShortcutConsumed: () -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    onPickExternalSubtitle: (() -> Unit)? = null,
    onPickLocalSubtitleFolder: (() -> Unit)? = null,
    updateController: UpdateController? = null,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableStateOf(RcDestination.LIBRARY) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var returnToPlayerFromSettings by rememberSaveable { mutableStateOf(false) }
    // Settings opened from the player goes back to the video, and closing that returns to this tab.
    var tabBeforeSettings by rememberSaveable { mutableStateOf(RcDestination.LIBRARY) }
    var openDiscoverySheet by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    // Styles move the navigation around the screen; movable content keeps the open
    // tab's scroll position and section when that happens.
    val latestTabContent = remember { mutableStateOf<@Composable (Modifier) -> Unit>({}) }
    val movableTabContent = remember {
        movableContentOf<Modifier> { contentModifier -> latestTabContent.value(contentModifier) }
    }
    val networkState by networkHubViewModel.uiState.collectAsStateWithLifecycle()
    val updateState = updateController?.state?.collectAsStateWithLifecycle()?.value
    var showUpdates by rememberSaveable { mutableStateOf(false) }

    val closePlayer: () -> Unit = {
        // The container saves the resume position, so it must run before anything clears the item.
        onStopPlayback()
        playerViewModel.stopPlayback()
        showPlayer = false
        onPlayerVisibilityChanged(false)
    }

    // After the system has killed the app, the saved screen comes back but the queue does not, so
    // there is nothing to go back to: start on the tabs rather than an empty player.
    LaunchedEffect(Unit) {
        if (playerViewModel.uiState.value.queue.items.isEmpty()) {
            showPlayer = false
            returnToPlayerFromSettings = false
        }
    }

    LaunchedEffect(showPlayer) {
        onPlayerVisibilityChanged(showPlayer)
    }

    LaunchedEffect(initialShortcutTarget, initialShortcutHostId, networkState.profilesLoaded) {
        when (initialShortcutTarget) {
            RcShortcutsManager.TARGET_FAVORITES -> {
                if (initialShortcutHostId != null && !networkState.profilesLoaded) return@LaunchedEffect
                if (showPlayer) closePlayer()
                returnToPlayerFromSettings = false
                val targetHost = initialShortcutHostId?.let { id ->
                    networkState.savedProfiles.find { it.id == id }
                }
                if (targetHost != null) {
                    networkHubViewModel.selectProfile(targetHost)
                    selectedTab = RcDestination.NETWORK
                } else {
                    selectedTab = RcDestination.FAVORITES
                }
                onShortcutConsumed()
            }

            RcShortcutsManager.TARGET_NETWORK_SCAN -> {
                if (showPlayer) closePlayer()
                returnToPlayerFromSettings = false
                openDiscoverySheet = true
                selectedTab = RcDestination.NETWORK
                onShortcutConsumed()
            }

            RcShortcutsManager.TARGET_RECENT -> {
                if (showPlayer) closePlayer()
                returnToPlayerFromSettings = false
                selectedTab = RcDestination.LIBRARY
                libraryViewModel.refresh()
                onShortcutConsumed()
            }
        }
    }

    val openPlayer: () -> Unit = {
        onStartPlayback()
        showPlayer = true
        onPlayerVisibilityChanged(true)
    }
    LaunchedEffect(openPlayerRequest) {
        if (openPlayerRequest) {
            openPlayer()
            onPlayerRequestConsumed()
        }
    }
    // Back on another tab returns to the library before it leaves the app. Screens inside a tab that
    // handle Back themselves are composed later, so they still take it first.
    BackHandler(enabled = !showPlayer && selectedTab != RcDestination.LIBRARY) { selectedTab = RcDestination.LIBRARY }
    if (showPlayer) {
        BackHandler { closePlayer() }
        Box(modifier.fillMaxSize()) {
            PlayerScreen(
                viewModel = playerViewModel,
                exoPlayer = exoPlayer,
                onBack = closePlayer,
                onOpenSettingsLab = {
                    playerViewModel.pausePlayback()
                    returnToPlayerFromSettings = true
                    showPlayer = false
                    onPlayerVisibilityChanged(false)
                    tabBeforeSettings = selectedTab
                    selectedTab = RcDestination.LAB
                },
                onRequestToggleOrientation = onRequestToggleOrientation,
                onEnterPip = onEnterPip,
                onPickExternalSubtitle = onPickExternalSubtitle,
                onPickLocalSubtitleFolder = onPickLocalSubtitleFolder,
                modifier = Modifier.fillMaxSize(),
            )
            RcRevealScrim()
        }
        return
    }

    val layout = rememberDeviceLayoutProfile()

    if (showUpdates && updateController != null && updateState != null) {
        UpdateScreen(
            state = updateState,
            onBack = { showUpdates = false },
            onCheck = updateController::check,
            onDownload = updateController::downloadAndInstall,
            onCancelDownload = updateController::cancelDownload,
            onInstall = updateController::install,
            onAutoCheckChange = updateController::setAutoCheck,
            modifier = modifier.fillMaxSize().rcBackdrop().windowInsetsPadding(WindowInsets.safeDrawing),
        )
        return
    }

    // Announced on the tabs only: a pop-up must not cover a playing video.
    if (updateController != null && updateState != null && updateState.shouldAnnounce) {
        UpdateAnnouncement(
            state = updateState,
            onUpdate = {
                updateController.dismiss()
                showUpdates = true
                updateController.downloadAndInstall()
            },
            onLater = updateController::dismiss,
        )
    }

    val tabContent: @Composable (RcDestination, Modifier) -> Unit = { destination, contentModifier ->
        saveableStateHolder.SaveableStateProvider(key = destination.name) {
            when (destination) {
                RcDestination.LIBRARY -> Column(contentModifier) {
                  updateState?.release?.let { release ->
                      UpdateBanner(
                          version = release.version,
                          onClick = { showUpdates = true },
                          modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                      )
                  }
                  HomeLibraryScreen(
                    viewModel = libraryViewModel,
                    tmdbLibraryService = tmdbLibraryService,
                    onPickLocalFiles = onPickLocalFiles,
                    onRequestMediaPermission = onRequestMediaPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onOpenLink = onOpenLink,
                    onOpenNetwork = { host ->
                        if (host == null) {
                            openDiscoverySheet = true
                        } else if (networkHubViewModel.uiState.value.activeProfile == null) {
                            // A host already open in Network stays open; the shortcut only picks one when none is.
                            networkHubViewModel.selectProfile(host)
                        }
                        selectedTab = RcDestination.NETWORK
                    },
                    onOpenPlayer = openPlayer,
                    modifier = Modifier.weight(1f),
                  )
                }

                RcDestination.NETWORK -> NetworkHubScreen(
                    viewModel = networkHubViewModel,
                    onOpenPlayer = openPlayer,
                    onBack = null,
                    onOpenFavorites = { selectedTab = RcDestination.FAVORITES },
                    onToggleFavoriteHost = networkHubViewModel::toggleFavoriteHost,
                    onTogglePinFolder = networkHubViewModel::pinCurrentFolderAsFavorite,
                    isCurrentFolderPinned = networkState.isActiveFolderFavorited,
                    openDiscoverySheetInitially = openDiscoverySheet,
                    onDiscoverySheetConsumed = { openDiscoverySheet = false },
                    modifier = contentModifier,
                )

                RcDestination.FAVORITES -> FavoritesScreen(
                    viewModel = networkHubViewModel,
                    onOpenHostInNetwork = {
                        selectedTab = RcDestination.NETWORK
                    },
                    onOpenScanNetwork = {
                        openDiscoverySheet = true
                        selectedTab = RcDestination.NETWORK
                    },
                    modifier = contentModifier,
                )

                RcDestination.LAB -> SettingsPictureLabScreen(
                    viewModel = pictureLabViewModel,
                    onOpenUpdates = { showUpdates = true },
                    updateAvailable = updateState?.release != null,
                    onManageSmbShares = {
                        returnToPlayerFromSettings = false
                        selectedTab = RcDestination.FAVORITES
                    },
                    onBack = if (returnToPlayerFromSettings) {
                        {
                            returnToPlayerFromSettings = false
                            selectedTab = tabBeforeSettings
                            showPlayer = true
                            onPlayerVisibilityChanged(true)
                        }
                    } else {
                        null
                    },
                    modifier = contentModifier,
                )
            }
        }
    }
    val style = RcTheme.style
    val selectTab: (RcDestination) -> Unit = {
        returnToPlayerFromSettings = false
        selectedTab = it
    }
    val layoutDirection = LocalLayoutDirection.current
    val rtlSign = if (layoutDirection == LayoutDirection.Rtl) -1 else 1
    val animatedTabContent: @Composable (Modifier) -> Unit = { contentModifier ->
        AnimatedContent(
            targetState = selectedTab,
            modifier = contentModifier.swipeBetweenCategories(
                selected = selectedTab,
                enabled = !showPlayer,
                isRtl = layoutDirection == LayoutDirection.Rtl,
                onSelect = selectTab,
            ),
            transitionSpec = {
                tabTransition(
                    style.transition,
                    style.transitionDurationMillis,
                    (if (targetState.ordinal >= initialState.ordinal) 1 else -1) * rtlSign,
                )
            },
            label = "RC tab transition",
        ) { destination ->
            tabContent(destination, Modifier.fillMaxSize())
        }
    }

    latestTabContent.value = animatedTabContent

    val canvasModifier = modifier
        .fillMaxSize()
        .rcBackdrop()

    if (style.nav == RcNavStyle.TOP_TABS) {
        Column(canvasModifier.windowInsetsPadding(WindowInsets.safeDrawing)) {
            RcTopTabs(selected = selectedTab, onSelect = selectTab)
            movableTabContent(Modifier.weight(1f).fillMaxWidth())
        }
        return
    }

    if (layout.useNavigationRail) {
        Row(canvasModifier) {
            RcNavRail(selected = selectedTab, onSelect = selectTab)
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.End + WindowInsetsSides.Bottom,
                        ),
                    ),
            ) {
                movableTabContent(Modifier.fillMaxSize())
            }
        }
    } else {
        // The other layouts inset for the keyboard through safeDrawing; this one has to ask for it.
        Column(canvasModifier.imePadding()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal,
                        ),
                    ),
            ) {
                movableTabContent(Modifier.fillMaxSize())
            }
            RcBottomNavBar(selected = selectedTab, onSelect = selectTab)
        }
    }
}

private fun Modifier.swipeBetweenCategories(
    selected: RcDestination,
    enabled: Boolean,
    isRtl: Boolean,
    onSelect: (RcDestination) -> Unit,
) = pointerInput(selected, enabled, isRtl) {
    if (!enabled) return@pointerInput
    val destinations = RcDestination.entries
    var dragDistance = 0f
    var selectedBySwipe = false
    detectHorizontalDragGestures(
        onDragStart = {
            dragDistance = 0f
            selectedBySwipe = false
        },
        onDragEnd = {
            dragDistance = 0f
            selectedBySwipe = false
        },
        onDragCancel = {
            dragDistance = 0f
            selectedBySwipe = false
        },
    ) { _, delta ->
        if (!selectedBySwipe) {
            dragDistance += delta
            if (abs(dragDistance) >= size.width * 0.18f) {
                val currentIndex = destinations.indexOf(selected)
                val step = (if (dragDistance < 0f) 1 else -1) * if (isRtl) -1 else 1
                val nextIndex = (currentIndex + step).coerceIn(0, destinations.lastIndex)
                if (nextIndex != currentIndex) onSelect(destinations[nextIndex])
                selectedBySwipe = true
            }
        }
    }
}

/** Motion between tabs, so switching style also changes how the app moves. */
private fun tabTransition(kind: RcTransition, duration: Int, direction: Int): ContentTransform {
    val time = tween<Float>(duration)
    val slide = tween<IntOffset>(duration)
    return when (kind) {
        RcTransition.DEPTH -> (fadeIn(time) + scaleIn(time, initialScale = 0.94f)) togetherWith
            (fadeOut(time) + scaleOut(time, targetScale = 1.04f))
        RcTransition.SPRING -> {
            val bounce = spring<Float>(dampingRatio = 0.72f, stiffness = Spring.StiffnessMediumLow)
            (fadeIn(time) + scaleIn(bounce, initialScale = 0.9f)) togetherWith fadeOut(tween(duration / 2))
        }
        RcTransition.SHARED_AXIS -> (slideInHorizontally(slide) { direction * it / 5 } + fadeIn(time)) togetherWith
            (slideOutHorizontally(slide) { -direction * it / 5 } + fadeOut(tween(duration / 2)))
        RcTransition.RISE -> (slideInVertically(slide) { it / 9 } + fadeIn(time)) togetherWith fadeOut(tween(duration / 2))
        RcTransition.PUSH_SOFT -> (slideInHorizontally(slide) { direction * it / 3 } + fadeIn(time)) togetherWith
            (slideOutHorizontally(slide) { -direction * it / 8 } + fadeOut(time))
        RcTransition.PUSH -> slideInHorizontally(slide) { direction * it } togetherWith
            (slideOutHorizontally(slide) { -direction * it / 3 } + fadeOut(time))
        RcTransition.FADE_FAST -> fadeIn(time) togetherWith fadeOut(time)
        RcTransition.WIPE -> (expandHorizontally(tween(duration)) { it / 2 } + fadeIn(time)) togetherWith fadeOut(tween(duration / 2))
        RcTransition.DISSOLVE -> fadeIn(tween(duration)) togetherWith fadeOut(tween(duration))
        RcTransition.FADE_SCALE -> (fadeIn(time) + scaleIn(time, initialScale = 0.97f)) togetherWith fadeOut(tween(duration / 2))
    }
}
