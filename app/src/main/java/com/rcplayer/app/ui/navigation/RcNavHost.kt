package com.rcplayer.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.contracts.styleSurfaceBrush
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.platform.RcShortcutsManager
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBottomNavBar
import com.rcplayer.app.ui.components.RcDestination
import com.rcplayer.app.ui.components.RcNavRail
import com.rcplayer.app.ui.lab.PictureLabViewModel
import com.rcplayer.app.ui.lab.SettingsPictureLabScreen
import com.rcplayer.app.ui.library.HomeLibraryScreen
import com.rcplayer.app.ui.library.LibraryViewModel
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
    exoPlayer: ExoPlayer?,
    onPickLocalFiles: () -> Unit,
    onStartPlayback: () -> Unit,
    onRequestToggleOrientation: () -> Unit,
    onPlayerVisibilityChanged: (Boolean) -> Unit,
    initialShortcutTarget: String? = null,
    initialShortcutHostId: String? = null,
    onShortcutConsumed: () -> Unit = {},
    onEnterPip: (() -> Unit)? = null,
    onPickExternalSubtitle: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableStateOf(RcDestination.LIBRARY) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var returnToPlayerFromSettings by rememberSaveable { mutableStateOf(false) }
    var openDiscoverySheet by rememberSaveable { mutableStateOf(false) }
    val saveableStateHolder = rememberSaveableStateHolder()
    val networkState by networkHubViewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(showPlayer) {
        onPlayerVisibilityChanged(showPlayer)
    }

    LaunchedEffect(initialShortcutTarget, initialShortcutHostId, networkState.profilesLoaded) {
        when (initialShortcutTarget) {
            RcShortcutsManager.TARGET_FAVORITES -> {
                if (initialShortcutHostId != null && !networkState.profilesLoaded) return@LaunchedEffect
                showPlayer = false
                onPlayerVisibilityChanged(false)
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
                showPlayer = false
                onPlayerVisibilityChanged(false)
                openDiscoverySheet = true
                selectedTab = RcDestination.NETWORK
                onShortcutConsumed()
            }

            RcShortcutsManager.TARGET_RECENT -> {
                showPlayer = false
                onPlayerVisibilityChanged(false)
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
    val closePlayer: () -> Unit = {
        playerViewModel.stopSpeedBoost()
        showPlayer = false
        onPlayerVisibilityChanged(false)
    }

    if (showPlayer) {
        BackHandler { closePlayer() }
        PlayerScreen(
            viewModel = playerViewModel,
            exoPlayer = exoPlayer,
            onBack = closePlayer,
            onOpenSettingsLab = {
                returnToPlayerFromSettings = true
                showPlayer = false
                onPlayerVisibilityChanged(false)
                selectedTab = RcDestination.LAB
            },
            onRequestToggleOrientation = onRequestToggleOrientation,
            onEnterPip = onEnterPip,
            onPickExternalSubtitle = onPickExternalSubtitle,
            modifier = modifier,
        )
        return
    }

    val p = RcTheme.palette
    val layout = rememberDeviceLayoutProfile()

    val tabContent: @Composable (RcDestination, Modifier) -> Unit = { destination, contentModifier ->
        saveableStateHolder.SaveableStateProvider(key = destination.name) {
            when (destination) {
                RcDestination.LIBRARY -> HomeLibraryScreen(
                    viewModel = libraryViewModel,
                    onPickLocalFiles = onPickLocalFiles,
                    onOpenSmbBrowser = { share ->
                        if (share != null) {
                            if (networkHubViewModel.uiState.value.activeProfile?.id != share.id) {
                                networkHubViewModel.selectProfile(NetworkHostProfile.fromSmbShareConfig(share))
                            }
                            selectedTab = RcDestination.NETWORK
                        } else {
                            openDiscoverySheet = true
                            selectedTab = RcDestination.NETWORK
                        }
                    },
                    onOpenPlayer = openPlayer,
                    modifier = contentModifier,
                )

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
                    onManageSmbShares = {
                        returnToPlayerFromSettings = false
                        selectedTab = RcDestination.FAVORITES
                    },
                    onBack = if (returnToPlayerFromSettings) {
                        {
                            returnToPlayerFromSettings = false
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
    val density = LocalDensity.current.density
    val animatedTabContent: @Composable (Modifier) -> Unit = { contentModifier ->
        AnimatedContent(
            targetState = selectedTab,
            transitionSpec = {
                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                val duration = style.transitionDurationMillis
                (
                    slideInHorizontally(tween(duration)) { width -> direction * width / 12 } +
                        fadeIn(tween(duration)) + scaleIn(tween(duration), initialScale = 0.975f)
                    ) togetherWith (
                    slideOutHorizontally(tween(duration)) { width -> -direction * width / 12 } +
                        fadeOut(tween(duration)) + scaleOut(tween(duration), targetScale = 0.985f)
                    )
            },
            label = "RC spatial tab transition",
        ) { destination ->
            val rotationY by animateFloatAsState(
                targetValue = if (destination == selectedTab) 0f else -2.25f,
                animationSpec = tween(style.transitionDurationMillis),
                label = "RC tab depth turn",
            )
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    this.rotationY = rotationY
                    cameraDistance = 28f * density
                },
            ) {
                tabContent(destination, Modifier.fillMaxSize())
            }
        }
    }

    val canvasModifier = modifier
        .fillMaxSize()
        .background(styleSurfaceBrush(style, p))

    if (layout.useNavigationRail) {
        Row(canvasModifier) {
            RcNavRail(
                selected = selectedTab,
                onSelect = {
                    returnToPlayerFromSettings = false
                    selectedTab = it
                },
            )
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
                animatedTabContent(Modifier.fillMaxSize())
            }
        }
    } else {
        Column(canvasModifier) {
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
                animatedTabContent(Modifier.fillMaxSize())
            }
            RcBottomNavBar(
                selected = selectedTab,
                onSelect = {
                    returnToPlayerFromSettings = false
                    selectedTab = it
                },
            )
        }
    }
}
