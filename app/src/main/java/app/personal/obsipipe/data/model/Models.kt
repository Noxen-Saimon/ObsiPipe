package app.personal.obsipipe.data.model

import kotlinx.serialization.Serializable

@Serializable
data class VideoItem(
    val id: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelId: String = "",
    val channelUrl: String = "",
    val channelAvatarUrl: String = "",
    val thumbnailUrl: String = "",
    val durationSeconds: Long = 0L,
    val viewCount: Long = -1L,
    val uploadDateText: String = "",
    val uploadTimestampMs: Long = -1L,
    val isLive: Boolean = false,
    val isMusic: Boolean = false,
    val rankReason: String = "",
)

@Serializable
data class ChannelItem(
    val id: String,
    val name: String,
    val url: String,
    val avatarUrl: String = "",
    val subscriberCount: Long = -1L,
    val description: String = "",
)

@Serializable
data class StreamOption(
    val url: String,
    val formatLabel: String,
    val qualityLabel: String,
    val mimeType: String,
    val isVideoOnly: Boolean = false,
    val isAudioOnly: Boolean = false,
    val bitrate: Int = 0,
    val height: Int = 0,
    val extension: String = "mp4",
)

@Serializable
data class StreamDetails(
    val video: VideoItem,
    val description: String,
    val likeCount: Long,
    val viewCount: Long,
    val progressiveStreams: List<StreamOption>,
    val videoOnlyStreams: List<StreamOption>,
    val audioStreams: List<StreamOption>,
    val hlsUrl: String?,
    val dashUrl: String?,
    val relatedVideos: List<VideoItem>,
) {
    fun bestPlayableStream(preferredHeight: Int = 720, audioOnly: Boolean = false): StreamOption? {
        if (audioOnly) {
            return audioStreams.maxByOrNull { it.bitrate }
        }
        val matchingProg = progressiveStreams
            .filter { it.height in 1..preferredHeight }
            .maxByOrNull { it.height }
        return matchingProg
            ?: progressiveStreams.maxByOrNull { it.height }
            ?: audioStreams.maxByOrNull { it.bitrate }
    }

    fun bestAudioForAdaptive(): StreamOption? =
        audioStreams.firstOrNull { it.extension.equals("m4a", ignoreCase = true) }
            ?: audioStreams.maxByOrNull { it.bitrate }

    fun bestVideoOnlyForHeight(preferredHeight: Int): StreamOption? =
        videoOnlyStreams
            .filter { it.height in 1..preferredHeight }
            .maxByOrNull { it.height }
            ?: videoOnlyStreams.minByOrNull { kotlin.math.abs(it.height - preferredHeight) }
}

data class SkipSegmentUi(
    val startMs: Long,
    val endMs: Long,
    val category: String,
    val uuid: String,
)

enum class SearchFilter(val label: String) {
    VIDEO("Video"),
    MUSIC("Musik"),
    CHANNEL("Channel"),
}

enum class HomeFeedMode(val label: String) {
    FOR_YOU("Untuk Kamu"),
    LATEST("Terbaru"),
    MUSIC("YouTube Music"),
}

sealed interface UiState<out T> {
    data object Loading : UiState<Nothing>
    data class Success<T>(val data: T) : UiState<T>
    data class Empty(val message: String) : UiState<Nothing>
    data class Error(val message: String) : UiState<Nothing>
}
