package app.personal.obsipipe.ui.screens

import android.app.PictureInPictureParams
import android.os.Build
import android.util.Rational
import android.view.LayoutInflater
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.PictureInPictureAlt
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.Player
import androidx.media3.ui.PlayerView
import app.personal.obsipipe.R
import app.personal.obsipipe.data.model.SkipSegmentUi
import app.personal.obsipipe.data.model.StreamDetails
import app.personal.obsipipe.data.model.StreamOption
import app.personal.obsipipe.data.model.UiState
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.data.sponsorblock.SponsorBlockClient
import app.personal.obsipipe.player.PlaybackUiState
import app.personal.obsipipe.ui.components.ChannelAvatar
import app.personal.obsipipe.ui.components.CompactVideoRow
import app.personal.obsipipe.ui.components.DownloadSheet
import app.personal.obsipipe.ui.components.ErrorStateView
import app.personal.obsipipe.ui.components.cleanHtmlDescription
import app.personal.obsipipe.ui.components.formatCompactCount
import app.personal.obsipipe.ui.components.formatDurationMs
import app.personal.obsipipe.ui.state.PlayQueueState
import app.personal.obsipipe.ui.theme.SponsorAmber
import kotlin.math.roundToInt

@Composable
fun PlayerScreen(
    video: VideoItem,
    detailsState: UiState<StreamDetails>?,
    playback: PlaybackUiState,
    playQueue: PlayQueueState,
    rawPlayer: Player?,
    skipSegments: List<SkipSegmentUi>,
    downloadThreads: Int,
    isFullscreen: Boolean,
    isInPipMode: Boolean,
    onToggleFullscreen: (Boolean) -> Unit,
    onCollapse: () -> Unit,
    onTogglePlay: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSeekBy: (Long) -> Unit,
    onPlayNext: () -> Unit,
    onSetSpeed: (Float) -> Unit,
    onSetSleepMinutes: (Int?) -> Unit,
    onSetSleepEndOfVideo: () -> Unit,
    onSwitchQuality: (String, String, Boolean, String?) -> Unit,
    onEnterPip: () -> Unit,
    onRetry: () -> Unit,
    onRelatedClick: (VideoItem) -> Unit,
    onDownloadSelected: (VideoItem, StreamOption) -> Unit,
    onSaveToPlaylist: (String, VideoItem) -> Unit,
) {
    val density = LocalDensity.current
    val minimizeThresholdPx = remember(density) { with(density) { 88.dp.toPx() } }

    var showControls by remember { mutableStateOf(true) }
    var showDownloadSheet by remember { mutableStateOf(false) }
    var showQualityDialog by remember { mutableStateOf(false) }
    var showSpeedDialog by remember { mutableStateOf(false) }
    var showSleepDialog by remember { mutableStateOf(false) }
    var showPlaylistDialog by remember { mutableStateOf(false) }
    var expandDescription by remember { mutableStateOf(false) }
    var playlistInput by remember { mutableStateOf("Tonton Nanti") }

    // Swipe-down minimize state (disabled near screen edges to avoid gesture navigation conflicts)
    var dragOffsetY by remember { mutableFloatStateOf(0f) }
    var isMinimizeDragging by remember { mutableStateOf(false) }

    val details = (detailsState as? UiState.Success)?.data
    val cleanDescription = remember(details?.description) {
        details?.description?.let(::cleanHtmlDescription).orEmpty()
    }

    val sleepActive = playback.sleepTimerEndMs != null || playback.sleepAtEndOfVideo
    val sleepLabel = when {
        playback.sleepAtEndOfVideo -> "Akhir video"
        playback.sleepTimerEndMs != null -> {
            val mins = ((playback.sleepTimerEndMs - System.currentTimeMillis()).coerceAtLeast(0L) / 60_000L) + 1L
            "${mins}m"
        }
        else -> "Timer"
    }

    val hideChrome = isFullscreen || isInPipMode

    Column(
        modifier = Modifier
            .fillMaxSize()
            .offset { IntOffset(0, dragOffsetY.roundToInt()) }
            .background(if (hideChrome) Color.Black else MaterialTheme.colorScheme.background)
            .then(if (!hideChrome) Modifier.statusBarsPadding() else Modifier),
    ) {
        // Video surface container with tap/double-tap and swipe-down to minimize.
        Box(
            modifier = Modifier
                .then(
                    if (hideChrome) {
                        Modifier.fillMaxSize()
                    } else {
                        Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                    }
                )
                .background(Color.Black)
                .pointerInput(isFullscreen, isInPipMode) {
                    if (isInPipMode) return@pointerInput
                    detectTapGestures(
                        onTap = { showControls = !showControls },
                        onDoubleTap = { offset ->
                            if (offset.x < size.width / 2f) {
                                onSeekBy(-10_000L)
                            } else {
                                onSeekBy(10_000L)
                            }
                        },
                    )
                }
                .pointerInput(isFullscreen, isInPipMode) {
                    if (isFullscreen || isInPipMode) return@pointerInput
                    detectVerticalDragGestures(
                        onDragStart = { startOffset ->
                            val fracX = if (size.width > 0) startOffset.x / size.width.toFloat() else 0.5f
                            // Ignore outer 10% edge zones so Android system gesture navigation stays clean.
                            isMinimizeDragging = fracX in 0.1f..0.9f
                        },
                        onDragEnd = {
                            if (isMinimizeDragging && dragOffsetY >= minimizeThresholdPx) {
                                onCollapse()
                            }
                            dragOffsetY = 0f
                            isMinimizeDragging = false
                        },
                        onDragCancel = {
                            dragOffsetY = 0f
                            isMinimizeDragging = false
                        },
                        onVerticalDrag = { _, dragAmount ->
                            if (isMinimizeDragging) {
                                dragOffsetY = (dragOffsetY + dragAmount).coerceIn(0f, minimizeThresholdPx * 2.4f)
                            }
                        },
                    )
                },
        ) {
            if (rawPlayer != null && !playback.audioOnly) {
                AndroidView(
                    factory = { ctx ->
                        (LayoutInflater.from(ctx).inflate(R.layout.player_texture_view, null, false) as PlayerView).apply {
                            player = rawPlayer
                        }
                    },
                    update = { view ->
                        if (view.player !== rawPlayer) {
                            view.player = rawPlayer
                        }
                    },
                    onRelease = { view ->
                        view.player = null
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            } else if (playback.audioOnly) {
                Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Headphones,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(38.dp),
                    )
                    Text(
                        text = "Mode audio latar aktif (hemat baterai)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (playback.isBuffering || detailsState is UiState.Loading) {
                CircularProgressIndicator(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .size(36.dp),
                    color = MaterialTheme.colorScheme.primary,
                    strokeWidth = 3.dp,
                )
            }

            if (showControls && !isInPipMode) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0x66000000)),
                ) {
                    IconButton(
                        onClick = {
                            if (isFullscreen) onToggleFullscreen(false) else onCollapse()
                        },
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = if (isFullscreen) "Keluar layar penuh" else "Kecilkan pemutar",
                            tint = Color.White,
                        )
                    }

                    Row(
                        modifier = Modifier.align(Alignment.Center),
                        horizontalArrangement = Arrangement.spacedBy(20.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { onSeekBy(-10_000L) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay10,
                                contentDescription = "Mundur 10 detik",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        IconButton(
                            onClick = onTogglePlay,
                            modifier = Modifier.size(56.dp),
                        ) {
                            Icon(
                                imageVector = if (playback.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (playback.isPlaying) "Jeda" else "Putar",
                                tint = Color.White,
                                modifier = Modifier.size(42.dp),
                            )
                        }
                        IconButton(
                            onClick = { onSeekBy(10_000L) },
                            modifier = Modifier.size(48.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Forward10,
                                contentDescription = "Maju 10 detik",
                                tint = Color.White,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                        if (playQueue.items.isNotEmpty()) {
                            IconButton(
                                onClick = onPlayNext,
                                modifier = Modifier.size(48.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Video berikutnya",
                                    tint = Color.White,
                                    modifier = Modifier.size(32.dp),
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .fillMaxWidth()
                            .padding(start = 12.dp, end = 4.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "${formatDurationMs(playback.positionMs)} / ${formatDurationMs(playback.durationMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                            )
                            if (playback.lastSkippedLabel != null) {
                                Text(
                                    text = "Melewati ${SponsorBlockClient.categoryLabel(playback.lastSkippedLabel)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = SponsorAmber,
                                )
                            }
                        }
                        IconButton(
                            onClick = { onToggleFullscreen(!isFullscreen) },
                            modifier = Modifier.size(44.dp),
                        ) {
                            Icon(
                                imageVector = if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                contentDescription = if (isFullscreen) "Mode biasa" else "Layar penuh",
                                tint = Color.White,
                            )
                        }
                    }
                }
            }
        }

        if (hideChrome) {
            return@Column
        }

        // Scrub bar with SponsorBlock amber segment markers
        Column(modifier = Modifier.padding(horizontal = 14.dp)) {
            val dur = playback.durationMs.coerceAtLeast(1L)
            val progress = (playback.positionMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(28.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .padding(horizontal = 8.dp),
                ) {
                    drawRect(
                        color = Color(0xFF283040),
                        size = size,
                    )
                    for (seg in skipSegments) {
                        val startFrac = (seg.startMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        val endFrac = (seg.endMs.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        if (endFrac > startFrac) {
                            drawRect(
                                color = SponsorAmber,
                                topLeft = Offset(startFrac * size.width, 0f),
                                size = Size((endFrac - startFrac) * size.width, size.height),
                            )
                        }
                    }
                }
                Slider(
                    value = progress,
                    onValueChange = { frac -> onSeekTo((frac * dur).toLong()) },
                    colors = SliderDefaults.colors(
                        thumbColor = MaterialTheme.colorScheme.primary,
                        activeTrackColor = MaterialTheme.colorScheme.primary,
                        inactiveTrackColor = Color.Transparent,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        if (detailsState is UiState.Error) {
            ErrorStateView(
                message = detailsState.message,
                onRetry = onRetry,
            )
            return
        }

        if (playback.playerError != null) {
            ErrorStateView(
                message = playback.playerError,
                onRetry = onRetry,
            )
            return
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 32.dp),
        ) {
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (!playQueue.playlistName.isNullOrBlank()) {
                        Text(
                            text = "Playlist: ${playQueue.playlistName} (${playQueue.currentIndex + 1}/${playQueue.items.size})",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Text(
                        text = details?.video?.title ?: video.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground,
                    )

                    val meta = buildList {
                        val vc = details?.viewCount ?: video.viewCount
                        if (vc >= 0L) add("${formatCompactCount(vc)} ditonton")
                        val likes = details?.likeCount ?: -1L
                        if (likes >= 0L) add("${formatCompactCount(likes)} suka")
                        if (skipSegments.isNotEmpty()) add("${skipSegments.size} segmen SponsorBlock")
                    }
                    if (meta.isNotEmpty()) {
                        Text(
                            text = meta.joinToString(" · "),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.padding(top = 4.dp),
                    ) {
                        ChannelAvatar(
                            name = details?.video?.channelName ?: video.channelName,
                            avatarUrl = details?.video?.channelAvatarUrl ?: video.channelAvatarUrl,
                            size = 38.dp,
                        )
                        Text(
                            text = details?.video?.channelName ?: video.channelName,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }

                    // Ergonomic two-row action controls (zero horizontal clipping)
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PlayerPrimaryAction(
                                icon = Icons.Outlined.Headphones,
                                label = if (playback.audioOnly) "Video" else "Audio",
                                active = playback.audioOnly,
                                onClick = {
                                    if (details != null) {
                                        val nextAudio = !playback.audioOnly
                                        if (nextAudio) {
                                            val audio = details.audioStreams.maxByOrNull { it.bitrate }
                                            if (audio != null) {
                                                onSwitchQuality(
                                                    audio.url,
                                                    "Audio ${audio.qualityLabel}",
                                                    true,
                                                    null,
                                                )
                                            }
                                        } else {
                                            val prog = details.progressiveStreams.maxByOrNull { it.height }
                                            val adaptVid = details.bestVideoOnlyForHeight(720)
                                            val adaptAud = details.bestAudioForAdaptive()
                                            when {
                                                adaptVid != null && adaptAud != null -> onSwitchQuality(
                                                    adaptVid.url,
                                                    adaptVid.qualityLabel,
                                                    false,
                                                    adaptAud.url,
                                                )
                                                prog != null -> onSwitchQuality(
                                                    prog.url,
                                                    prog.qualityLabel,
                                                    false,
                                                    null,
                                                )
                                            }
                                        }
                                    }
                                },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerPrimaryAction(
                                icon = Icons.Outlined.PictureInPictureAlt,
                                label = "PiP",
                                onClick = onEnterPip,
                                modifier = Modifier.weight(1f),
                            )
                            PlayerPrimaryAction(
                                icon = Icons.Outlined.Download,
                                label = "Unduh",
                                onClick = { if (details != null) showDownloadSheet = true },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerPrimaryAction(
                                icon = Icons.Outlined.BookmarkBorder,
                                label = "Simpan",
                                onClick = { showPlaylistDialog = true },
                                modifier = Modifier.weight(1f),
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            PlayerActionChip(
                                icon = Icons.Outlined.Tune,
                                label = playback.activeQualityLabel.ifBlank { "Kualitas" },
                                onClick = { if (details != null) showQualityDialog = true },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerActionChip(
                                icon = Icons.Outlined.Speed,
                                label = "${playback.playbackSpeed}x",
                                onClick = { showSpeedDialog = true },
                                modifier = Modifier.weight(1f),
                            )
                            PlayerActionChip(
                                icon = Icons.Outlined.Bedtime,
                                label = sleepLabel,
                                active = sleepActive,
                                onClick = { showSleepDialog = true },
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }

                    if (cleanDescription.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 6.dp)
                                .clickable { expandDescription = !expandDescription },
                        ) {
                            Text(
                                text = cleanDescription,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (expandDescription) Int.MAX_VALUE else 3,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(12.dp),
                            )
                        }
                    }
                }
            }

            if (details != null && details.relatedVideos.isNotEmpty()) {
                item {
                    HorizontalDivider(
                        color = MaterialTheme.colorScheme.outline,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                    Text(
                        text = "Berikutnya",
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
                items(details.relatedVideos, key = { "rel_${it.id}" }) { rel ->
                    CompactVideoRow(
                        video = rel,
                        onClick = { onRelatedClick(rel) },
                    )
                }
            }
        }
    }

    if (showDownloadSheet && details != null) {
        DownloadSheet(
            details = details,
            threads = downloadThreads,
            onSelectStream = { option ->
                showDownloadSheet = false
                onDownloadSelected(details.video, option)
            },
            onDismiss = { showDownloadSheet = false },
        )
    }

    if (showQualityDialog && details != null) {
        AlertDialog(
            onDismissRequest = { showQualityDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Pilih kualitas stream") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    val bestAudio = details.bestAudioForAdaptive()
                    details.videoOnlyStreams
                        .distinctBy { it.height }
                        .take(5)
                        .forEach { opt ->
                            TextButton(
                                onClick = {
                                    onSwitchQuality(opt.url, opt.qualityLabel, false, bestAudio?.url)
                                    showQualityDialog = false
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(opt.formatLabel, modifier = Modifier.weight(1f))
                            }
                        }
                    details.progressiveStreams.forEach { opt ->
                        TextButton(
                            onClick = {
                                onSwitchQuality(opt.url, opt.qualityLabel, false, null)
                                showQualityDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("${opt.formatLabel} (kompak)", modifier = Modifier.weight(1f))
                        }
                    }
                    details.audioStreams.take(2).forEach { opt ->
                        TextButton(
                            onClick = {
                                onSwitchQuality(opt.url, "Audio ${opt.qualityLabel}", true, null)
                                showQualityDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Audio ${opt.formatLabel}", modifier = Modifier.weight(1f))
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showQualityDialog = false }) { Text("Tutup") }
            },
        )
    }

    if (showSpeedDialog) {
        AlertDialog(
            onDismissRequest = { showSpeedDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Kecepatan putar") },
            text = {
                Column {
                    listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f).forEach { spd ->
                        TextButton(
                            onClick = {
                                onSetSpeed(spd)
                                showSpeedDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "${spd}x",
                                color = if (spd == playback.playbackSpeed) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onBackground
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSpeedDialog = false }) { Text("Tutup") }
            },
        )
    }

    if (showSleepDialog) {
        AlertDialog(
            onDismissRequest = { showSleepDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Sleep timer") },
            text = {
                Column {
                    listOf(15, 30, 45, 60).forEach { min ->
                        TextButton(
                            onClick = {
                                onSetSleepMinutes(min)
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("$min menit", modifier = Modifier.weight(1f))
                        }
                    }
                    TextButton(
                        onClick = {
                            onSetSleepEndOfVideo()
                            showSleepDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Akhir video ini",
                            color = if (playback.sleepAtEndOfVideo) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onBackground
                            },
                            modifier = Modifier.weight(1f),
                        )
                    }
                    if (sleepActive) {
                        TextButton(
                            onClick = {
                                onSetSleepMinutes(null)
                                showSleepDialog = false
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = "Matikan timer",
                                color = MaterialTheme.colorScheme.error,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showSleepDialog = false }) { Text("Tutup") }
            },
        )
    }

    if (showPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showPlaylistDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Simpan ke playlist lokal") },
            text = {
                OutlinedTextField(
                    value = playlistInput,
                    onValueChange = { playlistInput = it },
                    label = { Text("Nama playlist") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onSaveToPlaylist(playlistInput, details?.video ?: video)
                        showPlaylistDialog = false
                    },
                ) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showPlaylistDialog = false }) { Text("Batal") }
            },
        )
    }
}

@Composable
private fun PlayerPrimaryAction(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(12.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 10.dp, horizontal = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun PlayerActionChip(
    icon: ImageVector,
    label: String,
    active: Boolean = false,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (active) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surface
        },
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                modifier = Modifier.size(16.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onBackground
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

fun buildPipParams(): PictureInPictureParams {
    val builder = PictureInPictureParams.Builder()
        .setAspectRatio(Rational(16, 9))
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        builder.setAutoEnterEnabled(false)
    }
    return builder.build()
}
