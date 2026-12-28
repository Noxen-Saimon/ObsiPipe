package app.personal.obsipipe.data.extractor

import app.personal.obsipipe.data.local.SearchHistoryEntity
import app.personal.obsipipe.data.local.SubscriptionEntity
import app.personal.obsipipe.data.local.WatchHistoryEntity
import app.personal.obsipipe.data.model.ChannelItem
import app.personal.obsipipe.data.model.HomeFeedMode
import app.personal.obsipipe.data.model.SearchFilter
import app.personal.obsipipe.data.model.StreamDetails
import app.personal.obsipipe.data.model.StreamOption
import app.personal.obsipipe.data.model.VideoItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.schabi.newpipe.extractor.InfoItem
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.channel.ChannelInfoItem
import org.schabi.newpipe.extractor.linkhandler.SearchQueryHandler
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import uniffi.obsipipe_core.FeedCandidate
import uniffi.obsipipe_core.MetadataCache
import uniffi.obsipipe_core.SearchSignal
import uniffi.obsipipe_core.WatchSignal
import uniffi.obsipipe_core.extractYoutubeVideoId
import uniffi.obsipipe_core.rankFeedItems

class YouTubeRepository(
    private val cache: MetadataCache,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val youtube = ServiceList.YouTube

    suspend fun loadHomeFeed(
        history: List<WatchHistoryEntity>,
        subscriptions: List<SubscriptionEntity>,
        searchHistory: List<SearchHistoryEntity>,
        mode: HomeFeedMode = HomeFeedMode.FOR_YOU,
        topicOverride: String? = null,
        forceRefresh: Boolean = false,
    ): Result<List<VideoItem>> = withContext(Dispatchers.IO) {
        runCatching {
            val activeQueries = if (!topicOverride.isNullOrBlank()) {
                listOf(topicOverride.trim())
            } else {
                searchHistory.map { it.query.trim() }.filter { it.isNotEmpty() }.distinct().take(3)
            }

            val queryKey = activeQueries.joinToString("|") { it.lowercase() }.ifBlank { "default" }
            val cacheKey = "feed:${mode.name}:$queryKey"

            val baseItems = if (!forceRefresh) {
                cache.get(cacheKey)?.let { cached ->
                    runCatching { json.decodeFromString<List<VideoItem>>(cached) }.getOrNull()
                }
            } else {
                null
            } ?: fetchHomeCandidatePool(activeQueries, mode, hasTopicOverride = !topicOverride.isNullOrBlank())
                .also { items ->
                    if (items.isNotEmpty()) {
                        cache.put(cacheKey, json.encodeToString(items), ttlSeconds = 300UL)
                    }
                }

            if (baseItems.isEmpty()) {
                return@runCatching emptyList()
            }

            val nowMs = System.currentTimeMillis()

            // Dedicated "Terbaru" tab prioritizes actual upload freshness first.
            if (mode == HomeFeedMode.LATEST) {
                val sorted = baseItems.sortedWith(
                    compareByDescending<VideoItem> { it.isLive }
                        .thenBy { estimateAgeHours(it, nowMs, fallbackHours = 9999.0) },
                )
                return@runCatching sorted.map { item ->
                    val label = if (!topicOverride.isNullOrBlank()) {
                        "Terbaru · $topicOverride"
                    } else if (item.rankReason.isNotBlank()) {
                        item.rankReason
                    } else if (estimateAgeHours(item, nowMs, fallbackHours = 9999.0) <= 24.0) {
                        "Baru diunggah"
                    } else {
                        ""
                    }
                    item.copy(rankReason = label)
                }
            }

            if (history.isEmpty() && subscriptions.isEmpty() && activeQueries.isEmpty()) {
                return@runCatching baseItems
            }

            val candidates = baseItems.mapIndexed { idx, item ->
                FeedCandidate(
                    videoId = item.id,
                    title = item.title,
                    channelId = item.channelId.ifBlank { item.channelName },
                    channelName = item.channelName,
                    durationSeconds = item.durationSeconds.coerceAtLeast(0L).toULong(),
                    ageHours = estimateAgeHours(item, nowMs, fallbackHours = idx * 4.0 + 18.0),
                    isLive = item.isLive,
                )
            }

            val watchSignals = history.take(80).map { h ->
                val ratio = if (h.durationSeconds > 0) {
                    (h.positionMs / 1000.0) / h.durationSeconds.toDouble()
                } else {
                    0.5
                }
                val daysAgo = ((nowMs - h.watchedAtMs).coerceAtLeast(0L)) / 86_400_000.0
                WatchSignal(
                    videoId = h.videoId,
                    title = h.title,
                    channelId = h.channelId.ifBlank { h.channelName },
                    watchRatio = ratio.coerceIn(0.0, 1.0),
                    daysAgo = daysAgo,
                )
            }

            val searchSignals = if (!topicOverride.isNullOrBlank()) {
                listOf(SearchSignal(query = topicOverride.trim(), daysAgo = 0.0))
            } else {
                searchHistory.take(10).map { s ->
                    val daysAgo = ((nowMs - s.searchedAtMs).coerceAtLeast(0L)) / 86_400_000.0
                    SearchSignal(query = s.query, daysAgo = daysAgo)
                }
            }

            val subIds = subscriptions.map { it.channelId }
            val ranked = rankFeedItems(candidates, watchSignals, searchSignals, subIds)
            val byId = baseItems.associateBy { it.id }

            ranked.mapNotNull { r ->
                byId[r.videoId]?.copy(rankReason = r.reason)
            }
        }
    }

    private fun fetchHomeCandidatePool(
        activeQueries: List<String>,
        mode: HomeFeedMode,
        hasTopicOverride: Boolean,
    ): List<VideoItem> {
        val pool = LinkedHashMap<String, VideoItem>()
        val searchFilter = if (mode == HomeFeedMode.MUSIC) SearchFilter.MUSIC else SearchFilter.VIDEO

        // Pull fresh candidates strictly from recent searches/topics first so Home mirrors user interests.
        for ((idx, query) in activeQueries.withIndex()) {
            val freshLimit = when {
                hasTopicOverride -> 14
                idx == 0 -> 10
                else -> 6
            }
            val generalLimit = when {
                hasTopicOverride -> 18
                idx == 0 -> 12
                else -> 8
            }

            // Always fetch a freshness-oriented query for every active recent topic.
            val freshQuery = if (mode == HomeFeedMode.MUSIC) {
                "$query remix terbaru"
            } else {
                "$query terbaru"
            }
            runCatching { searchVideosInternal(freshQuery, searchFilter) }
                .getOrDefault(emptyList())
                .take(freshLimit)
                .forEach { item ->
                    pool.putIfAbsent(item.id, item)
                }

            runCatching { searchVideosInternal(query, searchFilter) }
                .getOrDefault(emptyList())
                .take(generalLimit)
                .forEach { item ->
                    pool.putIfAbsent(item.id, item)
                }
        }

        // Only pull general Trending/Music when the user has no recent searches or results are too sparse.
        if (activeQueries.isEmpty() || pool.size < 8) {
            val discovery = runCatching {
                fetchBaseFeed(musicOnly = mode == HomeFeedMode.MUSIC)
            }.getOrDefault(emptyList())
            val needed = if (activeQueries.isEmpty()) 25 else (12 - pool.size).coerceAtLeast(0)
            for (item in discovery.take(needed)) {
                pool.putIfAbsent(item.id, item)
            }
        }

        return pool.values.toList()
    }

    private fun fetchBaseFeed(musicOnly: Boolean): List<VideoItem> {
        return if (musicOnly) {
            searchVideosInternal("music official audio", SearchFilter.MUSIC)
        } else {
            val kioskList = youtube.kioskList
            val extractor = kioskList.defaultKioskExtractor
            extractor.fetchPage()
            extractor.initialPage.items
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem(isMusic = false) }
        }
    }

    suspend fun search(
        query: String,
        filter: SearchFilter,
    ): Result<Pair<List<VideoItem>, List<ChannelItem>>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanQuery = query.trim()
            if (cleanQuery.isEmpty()) return@runCatching Pair(emptyList(), emptyList())

            val cacheKey = "search:${filter.name}:$cleanQuery"
            if (filter != SearchFilter.CHANNEL) {
                cache.get(cacheKey)?.let { cached ->
                    runCatching {
                        json.decodeFromString<List<VideoItem>>(cached)
                    }.getOrNull()?.let { return@runCatching Pair(it, emptyList()) }
                }
            }

            val contentFilters = when (filter) {
                SearchFilter.VIDEO -> listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
                SearchFilter.MUSIC -> listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
                SearchFilter.CHANNEL -> listOf(YoutubeSearchQueryHandlerFactory.CHANNELS)
            }

            val handler: SearchQueryHandler = youtube.searchQHFactory.fromQuery(
                cleanQuery,
                contentFilters,
                "",
            )
            val extractor = youtube.getSearchExtractor(handler)
            extractor.fetchPage()

            val videos = mutableListOf<VideoItem>()
            val channels = mutableListOf<ChannelItem>()

            for (item: InfoItem in extractor.initialPage.items) {
                when (item) {
                    is StreamInfoItem -> item.toVideoItem(isMusic = filter == SearchFilter.MUSIC)?.let(videos::add)
                    is ChannelInfoItem -> channels.add(
                        ChannelItem(
                            id = extractChannelId(item.url, item.name),
                            name = item.name.orEmpty(),
                            url = item.url.orEmpty(),
                            avatarUrl = item.thumbnails.maxByOrNull { it.width }?.url.orEmpty(),
                            subscriberCount = item.subscriberCount,
                            description = item.description.orEmpty(),
                        )
                    )
                }
            }

            if (filter != SearchFilter.CHANNEL && videos.isNotEmpty()) {
                cache.put(cacheKey, json.encodeToString(videos), ttlSeconds = 300UL)
            }

            Pair(videos, channels)
        }
    }

    private fun searchVideosInternal(query: String, filter: SearchFilter): List<VideoItem> {
        val contentFilters = if (filter == SearchFilter.MUSIC) {
            listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        } else {
            listOf(YoutubeSearchQueryHandlerFactory.VIDEOS)
        }
        val handler = youtube.searchQHFactory.fromQuery(query, contentFilters, "")
        val extractor = youtube.getSearchExtractor(handler)
        extractor.fetchPage()
        return extractor.initialPage.items
            .filterIsInstance<StreamInfoItem>()
            .mapNotNull { it.toVideoItem(isMusic = filter == SearchFilter.MUSIC) }
    }

    suspend fun prefetchStreamDetails(urlOrId: String) {
        val videoId = extractYoutubeVideoId(urlOrId) ?: return
        if (cache.get("stream:$videoId") != null) return
        getStreamDetails(urlOrId)
    }

    suspend fun getStreamDetails(urlOrId: String): Result<StreamDetails> = withContext(Dispatchers.IO) {
        runCatching {
            val videoUrl = resolveYouTubeUrl(urlOrId)
            val cacheKeyId = extractYoutubeVideoId(videoUrl)
            if (cacheKeyId != null) {
                cache.get("stream:$cacheKeyId")?.let { cached ->
                    runCatching { json.decodeFromString<StreamDetails>(cached) }
                        .getOrNull()?.let { return@runCatching it }
                }
            }

            val info = StreamInfo.getInfo(youtube, videoUrl)
            val id = extractYoutubeVideoId(info.url) ?: info.id.orEmpty()

            val videoItem = VideoItem(
                id = id,
                url = info.url,
                title = info.name.orEmpty(),
                channelName = info.uploaderName.orEmpty(),
                channelId = extractChannelId(info.uploaderUrl, info.uploaderName),
                channelUrl = info.uploaderUrl.orEmpty(),
                channelAvatarUrl = info.uploaderAvatars.maxByOrNull { it.width }?.url.orEmpty(),
                thumbnailUrl = info.thumbnails.maxByOrNull { it.width }?.url.orEmpty(),
                durationSeconds = info.duration.coerceAtLeast(0L),
                viewCount = info.viewCount,
                uploadDateText = info.textualUploadDate.orEmpty(),
                uploadTimestampMs = info.uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() ?: -1L,
                isLive = info.streamType == StreamType.LIVE_STREAM ||
                    info.streamType == StreamType.AUDIO_LIVE_STREAM,
            )

            val progressive = info.videoStreams
                .filter { it.isUrl && !it.content.isNullOrBlank() }
                .map { s ->
                    StreamOption(
                        url = s.content,
                        formatLabel = "${s.resolution.orEmpty()} (${s.format?.suffix?.uppercase() ?: "MP4"})",
                        qualityLabel = s.resolution.orEmpty().ifBlank { "Auto" },
                        mimeType = s.format?.mimeType ?: "video/mp4",
                        height = s.height,
                        extension = s.format?.suffix ?: "mp4",
                    )
                }
                .sortedByDescending { it.height }

            val videoOnly = info.videoOnlyStreams
                .filter { it.isUrl && !it.content.isNullOrBlank() }
                .map { s ->
                    StreamOption(
                        url = s.content,
                        formatLabel = "${s.resolution.orEmpty()} Video (${s.format?.suffix?.uppercase() ?: "MP4"})",
                        qualityLabel = s.resolution.orEmpty().ifBlank { "${s.height}p" },
                        mimeType = s.format?.mimeType ?: "video/mp4",
                        isVideoOnly = true,
                        height = s.height,
                        extension = s.format?.suffix ?: "mp4",
                    )
                }
                .sortedByDescending { it.height }

            val audio = info.audioStreams
                .filter { it.isUrl && !it.content.isNullOrBlank() }
                .map { s ->
                    val kbps = s.averageBitrate.takeIf { it > 0 } ?: 128
                    StreamOption(
                        url = s.content,
                        formatLabel = "${kbps} kbps (${s.format?.suffix?.uppercase() ?: "M4A"})",
                        qualityLabel = "${kbps} kbps",
                        mimeType = s.format?.mimeType ?: "audio/mp4",
                        isAudioOnly = true,
                        bitrate = kbps,
                        extension = s.format?.suffix ?: "m4a",
                    )
                }
                .sortedByDescending { it.bitrate }

            val related = info.relatedItems
                .filterIsInstance<StreamInfoItem>()
                .mapNotNull { it.toVideoItem(isMusic = false) }
                .take(20)

            StreamDetails(
                video = videoItem,
                description = info.description?.content.orEmpty(),
                likeCount = info.likeCount,
                viewCount = info.viewCount,
                progressiveStreams = progressive,
                videoOnlyStreams = videoOnly,
                audioStreams = audio,
                hlsUrl = info.hlsUrl?.takeIf { it.isNotBlank() },
                dashUrl = info.dashMpdUrl?.takeIf { it.isNotBlank() },
                relatedVideos = related,
            ).also { details ->
                // Cache extracted stream URLs for 20 minutes in Rust RAM cache.
                if (details.video.id.isNotBlank()) {
                    runCatching {
                        cache.put("stream:${details.video.id}", json.encodeToString(details), ttlSeconds = 1200UL)
                    }
                }
            }
        }
    }

    suspend fun getLatestFromChannel(channelUrl: String): Result<List<VideoItem>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val extractor = youtube.getFeedExtractor(channelUrl)
                    ?: return@runCatching emptyList()
                extractor.fetchPage()
                extractor.initialPage.items
                    .filterIsInstance<StreamInfoItem>()
                    .mapNotNull { it.toVideoItem(isMusic = false) }
                    .take(15)
            }
        }

    fun resolveYouTubeUrl(urlOrId: String): String {
        val trimmed = urlOrId.trim()
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
            return trimmed
        }
        val id = extractYoutubeVideoId(trimmed) ?: trimmed
        return "https://www.youtube.com/watch?v=$id"
    }

    private fun StreamInfoItem.toVideoItem(isMusic: Boolean): VideoItem? {
        val rawUrl = url ?: return null
        val id = extractYoutubeVideoId(rawUrl) ?: rawUrl.hashCode().toString()
        val thumb = thumbnails.maxByOrNull { it.width }?.url.orEmpty()
        val avatar = runCatching { uploaderAvatars.maxByOrNull { it.width }?.url.orEmpty() }
            .getOrDefault("")
        val tsMs = runCatching { uploadDate?.offsetDateTime()?.toInstant()?.toEpochMilli() }
            .getOrNull() ?: -1L
        return VideoItem(
            id = id,
            url = rawUrl,
            title = name.orEmpty(),
            channelName = uploaderName.orEmpty(),
            channelId = extractChannelId(uploaderUrl, uploaderName),
            channelUrl = uploaderUrl.orEmpty(),
            channelAvatarUrl = avatar,
            thumbnailUrl = thumb,
            durationSeconds = duration.coerceAtLeast(0L),
            viewCount = viewCount,
            uploadDateText = textualUploadDate.orEmpty(),
            uploadTimestampMs = tsMs,
            isLive = streamType == StreamType.LIVE_STREAM ||
                streamType == StreamType.AUDIO_LIVE_STREAM,
            isMusic = isMusic,
        )
    }

    private fun estimateAgeHours(item: VideoItem, nowMs: Long, fallbackHours: Double): Double {
        if (item.isLive) return 0.0
        if (item.uploadTimestampMs > 0L) {
            return ((nowMs - item.uploadTimestampMs).coerceAtLeast(0L)) / 3_600_000.0
        }
        return parseRelativeUploadHours(item.uploadDateText) ?: fallbackHours
    }

    private fun parseRelativeUploadHours(text: String): Double? {
        val lower = text.trim().lowercase()
        if (lower.isEmpty()) return null
        val num = Regex("""(\d+)""").find(lower)?.groupValues?.getOrNull(1)?.toDoubleOrNull() ?: return null
        return when {
            lower.contains("second") || lower.contains("detik") -> 0.05
            lower.contains("minute") || lower.contains("menit") -> (num / 60.0).coerceAtLeast(0.05)
            lower.contains("hour") || lower.contains("jam") -> num
            lower.contains("day") || lower.contains("hari") -> num * 24.0
            lower.contains("week") || lower.contains("minggu") -> num * 24.0 * 7.0
            lower.contains("month") || lower.contains("bulan") -> num * 24.0 * 30.0
            lower.contains("year") || lower.contains("tahun") -> num * 24.0 * 365.0
            else -> null
        }
    }

    private fun extractChannelId(channelUrl: String?, fallbackName: String?): String {
        if (!channelUrl.isNullOrBlank()) {
            val cleaned = channelUrl.substringBefore('?').trimEnd('/')
            val last = cleaned.substringAfterLast('/')
            if (last.isNotBlank()) return last
        }
        return fallbackName.orEmpty().lowercase().replace(" ", "_")
    }
}
