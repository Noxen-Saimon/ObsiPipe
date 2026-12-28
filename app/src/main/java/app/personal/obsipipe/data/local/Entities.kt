package app.personal.obsipipe.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.Serializable

@Serializable
@Entity(tableName = "watch_history")
data class WatchHistoryEntity(
    @PrimaryKey val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val channelId: String,
    val channelUrl: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val positionMs: Long,
    val watchedAtMs: Long,
)

@Serializable
@Entity(tableName = "subscriptions")
data class SubscriptionEntity(
    @PrimaryKey val channelId: String,
    val name: String,
    val url: String,
    val avatarUrl: String,
    val subscribedAtMs: Long,
)

@Serializable
@Entity(tableName = "local_playlists")
data class LocalPlaylistEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val createdAtMs: Long,
)

@Serializable
@Entity(
    tableName = "playlist_items",
    primaryKeys = ["playlistId", "videoId"],
)
data class PlaylistItemEntity(
    val playlistId: Long,
    val videoId: String,
    val url: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val durationSeconds: Long,
    val addedAtMs: Long,
)

@Entity(tableName = "downloads")
data class DownloadEntity(
    @PrimaryKey val taskId: String,
    val videoId: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String,
    val formatLabel: String,
    val isAudioOnly: Boolean,
    val outputPath: String,
    val status: String,
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val errorMessage: String?,
    val createdAtMs: Long,
)

@Entity(tableName = "search_history")
data class SearchHistoryEntity(
    @PrimaryKey val query: String,
    val searchedAtMs: Long,
)
