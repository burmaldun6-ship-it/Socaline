package com.socaline.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.socaline.app.R
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.models.DiscoveryItem
import com.socaline.app.core.soundcloud.models.DiscoverySection
import com.socaline.app.ui.theme.ImageTier
import com.socaline.app.ui.theme.LocalImageQuality
import com.socaline.app.ui.theme.withImageQuality
import kotlinx.coroutines.CancellationException

@Composable
fun HomeScreen(
    scClient: SoundCloudClient,
    onPlaylistClick: (Long?, String?, String) -> Unit
) {
    var sections by remember { mutableStateOf(emptyList<DiscoverySection>()) }
    var isLoading by remember { mutableStateOf(true) }
    var hasLoaded by remember { mutableStateOf(false) }
    var retryTrigger by remember { mutableIntStateOf(0) }
    val scheme = MaterialTheme.colorScheme

    LaunchedEffect(retryTrigger) {
        if (hasLoaded) return@LaunchedEffect
        isLoading = true
        try {
            val loaded = scClient.getDiscovery()
            sections = loaded
            hasLoaded = loaded.isNotEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            sections = emptyList()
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
        Text(
            text = stringResource(R.string.home_title),
            color = scheme.onSurface,
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
        )
        when {
            isLoading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            sections.isEmpty() -> Box(
                modifier = Modifier.fillMaxSize().clickable { retryTrigger++ },
                contentAlignment = Alignment.Center
            ) {
                Text(stringResource(R.string.home_empty), color = scheme.onSurfaceVariant)
            }
            else -> {
                val listState = rememberSaveable(saver = LazyListState.Saver) { LazyListState() }
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 180.dp),
                    verticalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                itemsIndexed(sections, key = { index, section -> "$index:${section.title}" }) { _, section ->
                    Column {
                        Text(
                            text = section.title,
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
                        )
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            itemsIndexed(section.items, key = { index, item ->
                                "${item.urn ?: item.playlistId ?: item.title}_$index"
                            }) { _, item ->
                                DiscoveryCard(item = item, onClick = {
                                    onPlaylistClick(item.playlistId, item.urn, item.title)
                                })
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

@Composable
private fun DiscoveryCard(item: DiscoveryItem, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .width(150.dp)
            .clickable(onClick = onClick)
    ) {
        AsyncImage(
            model = item.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.CARD),
            contentDescription = item.title,
            modifier = Modifier
                .size(150.dp)
                .clip(RoundedCornerShape(20.dp)),
            contentScale = ContentScale.Crop
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = item.title,
            color = scheme.onSurface,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 2
        )
        if (!item.subtitle.isNullOrBlank()) {
            Text(text = item.subtitle, color = scheme.onSurfaceVariant, style = MaterialTheme.typography.labelSmall, maxLines = 1)
        }
        if (item.trackCount > 0) {
            Text(
                text = stringResource(R.string.home_tracks_count, item.trackCount),
                color = scheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}
