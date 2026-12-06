package com.socaline.app.ui.playlist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.socaline.app.R
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.ui.artist.TrackRowItem
import kotlinx.coroutines.CancellationException

@Suppress("RememberReturnType")
@Composable
fun PlaylistScreen(
    scClient: SoundCloudClient,
    playerController: PlayerController,
    playlistId: Long?,
    urn: String?,
    title: String,
    deepScanSuccessToken: Int = 0,
    onBackClick: () -> Unit
) {
    val cachedTracks = remember(playlistId, urn) { scClient.getCachedPlaylistTracks(playlistId, urn) }
    var tracks by remember(playlistId, urn) { mutableStateOf(cachedTracks ?: emptyList()) }
    var isLoading by remember(playlistId, urn) { mutableStateOf(cachedTracks == null) }
    var hasLoaded by remember(playlistId, urn) { mutableStateOf(cachedTracks != null) }
    var retryTrigger by remember(playlistId, urn) { mutableIntStateOf(0) }
    val uniqueTracks = remember(tracks) { tracks.distinctBy { it.id } }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(deepScanSuccessToken) {
        if (deepScanSuccessToken > 0 && !hasLoaded) {
            retryTrigger++
        }
    }

    LaunchedEffect(playlistId, urn, retryTrigger) {
        if (hasLoaded) return@LaunchedEffect
        isLoading = true
        try {
            val loaded = when {
                urn != null -> scClient.getSystemPlaylistTracks(urn)
                playlistId != null -> scClient.getPlaylistTracks(playlistId)
                else -> emptyList()
            }
            tracks = loaded
            hasLoaded = loaded.isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            tracks = emptyList()
            hasLoaded = false
        }
        isLoading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBackClick) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.cd_back), tint = scheme.onSurface)
            }
            Text(
                text = title,
                color = scheme.onSurface,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                modifier = Modifier.weight(1f)
            )
        }
        when {
            isLoading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            tracks.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().clickable { retryTrigger++ },
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.playlist_empty), color = scheme.onSurfaceVariant)
            }
            else -> {
                val listState = rememberSaveable(playlistId, urn, saver = LazyListState.Saver) { LazyListState() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 180.dp)
                ) {
                    items(uniqueTracks, key = { it.id }) { track ->
                        TrackRowItem(
                            track = track,
                            onClick = { playerController.playTrack(track, uniqueTracks) }
                        )
                    }
                }
            }
        }
    }
}
