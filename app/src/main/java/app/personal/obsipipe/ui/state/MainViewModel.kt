package app.personal.obsipipe.ui.state

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.personal.obsipipe.ObsiPipeApp
import app.personal.obsipipe.data.local.DownloadEntity
import app.personal.obsipipe.data.local.LocalPlaylistEntity
import app.personal.obsipipe.data.local.PlaylistItemEntity
import app.personal.obsipipe.data.local.SearchHistoryEntity
import app.personal.obsipipe.data.local.SubscriptionEntity
import app.personal.obsipipe.data.local.WatchHistoryEntity
import app.personal.obsipipe.data.model.ChannelItem
import app.personal.obsipipe.data.model.HomeFeedMode
import app.personal.obsipipe.data.model.SearchFilter
import app.personal.obsipipe.data.model.SkipSegmentUi
import app.personal.obsipipe.data.model.StreamDetails
import app.personal.obsipipe.data.model.StreamOption
import app.personal.obsipipe.data.model.UiState
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.data.settings.UserSettings
import app.personal.obsipipe.player.PlaybackUiState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import uniffi.obsipipe_core.CacheStats

data class PlayerOverlayState(
    val isExpanded: Boolean = false,
    val activeVideo: VideoItem? = null,
    val detailsState: UiState<StreamDetails>? = null,
    val skipSegments: List<SkipSegmentUi> = emptyList(),
)

data class PlayQueueState(
    val playlistName: String? = null,
    val items: List<VideoItem> = emptyList(),
    val currentIndex: Int = -1,
    val shuffleEnabled: Boolean = false,
    val repeatEnabled: Boolean = false,
)

data class SearchResults(
    val videos: List<VideoItem> = emptyList(),
    val channels: List<ChannelItem> = emptyList(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as ObsiPipeApp
    private val db = app.database
    private val repo = app.youtubeRepository
    private val sbClient = app.sponsorBlockClient
    private val downloads = app.downloadController
    private val backup = app.backupManager
    val preferences = app.preferences
    val playerController = app.playerController

    val settings: StateFlow<UserSettings> = preferences.settings
    val playbackState: StateFlow<PlaybackUiState> = playerController.state

    val history: StateFlow<List<WatchHistoryEntity>> = db.watchHistoryDao().observeRecent(100)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val subscriptions: StateFlow<List<SubscriptionEntity>> = db.subscriptionDao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val playlists: StateFlow<List<LocalPlaylistEntity>> = db.playlistDao().observePlaylists()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val downloadItems: StateFlow<List<DownloadEntity>> = downloads.downloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val searchHistory: StateFlow<List<SearchHistoryEntity>> = db.searchHistoryDao().observeRecent()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _homeFeedState = MutableStateFlow<UiState<List<VideoItem>>>(UiState.Loading)
    val homeFeedState: StateFlow<UiState<List<VideoItem>>> = _homeFeedState.asStateFlow()

    private val _homeMode = MutableStateFlow(HomeFeedMode.FOR_YOU)
    val homeMode: StateFlow<HomeFeedMode> = _homeMode.asStateFlow()

    private val _selectedHomeTopic = MutableStateFlow<String?>(null)
    val selectedHomeTopic: StateFlow<String?> = _selectedHomeTopic.asStateFlow()

    private var homeNeedsRefresh = false

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    private val _searchFilter = MutableStateFlow(SearchFilter.VIDEO)
    val searchFilter: StateFlow<SearchFilter> = _searchFilter.asStateFlow()

    private val _searchState = MutableStateFlow<UiState<SearchResults>>(
        UiState.Empty("Cari video, musik, atau channel tanpa iklan.")
    )
    val searchState: StateFlow<UiState<SearchResults>> = _searchState.asStateFlow()

    private val _subFeedState = MutableStateFlow<UiState<List<VideoItem>>>(
        UiState.Empty("Belum ada langganan. Tambahkan channel atau impor CSV Google Takeout.")
    )
    val subFeedState: StateFlow<UiState<List<VideoItem>>> = _subFeedState.asStateFlow()

    private val _playerOverlay = MutableStateFlow(PlayerOverlayState())
    val playerOverlay: StateFlow<PlayerOverlayState> = _playerOverlay.asStateFlow()

    private val _playQueue = MutableStateFlow(PlayQueueState())
    val playQueue: StateFlow<PlayQueueState> = _playQueue.asStateFlow()

    private val _toastMessage = MutableStateFlow<String?>(null)
    val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

    private val _cacheStats = MutableStateFlow(app.metadataCache.stats())
    val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

    init {
        playerController.connect(
            onProgress = { positionMs, durationMs ->
                val current = _playerOverlay.value.activeVideo ?: return@connect
                viewModelScope.launch {
                    db.watchHistoryDao().upsert(
                        WatchHistoryEntity(
                            videoId = current.id,
                            url = current.url,
                            title = current.title,
                            channelName = current.channelName,
                            channelId = current.channelId,
                            channelUrl = current.channelUrl,
                            thumbnailUrl = current.thumbnailUrl,
                            durationSeconds = (durationMs / 1000L).coerceAtLeast(current.durationSeconds),
                            positionMs = positionMs,
                            watchedAtMs = System.currentTimeMillis(),
                        )
                    )
                }
            },
            onVideoEnded = {
                handleVideoEnded()
            },
        )
        loadHomeFeed(mode = HomeFeedMode.FOR_YOU)
    }

    fun clearToast() {
        _toastMessage.value = null
    }

    fun refreshHomeIfDirty() {
        if (homeNeedsRefresh) {
            homeNeedsRefresh = false
            loadHomeFeed(forceRefresh = true)
        }
    }

    fun selectHomeTopic(topic: String?) {
        val next = if (_selectedHomeTopic.value.equals(topic, ignoreCase = true)) null else topic
        _selectedHomeTopic.value = next
        loadHomeFeed(mode = _homeMode.value, topicOverride = next, forceRefresh = false)
    }

    fun loadHomeFeed(
        mode: HomeFeedMode = _homeMode.value,
        topicOverride: String? = _selectedHomeTopic.value,
        forceRefresh: Boolean = false,
    ) {
        _homeMode.value = mode
        _selectedHomeTopic.value = topicOverride
        homeNeedsRefresh = false
        _homeFeedState.value = UiState.Loading
        viewModelScope.launch {
            val hist = db.watchHistoryDao().getAll()
            val subs = db.subscriptionDao().getAll()
            val searches = db.searchHistoryDao().getRecent(10)
            repo.loadHomeFeed(
                history = hist,
                subscriptions = subs,
                searchHistory = searches,
                mode = mode,
                topicOverride = topicOverride,
                forceRefresh = forceRefresh,
            )
                .onSuccess { items ->
                    _homeFeedState.value = if (items.isEmpty()) {
                        UiState.Empty("Belum ada video yang bisa ditampilkan.")
                    } else {
                        UiState.Success(items)
                    }
                    refreshCacheStats()
                }
                .onFailure { err ->
                    _homeFeedState.value = UiState.Error(
                        err.localizedMessage ?: "Tidak dapat terhubung ke YouTube."
                    )
                }
        }
    }

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun updateSearchFilter(filter: SearchFilter) {
        _searchFilter.value = filter
        if (_searchQuery.value.isNotBlank()) {
            performSearch(_searchQuery.value, filter)
        }
    }

    fun performSearch(
        query: String = _searchQuery.value,
        filter: SearchFilter = _searchFilter.value,
    ) {
        val clean = query.trim()
        if (clean.isEmpty()) {
            _searchState.value = UiState.Empty("Ketik kata kunci pencarian.")
            return
        }
        _searchQuery.value = clean
        _searchState.value = UiState.Loading
        viewModelScope.launch {
            db.searchHistoryDao().upsert(SearchHistoryEntity(clean, System.currentTimeMillis()))
            homeNeedsRefresh = true
            repo.search(clean, filter)
                .onSuccess { (videos, channels) ->
                    _searchState.value = if (videos.isEmpty() && channels.isEmpty()) {
                        UiState.Empty("Tidak ada hasil untuk \"$clean\".")
                    } else {
                        UiState.Success(SearchResults(videos, channels))
                    }
                    refreshCacheStats()
                }
                .onFailure { err ->
                    _searchState.value = UiState.Error(
                        err.localizedMessage ?: "Pencarian gagal."
                    )
                }
        }
    }

    fun deleteSearchHistory(query: String) {
        viewModelScope.launch { db.searchHistoryDao().delete(query) }
    }

    fun openVideo(
        video: VideoItem,
        audioOnly: Boolean = false,
        fromQueue: Boolean = false,
    ) {
        if (!fromQueue) {
            _playQueue.value = PlayQueueState()
        }
        _playerOverlay.value = PlayerOverlayState(
            isExpanded = true,
            activeVideo = video,
            detailsState = UiState.Loading,
            skipSegments = emptyList(),
        )

        viewModelScope.launch {
            val savedPos = db.watchHistoryDao().findById(video.id)?.positionMs ?: 0L
            repo.getStreamDetails(video.url.ifBlank { video.id })
                .onSuccess { details ->
                    _playerOverlay.value = _playerOverlay.value.copy(
                        activeVideo = details.video,
                        detailsState = UiState.Success(details),
                    )
                    val resumeMs = if (details.video.durationSeconds > 30 &&
                        savedPos < (details.video.durationSeconds * 1000L) - 15_000L
                    ) {
                        savedPos
                    } else {
                        0L
                    }
                    // Start playback immediately without waiting on Room or SponsorBlock network calls.
                    playerController.playStream(
                        details = details,
                        preferredHeight = settings.value.preferredQualityHeight,
                        audioOnly = audioOnly,
                        startPositionMs = resumeMs,
                    )

                    launch {
                        db.watchHistoryDao().upsert(
                            WatchHistoryEntity(
                                videoId = details.video.id,
                                url = details.video.url,
                                title = details.video.title,
                                channelName = details.video.channelName,
                                channelId = details.video.channelId,
                                channelUrl = details.video.channelUrl,
                                thumbnailUrl = details.video.thumbnailUrl,
                                durationSeconds = details.video.durationSeconds,
                                positionMs = resumeMs,
                                watchedAtMs = System.currentTimeMillis(),
                            )
                        )
                    }

                    launch {
                        val curSettings = settings.value
                        val segs = if (curSettings.sponsorBlockEnabled) {
                            sbClient.fetchSegments(details.video.id, curSettings.sponsorCategories)
                        } else {
                            emptyList()
                        }
                        if (_playerOverlay.value.activeVideo?.id == details.video.id) {
                            _playerOverlay.value = _playerOverlay.value.copy(skipSegments = segs)
                            playerController.updateSkipSegments(segs, curSettings.sponsorBlockEnabled)
                        }
                        refreshCacheStats()
                    }

                    // Quietly prefetch 1 next video after initial buffering settles.
                    launch {
                        delay(4_000L)
                        val q = _playQueue.value
                        val nextUrl = if (q.items.isNotEmpty() && q.currentIndex in 0 until q.items.lastIndex) {
                            q.items[q.currentIndex + 1].url
                        } else {
                            details.relatedVideos.firstOrNull()?.url
                        }
                        if (!nextUrl.isNullOrBlank()) {
                            repo.prefetchStreamDetails(nextUrl)
                        }
                    }
                }
                .onFailure { err ->
                    _playerOverlay.value = _playerOverlay.value.copy(
                        detailsState = UiState.Error(
                            err.localizedMessage ?: "Gagal mengambil stream video."
                        ),
                    )
                }
        }
    }

    fun openExternalUrl(url: String) {
        val placeholder = VideoItem(
            id = url,
            url = url,
            title = "Memuat tautan...",
            channelName = "",
        )
        openVideo(placeholder)
    }

    fun expandPlayer() {
        _playerOverlay.value = _playerOverlay.value.copy(isExpanded = true)
    }

    fun collapsePlayer() {
        _playerOverlay.value = _playerOverlay.value.copy(isExpanded = false)
    }

    fun dismissPlayer() {
        playerController.stop()
        playerController.clearSleepTimer()
        _playQueue.value = PlayQueueState()
        _playerOverlay.value = PlayerOverlayState()
    }

    fun playPlaylistQueue(
        playlistName: String,
        items: List<VideoItem>,
        startIndex: Int = 0,
        shuffle: Boolean = false,
        repeat: Boolean = _playQueue.value.repeatEnabled,
    ) {
        if (items.isEmpty()) return
        val queueItems = if (shuffle) items.shuffled() else items
        val safeIdx = if (shuffle) 0 else startIndex.coerceIn(0, queueItems.lastIndex)
        _playQueue.value = PlayQueueState(
            playlistName = playlistName,
            items = queueItems,
            currentIndex = safeIdx,
            shuffleEnabled = shuffle,
            repeatEnabled = repeat,
        )
        openVideo(queueItems[safeIdx], fromQueue = true)
    }

    fun toggleQueueShuffle() {
        _playQueue.value = _playQueue.value.copy(shuffleEnabled = !_playQueue.value.shuffleEnabled)
    }

    fun toggleQueueRepeat() {
        _playQueue.value = _playQueue.value.copy(repeatEnabled = !_playQueue.value.repeatEnabled)
    }

    fun playNextInQueueOrRelated() {
        val q = _playQueue.value
        if (q.items.isNotEmpty() && q.currentIndex >= 0) {
            val nextIdx = if (q.shuffleEnabled && q.items.size > 1) {
                var candidate = q.items.indices.random()
                if (candidate == q.currentIndex) candidate = (candidate + 1) % q.items.size
                candidate
            } else {
                q.currentIndex + 1
            }
            val resolvedIdx = when {
                nextIdx < q.items.size -> nextIdx
                q.repeatEnabled -> 0
                else -> -1
            }
            if (resolvedIdx >= 0) {
                _playQueue.value = q.copy(currentIndex = resolvedIdx)
                openVideo(q.items[resolvedIdx], audioOnly = playbackState.value.audioOnly, fromQueue = true)
                return
            }
        }

        val related = (_playerOverlay.value.detailsState as? UiState.Success)?.data?.relatedVideos
        val nextRelated = related?.firstOrNull()
        if (nextRelated != null) {
            openVideo(nextRelated, audioOnly = playbackState.value.audioOnly)
        }
    }

    private fun handleVideoEnded() {
        val q = _playQueue.value
        if (q.items.isNotEmpty()) {
            playNextInQueueOrRelated()
            return
        }
        if (settings.value.autoplayRelated) {
            playNextInQueueOrRelated()
        }
    }

    fun toggleSubscription(channel: ChannelItem) {
        viewModelScope.launch {
            val existing = db.subscriptionDao().getAll().any { it.channelId == channel.id }
            if (existing) {
                db.subscriptionDao().deleteById(channel.id)
                _toastMessage.value = "Berhenti mengikuti ${channel.name}"
            } else {
                db.subscriptionDao().upsert(
                    SubscriptionEntity(
                        channelId = channel.id,
                        name = channel.name,
                        url = channel.url,
                        avatarUrl = channel.avatarUrl,
                        subscribedAtMs = System.currentTimeMillis(),
                    )
                )
                _toastMessage.value = "Mengikuti ${channel.name}"
            }
        }
    }

    fun loadSubscriptionFeed() {
        viewModelScope.launch {
            val subs = db.subscriptionDao().getAll()
            if (subs.isEmpty()) {
                _subFeedState.value = UiState.Empty(
                    "Belum ada langganan. Tambahkan channel dari pencarian atau impor CSV Google Takeout."
                )
                return@launch
            }
            _subFeedState.value = UiState.Loading
            val collected = mutableListOf<VideoItem>()
            // Limit parallel fetches to stay gentle on battery and network.
            for (sub in subs.take(10)) {
                repo.getLatestFromChannel(sub.url).onSuccess { items ->
                    collected.addAll(items.take(4))
                }
            }
            _subFeedState.value = if (collected.isEmpty()) {
                UiState.Empty("Belum ada unggahan terbaru yang bisa dimuat.")
            } else {
                UiState.Success(collected)
            }
        }
    }

    fun saveVideoToPlaylist(playlistName: String, video: VideoItem) {
        viewModelScope.launch {
            val current = db.playlistDao().getAllPlaylists()
            val targetId = current.firstOrNull { it.name.equals(playlistName, ignoreCase = true) }?.id
                ?: db.playlistDao().insertPlaylist(
                    LocalPlaylistEntity(name = playlistName.trim(), createdAtMs = System.currentTimeMillis())
                )
            db.playlistDao().insertItem(
                PlaylistItemEntity(
                    playlistId = targetId,
                    videoId = video.id,
                    url = video.url,
                    title = video.title,
                    channelName = video.channelName,
                    thumbnailUrl = video.thumbnailUrl,
                    durationSeconds = video.durationSeconds,
                    addedAtMs = System.currentTimeMillis(),
                )
            )
            _toastMessage.value = "Disimpan ke \"$playlistName\""
        }
    }

    fun createPlaylist(name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        viewModelScope.launch {
            db.playlistDao().insertPlaylist(
                LocalPlaylistEntity(name = clean, createdAtMs = System.currentTimeMillis())
            )
        }
    }

    fun deletePlaylist(playlistId: Long) {
        viewModelScope.launch { db.playlistDao().deletePlaylist(playlistId) }
    }

    fun removePlaylistItem(playlistId: Long, videoId: String) {
        viewModelScope.launch { db.playlistDao().removeItem(playlistId, videoId) }
    }

    fun observePlaylistItems(playlistId: Long) = db.playlistDao().observeItems(playlistId)

    fun startDownload(video: VideoItem, stream: StreamOption) {
        downloads.enqueueDownload(video, stream, settings.value.downloadThreads)
            .onSuccess {
                _toastMessage.value = "Unduhan dimulai: ${stream.qualityLabel}"
            }
            .onFailure { err ->
                _toastMessage.value = err.localizedMessage ?: "Gagal memulai unduhan"
            }
    }

    fun cancelDownload(taskId: String) = downloads.cancel(taskId)
    fun removeDownload(entity: DownloadEntity) = downloads.remove(entity)

    suspend fun exportBackupJson(): String = backup.exportJson()

    fun importBackupJson(rawJson: String) {
        viewModelScope.launch {
            backup.importJson(rawJson)
                .onSuccess { sum ->
                    _toastMessage.value =
                        "Impor selesai: ${sum.subscriptionsImported} channel, ${sum.historyImported} riwayat"
                }
                .onFailure { err ->
                    _toastMessage.value = "Format JSON tidak valid: ${err.localizedMessage}"
                }
        }
    }

    fun importTakeoutCsv(rawCsv: String) {
        viewModelScope.launch {
            backup.importTakeoutCsv(rawCsv)
                .onSuccess { sum ->
                    _toastMessage.value = "Impor Takeout selesai: ${sum.subscriptionsImported} channel"
                    if (sum.subscriptionsImported > 0) loadSubscriptionFeed()
                }
                .onFailure { err ->
                    _toastMessage.value = "Gagal membaca CSV: ${err.localizedMessage}"
                }
        }
    }

    fun clearWatchHistory() {
        viewModelScope.launch {
            db.watchHistoryDao().clearAll()
            _toastMessage.value = "Riwayat tontonan dibersihkan"
        }
    }

    fun clearCache() {
        app.metadataCache.clear()
        refreshCacheStats()
        _toastMessage.value = "Cache memori dikosongkan"
    }

    fun refreshCacheStats() {
        _cacheStats.value = app.metadataCache.stats()
    }

    suspend fun isChannelSubscribed(channelId: String): Boolean =
        db.subscriptionDao().observeIsSubscribed(channelId).first()

    override fun onCleared() {
        playerController.release()
        super.onCleared()
    }
}
