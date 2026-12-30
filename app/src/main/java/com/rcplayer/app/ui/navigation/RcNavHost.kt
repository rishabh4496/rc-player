package com.rcplayer.app.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.exoplayer.ExoPlayer
import com.rcplayer.app.core.contracts.RcTheme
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
import com.rcplayer.app.ui.library.RecentScreen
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
    var selectedTab by rememberSaveable { mutableStateOf(RcDestination.HOME) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var returnToPlayerFromSettings by rememberSaveable { mutableStateOf(false) }
    var openDiscoverySheet by rememberSaveable { mutableStateOf(false) }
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
                    selectedTab = RcDestination.LIBRARY
                } else {
                    selectedTab = RcDestination.FAVORITES
                }
                onShortcutConsumed()
            }

            RcShortcutsManager.TARGET_NETWORK_SCAN -> {
                showPlayer = false
                onPlayerVisibilityChanged(false)
                openDiscoverySheet = true
                selectedTab = RcDestination.LIBRARY
                onShortcutConsumed()
            }

            RcShortcutsManager.TARGET_RECENT -> {
                showPlayer = false
                onPlayerVisibilityChanged(false)
                selectedTab = RcDestination.RECENT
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
                selectedTab = RcDestination.SETTINGS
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

    val content: @Composable (Modifier) -> Unit = { contentModifier ->
        when (selectedTab) {
            RcDestination.HOME -> HomeLibraryScreen(
                viewModel = libraryViewModel,
                onPickLocalFiles = onPickLocalFiles,
                onOpenSmbBrowser = { share ->
                    if (share != null) {
                        if (networkHubViewModel.uiState.value.activeProfile?.id != share.id) {
                            networkHubViewModel.selectProfile(NetworkHostProfile.fromSmbShareConfig(share))
                        }
                        selectedTab = RcDestination.LIBRARY
                    } else {
                        openDiscoverySheet = true
                        selectedTab = RcDestination.LIBRARY
                    }
                },
                onOpenPlayer = openPlayer,
                modifier = contentModifier,
            )

            RcDestination.FAVORITES -> FavoritesScreen(
                viewModel = networkHubViewModel,
                onOpenHostInNetwork = {
                    selectedTab = RcDestination.LIBRARY
                },
                onOpenScanNetwork = {
                    openDiscoverySheet = true
                    selectedTab = RcDestination.LIBRARY
                },
                modifier = contentModifier,
            )

            RcDestination.LIBRARY -> NetworkHubScreen(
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

            RcDestination.RECENT -> RecentScreen(
                viewModel = libraryViewModel,
                onOpenPlayer = openPlayer,
                modifier = contentModifier,
            )

            RcDestination.SETTINGS -> SettingsPictureLabScreen(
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

    val rootModifier = modifier
        .fillMaxSize()
        .background(Brush.verticalGradient(listOf(p.canvasStart, p.canvasEnd)))
        .safeDrawingPadding()

    if (layout.useNavigationRail) {
        Row(rootModifier) {
            RcNavRail(
                selected = selectedTab,
                onSelect = {
                    returnToPlayerFromSettings = false
                    selectedTab = it
                },
                modifier = Modifier.padding(start = 10.dp, top = 10.dp, bottom = 10.dp),
            )
            Box(Modifier.weight(1f).fillMaxHeight()) {
                content(Modifier.fillMaxSize())
            }
        }
    } else {
        Column(rootModifier) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                content(Modifier.fillMaxSize())
            }
            RcBottomNavBar(
                selected = selectedTab,
                onSelect = {
                    returnToPlayerFromSettings = false
                    selectedTab = it
                },
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            )
        }
    }
}
