package app.personal.obsipipe.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.personal.obsipipe.data.extractor.OkHttpDownloader
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.io.InputStream
import kotlin.math.min

/**
 * Splits `googlevideo.com/videoplayback` requests into ~2 MiB HTTP Range chunks
 * to reduce YouTube's single-connection non-ranged throttling during playback.
 * Delegates manifests (.m3u8/.mpd) and non-YouTube URLs straight to OkHttpDataSource.
 */
@UnstableApi
class YoutubeChunkingDataSource(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
) : BaseDataSource(/* isNetwork = */ true) {

    private val fallbackDelegate = OkHttpDataSource.Factory(client)
        .setUserAgent(userAgent)
        .createDataSource()

    private var usingDelegate = false
    private var currentUri: Uri? = null
    private var currentDataSpec: DataSpec? = null
    private var currentResponse: Response? = null
    private var currentStream: InputStream? = null

    private var readPosition = 0L
    private var totalBytesRemaining = C.LENGTH_UNSET.toLong()
    private var chunkBytesRemaining = 0L
    private var opened = false

    override fun open(dataSpec: DataSpec): Long {
        currentUri = dataSpec.uri
        currentDataSpec = dataSpec

        if (!shouldChunk(dataSpec)) {
            usingDelegate = true
            opened = true
            return fallbackDelegate.open(dataSpec)
        }

        usingDelegate = false
        readPosition = dataSpec.position
        totalBytesRemaining = dataSpec.length
        chunkBytesRemaining = 0L

        transferInitializing(dataSpec)
        val totalLength = openNextChunk(isFirst = true)
        opened = true
        transferStarted(dataSpec)
        return totalLength
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        if (usingDelegate) {
            return fallbackDelegate.read(buffer, offset, length)
        }
        if (totalBytesRemaining == 0L) {
            return C.RESULT_END_OF_INPUT
        }

        if (chunkBytesRemaining == 0L) {
            closeCurrentResponse()
            val openedMore = openNextChunk(isFirst = false)
            if (openedMore == 0L || chunkBytesRemaining == 0L) {
                return C.RESULT_END_OF_INPUT
            }
        }

        val toRead = if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) {
            min(length.toLong(), min(chunkBytesRemaining, totalBytesRemaining)).toInt()
        } else {
            min(length.toLong(), chunkBytesRemaining).toInt()
        }

        val stream = currentStream ?: return C.RESULT_END_OF_INPUT
        val read = stream.read(buffer, offset, toRead)
        if (read == -1) {
            // Unexpected EOF before chunk end: try next chunk once if bytes still expected.
            if (totalBytesRemaining > 0L && chunkBytesRemaining > 0L) {
                closeCurrentResponse()
                val next = openNextChunk(isFirst = false)
                if (next == 0L || chunkBytesRemaining == 0L) return C.RESULT_END_OF_INPUT
                return read(buffer, offset, length)
            }
            return C.RESULT_END_OF_INPUT
        }

        readPosition += read
        chunkBytesRemaining -= read
        if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) {
            totalBytesRemaining -= read
        }
        bytesTransferred(read)
        return read
    }

    override fun getUri(): Uri? = if (usingDelegate) fallbackDelegate.uri else currentUri

    override fun close() {
        if (usingDelegate) {
            if (opened) {
                opened = false
                fallbackDelegate.close()
            }
            usingDelegate = false
            return
        }
        closeCurrentResponse()
        currentUri = null
        currentDataSpec = null
        if (opened) {
            opened = false
            transferEnded()
        }
    }

    private fun openNextChunk(isFirst: Boolean): Long {
        val spec = currentDataSpec ?: throw IOException("DataSpec is null")
        val uriString = spec.uri.toString()

        val requestedChunk = if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) {
            min(chunkSizeBytes, totalBytesRemaining)
        } else {
            chunkSizeBytes
        }
        if (requestedChunk <= 0L) return 0L

        val rangeEnd = readPosition + requestedChunk - 1L
        val request = Request.Builder()
            .url(uriString)
            .header("User-Agent", userAgent)
            .header("Range", "bytes=$readPosition-$rangeEnd")
            .header("Accept-Encoding", "identity")
            .build()

        val response = client.newCall(request).execute()
        if (!response.isSuccessful && response.code != 206 && response.code != 200) {
            response.close()
            throw IOException("HTTP ${response.code} for ranged chunk at $readPosition")
        }

        currentResponse = response
        currentStream = response.body.byteStream()

        val contentLength = response.header("Content-Length")?.toLongOrNull() ?: C.LENGTH_UNSET.toLong()
        val contentRangeTotal = parseTotalLengthFromContentRange(response.header("Content-Range"))

        chunkBytesRemaining = when {
            contentLength >= 0L -> contentLength
            else -> requestedChunk
        }

        if (isFirst) {
            if (spec.length != C.LENGTH_UNSET.toLong()) {
                totalBytesRemaining = spec.length
                return spec.length
            }
            if (contentRangeTotal != C.LENGTH_UNSET.toLong()) {
                val remaining = (contentRangeTotal - readPosition).coerceAtLeast(0L)
                totalBytesRemaining = remaining
                return remaining
            }
            if (response.code == 200 && contentLength >= 0L) {
                totalBytesRemaining = contentLength
                return contentLength
            }
            totalBytesRemaining = C.LENGTH_UNSET.toLong()
            return C.LENGTH_UNSET.toLong()
        }

        return if (totalBytesRemaining != C.LENGTH_UNSET.toLong()) totalBytesRemaining else chunkBytesRemaining
    }

    private fun closeCurrentResponse() {
        runCatching { currentStream?.close() }
        runCatching { currentResponse?.close() }
        currentStream = null
        currentResponse = null
    }

    private fun shouldChunk(dataSpec: DataSpec): Boolean {
        val host = dataSpec.uri.host?.lowercase().orEmpty()
        val path = dataSpec.uri.path?.lowercase().orEmpty()
        val isGoogleVideo = host.contains("googlevideo.com") && path.contains("videoplayback")
        val isManifest = path.endsWith(".m3u8") || path.endsWith(".mpd") || path.contains("/manifest/")
        return isGoogleVideo && !isManifest && dataSpec.httpMethod == DataSpec.HTTP_METHOD_GET
    }

    private fun parseTotalLengthFromContentRange(header: String?): Long {
        if (header.isNullOrBlank()) return C.LENGTH_UNSET.toLong()
        val slash = header.lastIndexOf('/')
        if (slash == -1 || slash == header.lastIndex) return C.LENGTH_UNSET.toLong()
        val totalPart = header.substring(slash + 1).trim()
        if (totalPart == "*") return C.LENGTH_UNSET.toLong()
        return totalPart.toLongOrNull() ?: C.LENGTH_UNSET.toLong()
    }

    class Factory(
        private val client: OkHttpClient = OkHttpDownloader.sharedClient(),
        private val userAgent: String = OkHttpDownloader.USER_AGENT,
        private val chunkSizeBytes: Long = DEFAULT_CHUNK_SIZE_BYTES,
    ) : DataSource.Factory {
        override fun createDataSource(): DataSource =
            YoutubeChunkingDataSource(client, userAgent, chunkSizeBytes)
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE_BYTES = 2L * 1024L * 1024L // 2 MiB
    }
}
