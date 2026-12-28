package app.personal.obsipipe.data.download

import android.content.Context
import android.os.Environment
import app.personal.obsipipe.data.local.DownloadDao
import app.personal.obsipipe.data.local.DownloadEntity
import app.personal.obsipipe.data.model.StreamOption
import app.personal.obsipipe.data.model.VideoItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.obsipipe_core.DownloadStatus
import uniffi.obsipipe_core.DownloaderEngine
import java.io.File
import java.util.UUID

class DownloadController(
    private val context: Context,
    private val downloadDao: DownloadDao,
    private val engine: DownloaderEngine,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var pollingJob: Job? = null

    val downloads: Flow<List<DownloadEntity>> = downloadDao.observeAll()

    fun enqueueDownload(
        video: VideoItem,
        stream: StreamOption,
        threads: Int,
    ): Result<String> = runCatching {
        val taskId = UUID.randomUUID().toString()
        val dir = outputDirectory(stream.isAudioOnly)
        val safeName = sanitizeFilename(video.title).ifBlank { video.id }
        val ext = stream.extension.lowercase().ifBlank { if (stream.isAudioOnly) "m4a" else "mp4" }
        val file = File(dir, "$safeName.$ext")

        engine.startDownload(
            taskId = taskId,
            url = stream.url,
            outputPath = file.absolutePath,
            threads = threads.coerceIn(1, 8).toUInt(),
        )

        scope.launch {
            downloadDao.upsert(
                DownloadEntity(
                    taskId = taskId,
                    videoId = video.id,
                    title = video.title,
                    channelName = video.channelName,
                    thumbnailUrl = video.thumbnailUrl,
                    formatLabel = stream.formatLabel,
                    isAudioOnly = stream.isAudioOnly,
                    outputPath = file.absolutePath,
                    status = DownloadStatus.QUEUED.name,
                    downloadedBytes = 0L,
                    totalBytes = 0L,
                    speedBytesPerSec = 0L,
                    errorMessage = null,
                    createdAtMs = System.currentTimeMillis(),
                )
            )
            ensurePolling()
        }

        taskId
    }

    fun cancel(taskId: String) {
        runCatching { engine.cancelDownload(taskId) }
        ensurePolling()
    }

    fun remove(entity: DownloadEntity) {
        runCatching { engine.cancelDownload(entity.taskId) }
        scope.launch {
            runCatching { File(entity.outputPath).delete() }
            downloadDao.deleteById(entity.taskId)
        }
    }

    private fun ensurePolling() {
        if (pollingJob?.isActive == true) return
        pollingJob = scope.launch {
            while (isActive) {
                val snapshots = engine.listProgress()
                var anyActive = false
                for (snap in snapshots) {
                    if (snap.status == DownloadStatus.QUEUED || snap.status == DownloadStatus.DOWNLOADING) {
                        anyActive = true
                    }
                    downloadDao.updateProgress(
                        taskId = snap.taskId,
                        status = snap.status.name,
                        downloadedBytes = snap.downloadedBytes.toLong(),
                        totalBytes = snap.totalBytes.toLong(),
                        speedBytesPerSec = snap.speedBytesPerSec.toLong(),
                        errorMessage = snap.errorMessage,
                    )
                }
                if (!anyActive) {
                    engine.clearFinished()
                    break
                }
                delay(500)
            }
        }
    }

    private fun outputDirectory(audioOnly: Boolean): File {
        val base = context.getExternalFilesDir(
            if (audioOnly) Environment.DIRECTORY_MUSIC else Environment.DIRECTORY_MOVIES
        ) ?: File(context.filesDir, if (audioOnly) "Music" else "Movies")
        val target = File(base, "ObsiPipe")
        if (!target.exists()) target.mkdirs()
        return target
    }

    private fun sanitizeFilename(raw: String): String = raw
        .replace(Regex("[\\\\/:*?\"<>|]"), "_")
        .trim()
        .take(72)
}
