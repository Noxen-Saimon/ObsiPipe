package app.personal.obsipipe.data.backup

import app.personal.obsipipe.data.local.LocalPlaylistEntity
import app.personal.obsipipe.data.local.ObsiPipeDatabase
import app.personal.obsipipe.data.local.PlaylistItemEntity
import app.personal.obsipipe.data.local.SubscriptionEntity
import app.personal.obsipipe.data.local.WatchHistoryEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
data class BackupPayload(
    val formatVersion: Int = 1,
    val exportedAtMs: Long,
    val subscriptions: List<SubscriptionEntity>,
    val history: List<WatchHistoryEntity>,
    val playlists: List<LocalPlaylistEntity>,
    val playlistItems: List<PlaylistItemEntity>,
)

data class ImportSummary(
    val subscriptionsImported: Int,
    val historyImported: Int,
    val playlistsImported: Int,
)

class BackupManager(
    private val db: ObsiPipeDatabase,
) {
    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
    }

    suspend fun exportJson(): String = withContext(Dispatchers.IO) {
        val payload = BackupPayload(
            exportedAtMs = System.currentTimeMillis(),
            subscriptions = db.subscriptionDao().getAll(),
            history = db.watchHistoryDao().getAll(),
            playlists = db.playlistDao().getAllPlaylists(),
            playlistItems = db.playlistDao().getAllItems(),
        )
        json.encodeToString(payload)
    }

    suspend fun importJson(rawJson: String): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val payload = json.decodeFromString<BackupPayload>(rawJson)
            if (payload.subscriptions.isNotEmpty()) {
                db.subscriptionDao().upsertAll(payload.subscriptions)
            }
            if (payload.history.isNotEmpty()) {
                db.watchHistoryDao().upsertAll(payload.history)
            }
            var plCount = 0
            for (playlist in payload.playlists) {
                db.playlistDao().insertPlaylist(playlist)
                plCount++
            }
            if (payload.playlistItems.isNotEmpty()) {
                db.playlistDao().insertItems(payload.playlistItems)
            }
            ImportSummary(
                subscriptionsImported = payload.subscriptions.size,
                historyImported = payload.history.size,
                playlistsImported = plCount,
            )
        }
    }

    /**
     * Imports Google Takeout YouTube subscriptions.csv format:
     * Channel Id,Channel Url,Channel Title
     */
    suspend fun importTakeoutCsv(rawCsv: String): Result<ImportSummary> = withContext(Dispatchers.IO) {
        runCatching {
            val lines = rawCsv.lineSequence()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toList()

            if (lines.isEmpty()) {
                return@runCatching ImportSummary(0, 0, 0)
            }

            val startIndex = if (lines.first().lowercase().contains("channel id")) 1 else 0
            val now = System.currentTimeMillis()
            val subs = mutableListOf<SubscriptionEntity>()

            for (i in startIndex until lines.size) {
                val cols = parseCsvRow(lines[i])
                if (cols.size >= 3) {
                    val channelId = cols[0].trim()
                    val url = cols[1].trim()
                    val title = cols[2].trim()
                    if (channelId.isNotBlank() && url.startsWith("http")) {
                        subs.add(
                            SubscriptionEntity(
                                channelId = channelId,
                                name = title.ifBlank { channelId },
                                url = url,
                                avatarUrl = "",
                                subscribedAtMs = now - i,
                            )
                        )
                    }
                }
            }

            if (subs.isNotEmpty()) {
                db.subscriptionDao().upsertAll(subs)
            }
            ImportSummary(subscriptionsImported = subs.size, historyImported = 0, playlistsImported = 0)
        }
    }

    private fun parseCsvRow(line: String): List<String> {
        val result = mutableListOf<String>()
        val current = StringBuilder()
        var inQuotes = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                c == '"' && inQuotes && i + 1 < line.length && line[i + 1] == '"' -> {
                    current.append('"')
                    i++
                }
                c == '"' -> inQuotes = !inQuotes
                c == ',' && !inQuotes -> {
                    result.add(current.toString())
                    current.clear()
                }
                else -> current.append(c)
            }
            i++
        }
        result.add(current.toString())
        return result
    }
}
