package com.socaline.app.ui.lyrics

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.socaline.app.R
import com.socaline.app.SocalineApp
import com.socaline.app.core.lyrics.LyricsEngine
import com.socaline.app.core.lyrics.models.SyncedLyrics
import com.socaline.app.core.network.WaveformRepository
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.storage.SettingsRepository
import com.socaline.app.ui.components.MarqueeText
import com.socaline.app.ui.components.glass.GlassIconButton
import com.socaline.app.ui.components.glass.GlassPanel
import java.util.Locale

@Composable
fun KaraokeScreen(
    playerController: PlayerController,
    lyricsEngine: LyricsEngine,
    onBackClick: () -> Unit
) {
    val context = LocalContext.current
    val settings = remember { SettingsRepository(context) }
    val scheme = MaterialTheme.colorScheme

    val track by playerController.currentTrack.collectAsState()
    val currentPositionMs by playerController.currentPositionMs.collectAsState()
    val durationMs by playerController.durationMs.collectAsState()

    var lyrics by remember { mutableStateOf<SyncedLyrics?>(null) }
    var isLoading by remember { mutableStateOf(true) }
    var refreshCounter by remember { mutableIntStateOf(0) }

    LaunchedEffect(track?.id, refreshCounter) {
        val currentTrack = track
        if (currentTrack == null) {
            lyrics = null
            isLoading = false
            return@LaunchedEffect
        }
        lyrics = null
        isLoading = true
        lyrics = lyricsEngine.getLyrics(
            trackId = currentTrack.id,
            title = currentTrack.title,
            artist = currentTrack.artist,
            durationMs = currentTrack.durationMs,
            forceRefresh = refreshCounter > 0
        )
        isLoading = false
    }

    val activeIndex by remember {
        derivedStateOf {
            val l = lyrics
            if (l?.isSynced != true) -1 else l.findActiveIndex(currentPositionMs)
        }
    }

    val thresholdSec = settings.countdownThresholdSec
    var silenceWindows by remember(track?.id) { mutableStateOf<List<Pair<Long, Long>>>(emptyList()) }
    val isSyncedLyrics = lyrics?.isSynced == true
    LaunchedEffect(track?.id, durationMs, isSyncedLyrics) {
        silenceWindows = if (isSyncedLyrics) {
            WaveformRepository.detectSilenceWindows(
                SocalineApp.sharedHttpClient,
                track?.waveformUrl,
                durationMs
            )
        } else {
            emptyList()
        }
    }

    // Перф: список окон (окна тишины + интро до первой строки) собирается один раз
    // на смену трека/текста/порога, а не при каждом тике позиции (5 Гц).
    val countdownWindows = remember(silenceWindows, isSyncedLyrics, lyrics, thresholdSec) {
        if (!isSyncedLyrics) {
            emptyList()
        } else {
            val thresholdMs = thresholdSec * 1000L
            val firstLineMs = lyrics?.lines?.firstOrNull()?.timeMs ?: 0L
            if (firstLineMs >= thresholdMs && firstLineMs > 0L) {
                silenceWindows + (0L to firstLineMs)
            } else {
                silenceWindows
            }
        }
    }

    val countdownSeconds by remember(countdownWindows, thresholdSec) {
        derivedStateOf {
            val windows = countdownWindows
            if (windows.isEmpty()) return@derivedStateOf null
            val thresholdMs = thresholdSec * 1000L
            val now = currentPositionMs
            val window = windows.firstOrNull { now >= it.first && now < it.second }
                ?: return@derivedStateOf null
            if (window.second - window.first < thresholdMs) return@derivedStateOf null
            val nextLine = lyrics?.lines?.firstOrNull { it.timeMs > now }
                ?: return@derivedStateOf null
            val remainingMs = nextLine.timeMs - now
            if (remainingMs < 500) return@derivedStateOf null
            kotlin.math.ceil(remainingMs / 1000.0).toInt()
        }
    }

    val listState = rememberLazyListState()

    LaunchedEffect(activeIndex) {
        if (activeIndex >= 0) {
            listState.animateScrollToItem(index = (activeIndex - 2).coerceAtLeast(0))
        }
    }

    val currentLyrics = lyrics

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
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back),
                        tint = scheme.onSurface
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    MarqueeText(
                        text = track?.title ?: stringResource(R.string.karaoke_no_track),
                        color = scheme.onSurface,
                        style = MaterialTheme.typography.titleMedium
                    )
                    MarqueeText(
                        text = track?.artist ?: "",
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }

            when {
                isLoading -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }

                currentLyrics == null || currentLyrics.lines.isEmpty() -> Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.lyrics_not_found),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                else -> LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(horizontal = 24.dp),
                    contentPadding = PaddingValues(top = 100.dp, bottom = 120.dp)
                ) {
                    itemsIndexed(
                        currentLyrics.lines,
                        key = { index, _ -> "${currentLyrics.provider}:${currentLyrics.fetchedAtMs}:${currentLyrics.lines.size}:$index" }
                    ) { index, line ->
                        val plainMode = !isSyncedLyrics
                        val isActive = isSyncedLyrics && index == activeIndex
                        val emphasis = remember { Animatable(0f) }
                        LaunchedEffect(isActive) {
                            emphasis.animateTo(if (isActive) 1f else 0f, tween(durationMillis = 220))
                        }
                        Text(
                            text = line.text,
                            color = when {
                                isActive -> Color.White
                                plainMode -> scheme.onSurface
                                else -> scheme.onSurfaceVariant
                            },
                            fontSize = 24.sp,
                            lineHeight = 34.sp,
                            fontWeight = if (isActive) FontWeight.ExtraBold else FontWeight.Normal,
                            textAlign = TextAlign.Start,
                            style = if (isActive) {
                                TextStyle(
                                    shadow = Shadow(
                                        color = Color.White.copy(alpha = 0.35f),
                                        blurRadius = 18f,
                                    )
                                )
                            } else {
                                TextStyle.Default
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp)
                                .clickable {
                                    if (line.timeMs >= 0) {
                                        playerController.seekTo(line.timeMs)
                                    }
                                }
                                .graphicsLayer {
                                    alpha = if (plainMode) 1f else 0.45f + 0.55f * emphasis.value
                                    val scale = if (plainMode) {
                                        1f
                                    } else {
                                        19f / 24f + (1f - 19f / 24f) * emphasis.value
                                    }
                                    scaleX = scale
                                    scaleY = scale
                                    transformOrigin = TransformOrigin(0f, 0.5f)
                                }
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier.padding(bottom = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassIconButton(
                        icon = Icons.Default.ContentCopy,
                        contentDescription = stringResource(R.string.clipboard_label_lyrics),
                        onClick = {
                            currentLyrics?.let {
                                if (lyricsEngine.copyToClipboard(it)) {
                                    Toast.makeText(
                                        context,
                                        context.getString(R.string.toast_lyrics_copied),
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        }
                    )

                    Spacer(modifier = Modifier.width(20.dp))

                    GlassIconButton(
                        icon = Icons.Default.Refresh,
                        contentDescription = stringResource(R.string.cd_refresh),
                        onClick = { refreshCounter++ }
                    )
                }

                if (currentLyrics != null) {
                    GlassPanel(shape = RoundedCornerShape(14.dp)) {
                        Text(
                            text = stringResource(R.string.source_badge, currentLyrics.provider),
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.labelSmall,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        val lastCountdown = remember { mutableIntStateOf(0) }
        LaunchedEffect(countdownSeconds) {
            countdownSeconds?.let { lastCountdown.intValue = it }
        }
        AnimatedVisibility(
            visible = countdownSeconds != null,
            enter = scaleIn(
                initialScale = 0.6f,
                animationSpec = spring(dampingRatio = 0.55f, stiffness = 320f)
            ) + fadeIn(tween(140)),
            exit = scaleOut(targetScale = 0.85f, animationSpec = tween(160)) + fadeOut(tween(160)),
            modifier = Modifier.fillMaxSize(),
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = String.format(Locale.ROOT, "%d", lastCountdown.intValue),
                    color = Color.White,
                    fontSize = 72.sp,
                    fontWeight = FontWeight.Black
                )
            }
        }
    }
}
