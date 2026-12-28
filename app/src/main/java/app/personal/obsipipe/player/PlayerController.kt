package app.personal.obsipipe.player

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.util.Log
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.personal.obsipipe.data.model.SkipSegmentUi
import app.personal.obsipipe.data.model.StreamDetails
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import uniffi.obsipipe_core.SkipSegment
import uniffi.obsipipe_core.nextSkipTargetMs

data class PlaybackUiState(
    val isConnected: Boolean = false,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val audioOnly: Boolean = false,
    val activeQualityLabel: String = "",
    val lastSkippedLabel: String? = null,
    val playerError: String? = null,
    val sleepTimerEndMs: Long? = null,
    val sleepAtEndOfVideo: Boolean = false,
)

class PlayerController(private val context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var controller: MediaController? = null
    private var tickerJob: Job? = null
    private var skipSegments: List<SkipSegmentUi> = emptyList()
    private var sponsorBlockEnabled: Boolean = true
    private var onProgressCallback: ((positionMs: Long, durationMs: Long) -> Unit)? = null
    private var onVideoEndedCallback: (() -> Unit)? = null
    private var lastSkipUuid: String? = null
    private var endHandledForCurrentMedia = false
    private var bufferingStartedAtMs: Long? = null

    private val _state = MutableStateFlow(PlaybackUiState())
    val state: StateFlow<PlaybackUiState> = _state.asStateFlow()

    val rawPlayer: Player?
        get() = controller

    fun connect(
        onProgress: (positionMs: Long, durationMs: Long) -> Unit,
        onVideoEnded: () -> Unit = {},
    ) {
        onProgressCallback = onProgress
        onVideoEndedCallback = onVideoEnded
        if (controller != null) return

        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener(
            {
                runCatching { future.get() }.onSuccess { mc ->
                    controller = mc
                    mc.addListener(playerListener)
                    _state.value = _state.value.copy(isConnected = true)
                    startTicker()
                }
            },
            ContextCompat.getMainExecutor(context),
        )
    }

    fun playStream(
        details: StreamDetails,
        preferredHeight: Int,
        audioOnly: Boolean,
        startPositionMs: Long = 0L,
    ) {
        val mc = controller ?: return
        val metadataExtras = Bundle()

        val targetUrl: String
        val qualityLabel: String

        if (audioOnly) {
            val audio = details.audioStreams.maxByOrNull { it.bitrate } ?: return
            targetUrl = audio.url
            qualityLabel = "Audio ${audio.qualityLabel}"
        } else {
            val adaptiveVideo = details.bestVideoOnlyForHeight(preferredHeight)
            val adaptiveAudio = details.bestAudioForAdaptive()
            val progressive = details.progressiveStreams
                .filter { it.height in 1..preferredHeight }
                .maxByOrNull { it.height }
                ?: details.progressiveStreams.maxByOrNull { it.height }

            when {
                // Prefer adaptive HLS manifest when available so bitrate adjusts smoothly without freezing.
                !details.hlsUrl.isNullOrBlank() -> {
                    targetUrl = details.hlsUrl
                    qualityLabel = "HLS"
                }
                // Prefer progressive when it already meets the preferred height (single connection).
                progressive != null && progressive.height >= preferredHeight -> {
                    targetUrl = progressive.url
                    qualityLabel = progressive.qualityLabel.ifBlank { "${progressive.height}p" }
                }
                // Merge adaptive video-only + audio stream via chunked 2 MiB Range DataSource.
                adaptiveVideo != null && adaptiveAudio != null -> {
                    targetUrl = adaptiveVideo.url
                    metadataExtras.putString(PlaybackService.EXTRA_AUDIO_URL, adaptiveAudio.url)
                    qualityLabel = adaptiveVideo.qualityLabel.ifBlank { "${adaptiveVideo.height}p" }
                }
                progressive != null -> {
                    targetUrl = progressive.url
                    qualityLabel = progressive.qualityLabel.ifBlank { "${progressive.height}p" }
                }
                !details.dashUrl.isNullOrBlank() -> {
                    targetUrl = details.dashUrl
                    qualityLabel = "DASH"
                }
                else -> {
                    val fallbackAudio = details.audioStreams.maxByOrNull { it.bitrate } ?: return
                    targetUrl = fallbackAudio.url
                    qualityLabel = "Audio ${fallbackAudio.qualityLabel}"
                }
            }
        }

        val effectiveAudioOnly = audioOnly || qualityLabel.startsWith("Audio ")
        val metadata = MediaMetadata.Builder()
            .setTitle(details.video.title)
            .setArtist(details.video.channelName)
            .setArtworkUri(details.video.thumbnailUrl.takeIf { it.isNotBlank() }?.let(Uri::parse))
            .setExtras(metadataExtras)
            .build()

        val mediaItem = MediaItem.Builder()
            .setMediaId(details.video.id)
            .setUri(targetUrl)
            .setMediaMetadata(metadata)
            .build()

        lastSkipUuid = null
        endHandledForCurrentMedia = false
        Log.d(TAG, "playStream id=${details.video.id} mode=$qualityLabel audioOnly=$effectiveAudioOnly")
        mc.setMediaItem(mediaItem, startPositionMs.coerceAtLeast(0L))
        mc.prepare()
        mc.play()

        _state.value = _state.value.copy(
            audioOnly = effectiveAudioOnly,
            activeQualityLabel = qualityLabel,
            playerError = null,
            lastSkippedLabel = null,
        )
    }

    fun switchQuality(
        url: String,
        label: String,
        audioOnly: Boolean,
        companionAudioUrl: String? = null,
    ) {
        val mc = controller ?: return
        val currentPos = mc.currentPosition.coerceAtLeast(0L)
        val currentMeta = mc.currentMediaItem?.mediaMetadata
        val mediaId = mc.currentMediaItem?.mediaId ?: ""
        val extras = Bundle().apply {
            if (!companionAudioUrl.isNullOrBlank()) {
                putString(PlaybackService.EXTRA_AUDIO_URL, companionAudioUrl)
            }
        }
        val mergedMeta = (currentMeta?.buildUpon() ?: MediaMetadata.Builder())
            .setExtras(extras)
            .build()
        val mediaItem = MediaItem.Builder()
            .setMediaId(mediaId)
            .setUri(url)
            .setMediaMetadata(mergedMeta)
            .build()

        mc.setMediaItem(mediaItem, currentPos)
        mc.prepare()
        mc.play()
        _state.value = _state.value.copy(
            audioOnly = audioOnly,
            activeQualityLabel = label,
            playerError = null,
        )
    }

    fun updateSkipSegments(segments: List<SkipSegmentUi>, enabled: Boolean) {
        skipSegments = segments
        sponsorBlockEnabled = enabled
    }

    fun togglePlayPause() {
        val mc = controller ?: return
        if (mc.isPlaying) mc.pause() else mc.play()
    }

    fun seekTo(positionMs: Long) {
        val mc = controller ?: return
        mc.seekTo(positionMs.coerceAtLeast(0L))
        _state.value = _state.value.copy(positionMs = positionMs.coerceAtLeast(0L))
    }

    fun seekBy(deltaMs: Long) {
        val mc = controller ?: return
        val next = (mc.currentPosition + deltaMs).coerceIn(0L, mc.duration.coerceAtLeast(0L))
        mc.seekTo(next)
        _state.value = _state.value.copy(positionMs = next)
    }

    fun setSpeed(speed: Float) {
        val mc = controller ?: return
        val clamped = speed.coerceIn(0.5f, 2.5f)
        mc.setPlaybackSpeed(clamped)
        _state.value = _state.value.copy(playbackSpeed = clamped)
    }

    fun setSleepTimerMinutes(minutes: Int?) {
        val endMs = minutes?.takeIf { it > 0 }?.let { System.currentTimeMillis() + it * 60_000L }
        _state.value = _state.value.copy(
            sleepTimerEndMs = endMs,
            sleepAtEndOfVideo = false,
        )
    }

    fun setSleepAtEndOfVideo() {
        _state.value = _state.value.copy(
            sleepTimerEndMs = null,
            sleepAtEndOfVideo = true,
        )
    }

    fun clearSleepTimer() {
        _state.value = _state.value.copy(
            sleepTimerEndMs = null,
            sleepAtEndOfVideo = false,
        )
    }

    fun stop() {
        controller?.stop()
        controller?.clearMediaItems()
    }

    fun release() {
        tickerJob?.cancel()
        controller?.removeListener(playerListener)
        controller?.release()
        controller = null
    }

    private fun startTicker() {
        tickerJob?.cancel()
        tickerJob = scope.launch {
            var tickCount = 0
            while (isActive) {
                val mc = controller
                if (mc != null && mc.playbackState != Player.STATE_IDLE) {
                    val pos = mc.currentPosition.coerceAtLeast(0L)
                    val dur = mc.duration.coerceAtLeast(0L)
                    _state.value = _state.value.copy(
                        positionMs = pos,
                        durationMs = dur,
                        isPlaying = mc.isPlaying,
                        isBuffering = mc.playbackState == Player.STATE_BUFFERING,
                    )

                    if (sponsorBlockEnabled && mc.isPlaying && skipSegments.isNotEmpty()) {
                        val rustSegs = skipSegments.map {
                            SkipSegment(it.startMs.toULong(), it.endMs.toULong(), it.category, it.uuid)
                        }
                        val hit = nextSkipTargetMs(rustSegs, pos.toULong())
                        if (hit != null && hit.uuid != lastSkipUuid) {
                            lastSkipUuid = hit.uuid
                            mc.seekTo(hit.endMs.toLong())
                            _state.value = _state.value.copy(
                                lastSkippedLabel = hit.category,
                                positionMs = hit.endMs.toLong(),
                            )
                        }
                    }

                    // Check sleep timer countdown inside the existing ticker loop (no extra wakeup).
                    val sleepEnd = _state.value.sleepTimerEndMs
                    if (sleepEnd != null && System.currentTimeMillis() >= sleepEnd) {
                        mc.pause()
                        _state.value = _state.value.copy(sleepTimerEndMs = null, isPlaying = false)
                    }

                    tickCount++
                    if (tickCount % 6 == 0 && dur > 0L) {
                        onProgressCallback?.invoke(pos, dur)
                    }
                }
                delay(350)
            }
        }
    }

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _state.value = _state.value.copy(isPlaying = isPlaying)
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            val now = System.currentTimeMillis()
            when (playbackState) {
                Player.STATE_BUFFERING -> {
                    if (bufferingStartedAtMs == null) {
                        bufferingStartedAtMs = now
                        Log.d(TAG, "STATE_BUFFERING at pos=${controller?.currentPosition ?: 0L}ms mode=${_state.value.activeQualityLabel}")
                    }
                }
                Player.STATE_READY -> {
                    bufferingStartedAtMs?.let { started ->
                        Log.d(TAG, "STATE_READY after ${now - started}ms buffer (pos=${controller?.currentPosition ?: 0L}ms)")
                        bufferingStartedAtMs = null
                    }
                }
                Player.STATE_IDLE -> bufferingStartedAtMs = null
            }
            _state.value = _state.value.copy(
                isBuffering = playbackState == Player.STATE_BUFFERING,
            )
            if (playbackState == Player.STATE_ENDED && !endHandledForCurrentMedia) {
                endHandledForCurrentMedia = true
                if (_state.value.sleepAtEndOfVideo) {
                    controller?.pause()
                    _state.value = _state.value.copy(
                        sleepAtEndOfVideo = false,
                        isPlaying = false,
                    )
                } else {
                    onVideoEndedCallback?.invoke()
                }
            }
        }

        override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
            bufferingStartedAtMs = null
            Log.e(TAG, "PlayerError code=${error.errorCodeName} msg=${error.localizedMessage}")
            _state.value = _state.value.copy(
                playerError = error.localizedMessage ?: "Gagal memutar stream",
                isPlaying = false,
            )
        }
    }

    companion object {
        private const val TAG = "ObsiPipeBuffer"
    }
}
