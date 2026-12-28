package app.personal.obsipipe.ui.navigation

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Subscriptions
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import app.personal.obsipipe.ui.components.MiniPlayerBar
import app.personal.obsipipe.ui.screens.HomeScreen
import app.personal.obsipipe.ui.screens.LibraryScreen
import app.personal.obsipipe.ui.screens.PlayerScreen
import app.personal.obsipipe.ui.screens.PlaylistDetailScreen
import app.personal.obsipipe.ui.screens.SearchScreen
import app.personal.obsipipe.ui.screens.SettingsScreen
import app.personal.obsipipe.ui.screens.SubscriptionsScreen
import app.personal.obsipipe.ui.state.MainViewModel

private enum class TopTab(
    val route: String,
    val label: String,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
) {
    HOME("home", "Beranda", Icons.Rounded.Home, Icons.Outlined.Home),
    SUBSCRIPTIONS("subscriptions", "Langganan", Icons.Rounded.Subscriptions, Icons.Outlined.Subscriptions),
    LIBRARY("library", "Koleksi", Icons.Rounded.VideoLibrary, Icons.Outlined.VideoLibrary),
}

@Composable
fun ObsiPipeRoot(
    viewModel: MainViewModel,
    isInPipMode: Boolean,
    isFullscreen: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onEnterPip: () -> Unit,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route
    val showBottomBar = !isInPipMode && !isFullscreen && currentRoute in TopTab.entries.map { it.route }

    val settings by viewModel.settings.collectAsState()
    val homeFeedState by viewModel.homeFeedState.collectAsState()
    val homeMode by viewModel.homeMode.collectAsState()
    val searchQuery by viewModel.searchQuery.collectAsState()
    val searchFilter by viewModel.searchFilter.collectAsState()
    val searchState by viewModel.searchState.collectAsState()
    val searchHistory by viewModel.searchHistory.collectAsState()
    val subscriptions by viewModel.subscriptions.collectAsState()
    val subFeedState by viewModel.subFeedState.collectAsState()
    val history by viewModel.history.collectAsState()
    val playlists by viewModel.playlists.collectAsState()
    val downloadItems by viewModel.downloadItems.collectAsState()
    val overlay by viewModel.playerOverlay.collectAsState()
    val playQueue by viewModel.playQueue.collectAsState()
    val playback by viewModel.playbackState.collectAsState()
    val cacheStats by viewModel.cacheStats.collectAsState()
    val toast by viewModel.toastMessage.collectAsState()

    val snackbarHostState = remember { SnackbarHostState() }
    LaunchedEffect(toast) {
        toast?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearToast()
        }
    }

    val subscribedIds = remember(subscriptions) { subscriptions.map { it.channelId }.toSet() }

    BackHandler(enabled = overlay.isExpanded && !isInPipMode) {
        if (isFullscreen) {
            onToggleFullscreen(false)
        } else {
            viewModel.collapsePlayer()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
                if (showBottomBar) {
                    Column {
                        overlay.activeVideo?.let { active ->
                            if (!overlay.isExpanded) {
                                MiniPlayerBar(
                                    video = active,
                                    playback = playback,
                                    showNext = playQueue.items.isNotEmpty() ||
                                        (overlay.detailsState as? app.personal.obsipipe.data.model.UiState.Success)
                                            ?.data?.relatedVideos?.isNotEmpty() == true,
                                    onExpand = viewModel::expandPlayer,
                                    onTogglePlay = viewModel.playerController::togglePlayPause,
                                    onNext = viewModel::playNextInQueueOrRelated,
                                    onDismiss = viewModel::dismissPlayer,
                                )
                            }
                        }

                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surface,
                        ) {
                            TopTab.entries.forEach { tab ->
                                val selected = currentRoute == tab.route
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = {
                                        navController.navigate(tab.route) {
                                            popUpTo(navController.graph.findStartDestination().id) {
                                                saveState = true
                                            }
                                            launchSingleTop = true
                                            restoreState = true
                                        }
                                    },
                                    icon = {
                                        Icon(
                                            imageVector = if (selected) tab.selectedIcon else tab.unselectedIcon,
                                            contentDescription = tab.label,
                                        )
                                    },
                                    label = { Text(tab.label) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    ),
                                )
                            }
                        }
                    }
                }
            },
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = TopTab.HOME.route,
                modifier = Modifier.padding(top = innerPadding.calculateTopPadding()),
            ) {
                composable(TopTab.HOME.route) {
                    LaunchedEffect(currentRoute) {
                        if (currentRoute == TopTab.HOME.route) {
                            viewModel.refreshHomeIfDirty()
                        }
                    }
                    HomeScreen(
                        feedState = homeFeedState,
                        mode = homeMode,
                        onSelectMode = { nextMode ->
                            viewModel.loadHomeFeed(mode = nextMode, topicOverride = null)
                        },
                        onRefresh = { viewModel.loadHomeFeed(forceRefresh = true) },
                        onOpenSearch = { navController.navigate("search") },
                        onOpenSettings = {
                            viewModel.refreshCacheStats()
                            navController.navigate("settings")
                        },
                        onVideoClick = { video -> viewModel.openVideo(video) },
                        bottomPadding = innerPadding,
                    )
                }

                composable(TopTab.SUBSCRIPTIONS.route) {
                    SubscriptionsScreen(
                        subscriptions = subscriptions,
                        feedState = subFeedState,
                        onLoadFeed = viewModel::loadSubscriptionFeed,
                        onOpenSearch = { navController.navigate("search") },
                        onVideoClick = { video -> viewModel.openVideo(video) },
                        bottomPadding = innerPadding,
                    )
                }

                composable(TopTab.LIBRARY.route) {
                    LibraryScreen(
                        history = history,
                        playlists = playlists,
                        downloads = downloadItems,
                        onVideoClick = { video -> viewModel.openVideo(video) },
                        onOpenPlaylist = { pl ->
                            val encoded = Uri.encode(pl.name)
                            navController.navigate("playlist/${pl.id}/$encoded")
                        },
                        onCreatePlaylist = viewModel::createPlaylist,
                        onDeletePlaylist = viewModel::deletePlaylist,
                        onCancelDownload = viewModel::cancelDownload,
                        onRemoveDownload = viewModel::removeDownload,
                        bottomPadding = innerPadding,
                    )
                }

                composable(
                    route = "playlist/{playlistId}/{playlistName}",
                    arguments = listOf(
                        navArgument("playlistId") { type = NavType.LongType },
                        navArgument("playlistName") { type = NavType.StringType },
                    ),
                ) { entry ->
                    val playlistId = entry.arguments?.getLong("playlistId") ?: return@composable
                    val playlistName = Uri.decode(entry.arguments?.getString("playlistName").orEmpty())
                    val items by remember(playlistId) {
                        viewModel.observePlaylistItems(playlistId)
                    }.collectAsState(initial = emptyList())

                    PlaylistDetailScreen(
                        playlistName = playlistName,
                        items = items,
                        repeatEnabled = playQueue.repeatEnabled,
                        onToggleRepeat = viewModel::toggleQueueRepeat,
                        onPlayAll = { videos, startIdx, shuffle ->
                            viewModel.playPlaylistQueue(playlistName, videos, startIdx, shuffle)
                        },
                        onRemoveItem = { videoId ->
                            viewModel.removePlaylistItem(playlistId, videoId)
                        },
                        onBack = { navController.popBackStack() },
                        bottomPadding = innerPadding,
                    )
                }

                composable("search") {
                    SearchScreen(
                        query = searchQuery,
                        filter = searchFilter,
                        searchState = searchState,
                        history = searchHistory,
                        subscribedIds = subscribedIds,
                        onQueryChange = viewModel::updateSearchQuery,
                        onFilterChange = viewModel::updateSearchFilter,
                        onSubmitSearch = { q -> viewModel.performSearch(q) },
                        onDeleteHistory = viewModel::deleteSearchHistory,
                        onBack = { navController.popBackStack() },
                        onVideoClick = { video -> viewModel.openVideo(video) },
                        onToggleSubscribe = viewModel::toggleSubscription,
                        bottomPadding = innerPadding,
                    )
                }

                composable("settings") {
                    SettingsScreen(
                        settings = settings,
                        cacheStats = cacheStats,
                        onToggleAmoled = viewModel.preferences::setAmoledDark,
                        onToggleSponsorBlock = viewModel.preferences::setSponsorBlockEnabled,
                        onToggleSponsorCategory = viewModel.preferences::toggleSponsorCategory,
                        onSelectQuality = viewModel.preferences::setPreferredQuality,
                        onToggleAutoplay = viewModel.preferences::setAutoplayRelated,
                        onSelectThreads = viewModel.preferences::setDownloadThreads,
                        onExportJson = viewModel::exportBackupJson,
                        onImportJson = viewModel::importBackupJson,
                        onImportTakeoutCsv = viewModel::importTakeoutCsv,
                        onClearHistory = viewModel::clearWatchHistory,
                        onClearCache = viewModel::clearCache,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
        }

        AnimatedVisibility(
            visible = overlay.isExpanded && overlay.activeVideo != null,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
        ) {
            overlay.activeVideo?.let { active ->
                PlayerScreen(
                    video = active,
                    detailsState = overlay.detailsState,
                    playback = playback,
                    playQueue = playQueue,
                    rawPlayer = if (playback.isConnected) viewModel.playerController.rawPlayer else null,
                    skipSegments = overlay.skipSegments,
                    downloadThreads = settings.downloadThreads,
                    isFullscreen = isFullscreen,
                    isInPipMode = isInPipMode,
                    onToggleFullscreen = onToggleFullscreen,
                    onCollapse = {
                        if (isFullscreen) onToggleFullscreen(false)
                        viewModel.collapsePlayer()
                    },
                    onTogglePlay = viewModel.playerController::togglePlayPause,
                    onSeekTo = viewModel.playerController::seekTo,
                    onSeekBy = viewModel.playerController::seekBy,
                    onPlayNext = viewModel::playNextInQueueOrRelated,
                    onSetSpeed = viewModel.playerController::setSpeed,
                    onSetSleepMinutes = viewModel.playerController::setSleepTimerMinutes,
                    onSetSleepEndOfVideo = viewModel.playerController::setSleepAtEndOfVideo,
                    onSwitchQuality = { url, label, audioOnly, companionAudioUrl ->
                        viewModel.playerController.switchQuality(url, label, audioOnly, companionAudioUrl)
                    },
                    onEnterPip = onEnterPip,
                    onRetry = { viewModel.openVideo(active) },
                    onRelatedClick = { rel -> viewModel.openVideo(rel) },
                    onDownloadSelected = viewModel::startDownload,
                    onSaveToPlaylist = viewModel::saveVideoToPlaylist,
                )
            }
        }
    }
}
