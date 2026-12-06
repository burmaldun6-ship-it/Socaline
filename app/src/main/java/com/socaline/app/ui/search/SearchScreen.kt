package com.socaline.app.ui.search

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import com.socaline.app.R
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.Artist
import com.socaline.app.core.soundcloud.models.Playlist
import com.socaline.app.core.soundcloud.models.SearchTab
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.storage.SettingsRepository
import com.socaline.app.ui.artist.TrackRowItem
import com.socaline.app.ui.components.glass.glassPanel
import com.socaline.app.ui.theme.ImageTier
import com.socaline.app.ui.theme.LocalImageQuality
import com.socaline.app.ui.theme.withImageQuality

@Composable
fun SearchScreen(
    scClient: SoundCloudClient,
    playerController: PlayerController,
    onArtistClick: (Long) -> Unit,
    onPlaylistClick: (Long, String) -> Unit,
    onOpenTrack: (Track) -> Unit,
    onOpenArtist: (Artist) -> Unit,
    deepScanSuccessToken: Int = 0
) {
    val context = LocalContext.current
    val settings = remember { SettingsRepository(context) }
    val vm: SearchViewModel = viewModel {
        SearchViewModel(
            scClient = scClient,
            defaultTab = settings.defaultSearchTab,
            initialHistory = settings.searchHistory,
            onHistoryChanged = { settings.searchHistory = it },
            onSessionQueryChanged = { settings.lastSearchQuery = it }
        )
    }
    val state by vm.uiState.collectAsState()

    LaunchedEffect(vm) {
        if (vm.uiState.value.query.isBlank() && !vm.uiState.value.hasSearched) {
            val savedQuery = settings.lastSearchQuery
            if (savedQuery.isNotBlank()) vm.restoreQuery(savedQuery)
        }
    }
    val scheme = MaterialTheme.colorScheme
    val listState = rememberSaveable(saver = androidx.compose.foundation.lazy.LazyListState.Saver) {
        androidx.compose.foundation.lazy.LazyListState()
    }

    LaunchedEffect(vm) {
        vm.effects.collect { effect ->
            when (effect) {
                is SearchEffect.OpenTrack -> onOpenTrack(effect.track)
                is SearchEffect.OpenArtist -> onOpenArtist(effect.artist)
                is SearchEffect.OpenPlaylist -> onPlaylistClick(effect.playlistId, effect.title)
                is SearchEffect.ShowError ->
                    Toast.makeText(context, context.getString(effect.messageRes), Toast.LENGTH_LONG).show()
            }
        }
    }

    LaunchedEffect(deepScanSuccessToken) {
        vm.onDeepScanSuccess(deepScanSuccessToken)
    }

    val lastVisibleIndex by remember {
        derivedStateOf { listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }
    }
    LaunchedEffect(lastVisibleIndex, state.results.size, state.hasMore, state.isSearching, state.isLoadingMore, state.hasSearched) {
        if (state.hasSearched && state.hasMore && !state.isSearching && !state.isLoadingMore &&
            state.results.isNotEmpty() &&
            lastVisibleIndex >= state.results.size - 4
        ) {
            vm.loadMore()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .glassPanel(shape = MaterialTheme.shapes.large)
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = { vm.onQueryChanged(it) },
                placeholder = {
                    Text(
                        stringResource(R.string.search_placeholder),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null, tint = scheme.onSurfaceVariant) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.clearQuery() }) {
                            Icon(Icons.Default.Clear, contentDescription = stringResource(R.string.cd_clear), tint = scheme.onSurfaceVariant)
                        }
                    }
                },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { vm.performSearch() }),
                shape = MaterialTheme.shapes.large,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    focusedBorderColor = scheme.primary,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = scheme.onSurface,
                    unfocusedTextColor = scheme.onSurface,
                    cursorColor = scheme.primary
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }

        if (state.hasSearched) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SearchTab.entries.forEach { tab ->
                    FilterChip(
                        selected = tab == state.selectedTab,
                        onClick = { vm.onTabSelected(tab) },
                        label = { Text(stringResource(tab.titleRes)) }
                    )
                }
            }
        }

        if (!state.hasSearched && state.query.isBlank() && state.history.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(R.string.search_history_title),
                    style = MaterialTheme.typography.titleSmall,
                    color = scheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = stringResource(R.string.search_history_clear_all),
                    style = MaterialTheme.typography.labelLarge,
                    color = scheme.primary,
                    modifier = Modifier
                        .clickable { vm.clearHistory() }
                        .padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 180.dp)
            ) {
                itemsIndexed(state.history, key = { _, query -> query }) { _, savedQuery ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { vm.onHistorySelected(savedQuery) }
                            .padding(start = 16.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = savedQuery,
                            style = MaterialTheme.typography.bodyMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { vm.removeHistoryItem(savedQuery) }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = stringResource(R.string.cd_remove_history_item),
                                tint = scheme.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (state.isSearching) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (state.hasSearched && state.results.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.search_nothing_found), color = scheme.onSurfaceVariant)
            }
        } else if (state.hasSearched) {
            val trackQueue = remember(state.results) {
                state.results.filterIsInstance<SearchResultItem.TrackItem>().map { it.track }
            }
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize().padding(top = 8.dp),
                contentPadding = PaddingValues(bottom = 180.dp)
            ) {
                itemsIndexed(state.results, key = { index, item -> "${item.stableKey}_$index" }) { _, item ->
                    when (item) {
                        is SearchResultItem.TrackItem -> TrackRowItem(
                            track = item.track,
                            onClick = { playerController.playTrack(item.track, trackQueue) }
                        )
                        is SearchResultItem.ArtistItem -> ArtistRowItem(
                            artist = item.artist,
                            onClick = { onArtistClick(item.artist.id) }
                        )
                        is SearchResultItem.PlaylistItem -> PlaylistRowItem(
                            playlist = item.playlist,
                            onClick = { onPlaylistClick(item.playlist.id, item.playlist.title) }
                        )
                    }
                }
                if (state.isLoadingMore) {
                    item(key = "loading_more") {
                        Box(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun PlaylistRowItem(playlist: Playlist, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = playlist.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.ROW),
            contentDescription = playlist.title,
            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                playlist.title,
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1
            )
            Text(
                stringResource(R.string.playlist_subtitle, playlist.user, playlist.trackCount),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1
            )
        }
    }
}

@Composable
fun ArtistRowItem(artist: Artist, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 18.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AsyncImage(
            model = artist.avatarUrl?.withImageQuality(LocalImageQuality.current, ImageTier.ROW),
            contentDescription = artist.username,
            modifier = Modifier.size(52.dp).clip(CircleShape),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                artist.username,
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1
            )
            Text(stringResource(R.string.artist_label), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
    }
}
