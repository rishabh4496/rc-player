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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import com.rcplayer.app.core.contracts.RcTheme
import com.rcplayer.app.core.model.NetworkHostProfile
import com.rcplayer.app.ui.adaptive.rememberDeviceLayoutProfile
import com.rcplayer.app.ui.components.RcBottomNavBar
import com.rcplayer.app.ui.components.RcDestination
import com.rcplayer.app.ui.components.RcNavRail
import com.rcplayer.app.ui.lab.PictureLabViewModel
import com.rcplayer.app.ui.lab.SettingsPictureLabScreen
import com.rcplayer.app.ui.library.HomeLibraryScreen
import com.rcplayer.app.ui.library.LibraryViewModel
import com.rcplayer.app.ui.library.RecentScreen
import com.rcplayer.app.ui.network.NetworkHubScreen
import com.rcplayer.app.ui.network.NetworkHubViewModel
import com.rcplayer.app.ui.player.PlayerScreen
import com.rcplayer.app.ui.player.PlayerViewModel

enum class RcRoute(val key: String) {
    HOME("home"),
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
    modifier: Modifier = Modifier,
) {
    var selectedTab by rememberSaveable { mutableStateOf(RcDestination.HOME) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var returnToPlayerFromSettings by rememberSaveable { mutableStateOf(false) }

    val openPlayer: () -> Unit = {
        onStartPlayback()
        showPlayer = true
        onPlayerVisibilityChanged(true)
    }
    val closePlayer: () -> Unit = {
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
                    if (share != null && networkHubViewModel.uiState.value.activeProfile?.id != share.id) {
                        networkHubViewModel.selectProfile(NetworkHostProfile.fromSmbShareConfig(share))
                    }
                    selectedTab = RcDestination.LIBRARY
                },
                onOpenPlayer = openPlayer,
                modifier = contentModifier,
            )

            RcDestination.FAVORITES,
            RcDestination.LIBRARY -> NetworkHubScreen(
                viewModel = networkHubViewModel,
                onOpenPlayer = openPlayer,
                onBack = null,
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
                    selectedTab = RcDestination.LIBRARY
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
