package app.personal.obsipipe.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.personal.obsipipe.data.local.SearchHistoryEntity
import app.personal.obsipipe.data.model.ChannelItem
import app.personal.obsipipe.data.model.SearchFilter
import app.personal.obsipipe.data.model.UiState
import app.personal.obsipipe.data.model.VideoItem
import app.personal.obsipipe.ui.components.ChannelAvatar
import app.personal.obsipipe.ui.components.EmptyStateView
import app.personal.obsipipe.ui.components.ErrorStateView
import app.personal.obsipipe.ui.components.VideoCard
import app.personal.obsipipe.ui.components.VideoFeedShimmer
import app.personal.obsipipe.ui.components.formatCompactCount
import app.personal.obsipipe.ui.state.SearchResults

@Composable
fun SearchScreen(
    query: String,
    filter: SearchFilter,
    searchState: UiState<SearchResults>,
    history: List<SearchHistoryEntity>,
    subscribedIds: Set<String>,
    onQueryChange: (String) -> Unit,
    onFilterChange: (SearchFilter) -> Unit,
    onSubmitSearch: (String) -> Unit,
    onDeleteHistory: (String) -> Unit,
    onBack: () -> Unit,
    onVideoClick: (VideoItem) -> Unit,
    onToggleSubscribe: (ChannelItem) -> Unit,
    bottomPadding: PaddingValues,
) {
    val keyboardController = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current

    val submitAndHideKeyboard: (String) -> Unit = { targetQuery ->
        keyboardController?.hide()
        focusManager.clearFocus()
        onSubmitSearch(targetQuery)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = {
                keyboardController?.hide()
                onBack()
            }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Kembali",
                )
            }
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                placeholder = { Text("Cari video, lagu, atau channel") },
                singleLine = true,
                shape = RoundedCornerShape(12.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submitAndHideKeyboard(query) }),
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { onQueryChange("") }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Hapus teks")
                        }
                    } else {
                        IconButton(onClick = { submitAndHideKeyboard(query) }) {
                            Icon(Icons.Outlined.Search, contentDescription = "Cari")
                        }
                    }
                },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surface,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surface,
                    focusedBorderColor = MaterialTheme.colorScheme.primary,
                    unfocusedBorderColor = MaterialTheme.colorScheme.outline,
                ),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            SearchFilter.entries.forEach { entry ->
                FilterChip(
                    selected = filter == entry,
                    onClick = {
                        keyboardController?.hide()
                        focusManager.clearFocus()
                        onFilterChange(entry)
                    },
                    label = { Text(entry.label) },
                    shape = RoundedCornerShape(10.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.primary,
                    ),
                )
            }
        }

        if (query.isBlank() && history.isNotEmpty()) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = bottomPadding.calculateBottomPadding() + 16.dp),
            ) {
                items(history, key = { it.query }, contentType = { "history" }) { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { submitAndHideKeyboard(item.query) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp),
                        )
                        Spacer(Modifier.width(14.dp))
                        Text(
                            text = item.query,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = { onDeleteHistory(item.query) }) {
                            Icon(
                                imageVector = Icons.Outlined.Close,
                                contentDescription = "Hapus riwayat",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }
            return
        }

        when (searchState) {
            is UiState.Loading -> VideoFeedShimmer(
                count = 4,
                modifier = Modifier.padding(top = 8.dp),
            )

            is UiState.Empty -> EmptyStateView(
                title = "Siap mencari",
                subtitle = searchState.message,
                icon = Icons.Outlined.Search,
            )

            is UiState.Error -> ErrorStateView(
                message = searchState.message,
                onRetry = { submitAndHideKeyboard(query) },
            )

            is UiState.Success -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(
                        top = 4.dp,
                        bottom = bottomPadding.calculateBottomPadding() + 16.dp,
                    ),
                ) {
                    items(
                        searchState.data.channels,
                        key = { "ch_${it.id}" },
                        contentType = { "channel" },
                    ) { channel ->
                        val isSub = subscribedIds.contains(channel.id)
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            ChannelAvatar(
                                name = channel.name,
                                avatarUrl = channel.avatarUrl,
                                size = 42.dp,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = channel.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (channel.subscriberCount >= 0) {
                                    Text(
                                        text = "${formatCompactCount(channel.subscriberCount)} subscriber",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                            Button(
                                onClick = { onToggleSubscribe(channel) },
                                shape = RoundedCornerShape(10.dp),
                                colors = if (isSub) {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                } else {
                                    ButtonDefaults.buttonColors()
                                },
                            ) {
                                Text(if (isSub) "Diikuti" else "Ikuti")
                            }
                        }
                    }

                    items(
                        searchState.data.videos,
                        key = { "vid_${it.id}" },
                        contentType = { "video" },
                    ) { video ->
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
