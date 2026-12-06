package com.socaline.app.ui.artist

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.socaline.app.R
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient

/**
 * Экран со всеми треками исполнителя подряд.
 */
@Composable
fun ArtistTracksScreen(
    artistId: Long,
    artistName: String,
    scClient: SoundCloudClient,
    playerController: PlayerController,
    onBackClick: () -> Unit,
) {
    val cachedArtist = remember(artistId) { scClient.getCachedArtistDetails(artistId) }
    var artist by remember(artistId) { mutableStateOf(cachedArtist) }
    var isLoading by remember(artistId) { mutableStateOf(cachedArtist == null) }
    var retryTrigger by remember(artistId) { mutableIntStateOf(0) }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(artistId, retryTrigger) {
        if (artist != null) return@LaunchedEffect
        isLoading = true
        artist = scClient.getArtistDetails(artistId)
        isLoading = false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(scheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBackClick) {
                    Icon(
                        Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = scheme.onSurface
                    )
                }
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = artistName,
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.artist_all_tracks),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(modifier = Modifier.width(48.dp))
            }

            when {
                isLoading -> {
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }
                artist == null -> {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable { retryTrigger++ },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(stringResource(R.string.artist_not_found), color = scheme.onSurfaceVariant)
                    }
                }
                else -> {
                    val tracks = artist?.topTracks.orEmpty()
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        items(tracks, key = { it.id }) { track ->
                            TrackRowItem(
                                track = track,
                                onClick = { playerController.playTrack(track, tracks) }
                            )
                        }
                        item {
                            Spacer(modifier = Modifier.height(180.dp))
                        }
                    }
                }
            }
        }
    }
}
