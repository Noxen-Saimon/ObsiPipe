package app.personal.obsipipe.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PlaylistPlay
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.personal.obsipipe.data.local.PlaylistItemEntity
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.ui.components.CompactVideoRow
import app.personal.obsipipe.ui.components.EmptyStateView

@Composable
fun PlaylistDetailScreen(
    playlistName: String,
    items: List<PlaylistItemEntity>,
    repeatEnabled: Boolean,
    onToggleRepeat: () -> Unit,
    onPlayAll: (List<VideoItem>, Int, Boolean) -> Unit,
    onRemoveItem: (String) -> Unit,
    onBack: () -> Unit,
    bottomPadding: PaddingValues,
) {
    val videoItems = items.map { item ->
        VideoItem(
            id = item.videoId,
            url = item.url,
            title = item.title,
            channelName = item.channelName,
            thumbnailUrl = item.thumbnailUrl,
            durationSeconds = item.durationSeconds,
        )
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Kembali")
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playlistName,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = "${items.size} video",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (items.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Button(
                    onClick = { onPlayAll(videoItems, 0, false) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Putar")
                }
                OutlinedButton(
                    onClick = { onPlayAll(videoItems, 0, true) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shuffle,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Acak")
                }
                FilterChip(
                    selected = repeatEnabled,
                    onClick = onToggleRepeat,
                    label = {
                        Icon(
                            imageVector = Icons.Rounded.Repeat,
                            contentDescription = "Ulangi playlist",
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }

        if (items.isEmpty()) {
            EmptyStateView(
                title = "Playlist masih kosong",
                subtitle = "Buka video lalu tekan Simpan untuk menambahkan ke playlist ini.",
                icon = Icons.Outlined.PlaylistPlay,
            )
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    top = 6.dp,
                    bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                ),
            ) {
                itemsIndexed(videoItems, key = { _, v -> v.id }) { idx, video ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CompactVideoRow(
                            video = video,
                            onClick = { onPlayAll(videoItems, idx, false) },
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(
                            onClick = { onRemoveItem(video.id) },
                            modifier = Modifier.padding(end = 6.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.DeleteOutline,
                                contentDescription = "Hapus dari playlist",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
        }
    }
}
