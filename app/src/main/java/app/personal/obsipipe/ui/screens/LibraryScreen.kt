package app.personal.obsipipe.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.personal.obsipipe.data.local.DownloadEntity
import app.personal.obsipipe.data.local.LocalPlaylistEntity
import app.personal.obsipipe.data.local.WatchHistoryEntity
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.ui.components.CompactVideoRow
import app.personal.obsipipe.ui.components.EmptyStateView
import app.personal.obsipipe.ui.components.formatBytes

@Composable
fun LibraryScreen(
    history: List<WatchHistoryEntity>,
    playlists: List<LocalPlaylistEntity>,
    downloads: List<DownloadEntity>,
    onVideoClick: (VideoItem) -> Unit,
    onOpenPlaylist: (LocalPlaylistEntity) -> Unit,
    onCreatePlaylist: (String) -> Unit,
    onDeletePlaylist: (Long) -> Unit,
    onCancelDownload: (String) -> Unit,
    onRemoveDownload: (DownloadEntity) -> Unit,
    bottomPadding: PaddingValues,
) {
    var selectedTab by remember { mutableIntStateOf(0) }
    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistName by remember { mutableStateOf("") }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Koleksi",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            if (selectedTab == 1) {
                IconButton(onClick = { showNewPlaylistDialog = true }) {
                    Icon(Icons.Outlined.Add, contentDescription = "Buat playlist baru")
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            listOf("Riwayat", "Playlist", "Unduhan").forEachIndexed { idx, label ->
                FilterChip(
                    selected = selectedTab == idx,
                    onClick = { selectedTab = idx },
                    label = { Text(label) },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }

        when (selectedTab) {
            0 -> {
                if (history.isEmpty()) {
                    EmptyStateView(
                        title = "Belum ada riwayat",
                        subtitle = "Video yang kamu tonton akan tercatat lokal di perangkat ini.",
                        icon = Icons.Outlined.History,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            top = 4.dp,
                            bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                        ),
                    ) {
                        items(history, key = { it.videoId }) { h ->
                            CompactVideoRow(
                                video = VideoItem(
                                    id = h.videoId,
                                    url = h.url,
                                    title = h.title,
                                    channelName = h.channelName,
                                    channelId = h.channelId,
                                    channelUrl = h.channelUrl,
                                    thumbnailUrl = h.thumbnailUrl,
                                    durationSeconds = h.durationSeconds,
                                ),
                                onClick = {
                                    onVideoClick(
                                        VideoItem(
                                            id = h.videoId,
                                            url = h.url,
                                            title = h.title,
                                            channelName = h.channelName,
                                            channelId = h.channelId,
                                            channelUrl = h.channelUrl,
                                            thumbnailUrl = h.thumbnailUrl,
                                            durationSeconds = h.durationSeconds,
                                        )
                                    )
                                },
                            )
                        }
                    }
                }
            }

            1 -> {
                if (playlists.isEmpty()) {
                    EmptyStateView(
                        title = "Belum ada playlist lokal",
                        subtitle = "Buat playlist untuk menyimpan video atau audio favorit.",
                        icon = Icons.Outlined.PlaylistPlay,
                        actionLabel = "Buat playlist",
                        onAction = { showNewPlaylistDialog = true },
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            horizontal = 16.dp,
                            vertical = 8.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(playlists, key = { it.id }) { pl ->
                            Surface(
                                onClick = { onOpenPlaylist(pl) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 14.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.PlaylistPlay,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(horizontal = 12.dp),
                                    ) {
                                        Text(
                                            text = pl.name,
                                            style = MaterialTheme.typography.titleMedium,
                                            color = MaterialTheme.colorScheme.onBackground,
                                        )
                                        Text(
                                            text = "Playlist lokal",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    IconButton(onClick = { onDeletePlaylist(pl.id) }) {
                                        Icon(
                                            imageVector = Icons.Outlined.DeleteOutline,
                                            contentDescription = "Hapus playlist",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                            }
                        }
                        item { Spacer(Modifier.height(bottomPadding.calculateBottomPadding())) }
                    }
                }
            }

            2 -> {
                if (downloads.isEmpty()) {
                    EmptyStateView(
                        title = "Belum ada unduhan",
                        subtitle = "Gunakan tombol Unduh pada pemutar video untuk menyimpan offline.",
                        icon = Icons.Outlined.Download,
                    )
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            horizontal = 16.dp,
                            vertical = 8.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        items(downloads, key = { it.taskId }) { dl ->
                            DownloadRow(
                                entity = dl,
                                onCancel = { onCancelDownload(dl.taskId) },
                                onRemove = { onRemoveDownload(dl) },
                            )
                        }
                        item { Spacer(Modifier.height(bottomPadding.calculateBottomPadding())) }
                    }
                }
            }
        }
    }

    if (showNewPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { showNewPlaylistDialog = false },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Playlist lokal baru") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it },
                    placeholder = { Text("Nama playlist") },
                    singleLine = true,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onCreatePlaylist(newPlaylistName)
                        newPlaylistName = ""
                        showNewPlaylistDialog = false
                    },
                ) {
                    Text("Simpan")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewPlaylistDialog = false }) {
                    Text("Batal")
                }
            },
        )
    }
}

@Composable
private fun DownloadRow(
    entity: DownloadEntity,
    onCancel: () -> Unit,
    onRemove: () -> Unit,
) {
    val active = entity.status == "QUEUED" || entity.status == "DOWNLOADING"
    val progress = if (entity.totalBytes > 0L) {
        (entity.downloadedBytes.toFloat() / entity.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = entity.title,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = buildString {
                            append(entity.formatLabel)
                            append(" · ")
                            append(
                                when (entity.status) {
                                    "COMPLETED" -> "Selesai (${formatBytes(entity.downloadedBytes)})"
                                    "FAILED" -> entity.errorMessage ?: "Gagal"
                                    "CANCELLED" -> "Dibatalkan"
                                    else -> {
                                        val spd = if (entity.speedBytesPerSec > 0) {
                                            " · ${formatBytes(entity.speedBytesPerSec)}/d"
                                        } else ""
                                        "${formatBytes(entity.downloadedBytes)} / ${formatBytes(entity.totalBytes)}$spd"
                                    }
                                }
                            )
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (entity.status == "FAILED") {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }

                IconButton(onClick = if (active) onCancel else onRemove) {
                    Icon(
                        imageVector = if (active) Icons.Outlined.Close else Icons.Outlined.DeleteOutline,
                        contentDescription = if (active) "Batalkan unduhan" else "Hapus file",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (active) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp),
                    color = MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                )
            }
        }
    }
}
