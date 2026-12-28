package app.personal.obsipipe.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Subscriptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.personal.obsipipe.data.local.SubscriptionEntity
import app.personal.obsipipe.data.model.UiState
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.ui.components.ChannelInitialAvatar
import app.personal.obsipipe.ui.components.EmptyStateView
import app.personal.obsipipe.ui.components.ErrorStateView
import app.personal.obsipipe.ui.components.VideoCard
import app.personal.obsipipe.ui.components.VideoFeedShimmer

@Composable
fun SubscriptionsScreen(
    subscriptions: List<SubscriptionEntity>,
    feedState: UiState<List<VideoItem>>,
    onLoadFeed: () -> Unit,
    onOpenSearch: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    bottomPadding: PaddingValues,
) {
    LaunchedEffect(subscriptions.size) {
        if (subscriptions.isNotEmpty() && feedState is UiState.Empty) {
            onLoadFeed()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Langganan",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onLoadFeed) {
                Icon(
                    imageVector = Icons.Outlined.Refresh,
                    contentDescription = "Muat ulang unggahan",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        if (subscriptions.isNotEmpty()) {
            LazyRow(
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(subscriptions, key = { it.channelId }) { sub ->
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.width(64.dp),
                    ) {
                        ChannelInitialAvatar(name = sub.name)
                        Text(
                            text = sub.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                        )
                    }
                }
            }
        }

        when (feedState) {
            is UiState.Loading -> VideoFeedShimmer(count = 3, modifier = Modifier.padding(top = 8.dp))
            is UiState.Empty -> EmptyStateView(
                title = "Belum ada langganan lokal",
                subtitle = feedState.message,
                icon = Icons.Outlined.Subscriptions,
                actionLabel = "Cari channel",
                onAction = onOpenSearch,
            )
            is UiState.Error -> ErrorStateView(
                message = feedState.message,
                onRetry = onLoadFeed,
            )
            is UiState.Success -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                    ),
                ) {
                    items(feedState.data, key = { "sub_${it.id}" }) { video ->
                        VideoCard(
                            video = video,
                            onClick = { onVideoClick(video) },
                        )
                    }
                }
            }
        }
    }
}
