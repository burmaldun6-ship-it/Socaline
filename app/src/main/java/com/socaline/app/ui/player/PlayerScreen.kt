package com.socaline.app.ui.player

import android.widget.Toast
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.socaline.app.R
import com.socaline.app.SocalineApp
import com.socaline.app.core.player.Downloader
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.ui.components.MarqueeText
import com.socaline.app.ui.components.glass.GlassIconButton
import com.socaline.app.ui.theme.ImageTier
import com.socaline.app.ui.theme.LocalImageQuality
import com.socaline.app.ui.theme.PureBlack
import com.socaline.app.ui.theme.withImageQuality
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

private val ScrubberDragKey = Any()

@Suppress("RememberReturnType")
@Composable
fun PlayerScreen(
    playerController: PlayerController,
    onKaraokeClick: () -> Unit,
    onArtistClick: (Long) -> Unit,
    onBackClick: () -> Unit,
    onDragDown: (Float) -> Unit = {},
    onDragDownEnd: (Float) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val downloader = remember {
        Downloader(
            context,
            SocalineApp.scClient,
            SocalineApp.downloadHttpClient
        )
    }
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current

    val track by playerController.currentTrack.collectAsState()
    val isPlaying by playerController.isPlaying.collectAsState()
    val isBuffering by playerController.isBuffering.collectAsState()
    val queue by playerController.queue.collectAsState()
    val uniqueQueue = remember(queue) { queue.distinctBy { it.id } }

    var isDownloading by remember { mutableStateOf(false) }

    fun startDownload(target: Track) {
        if (isDownloading) return
        isDownloading = true
        scope.launch {
            try {
                Toast.makeText(context, context.getString(R.string.toast_download_started), Toast.LENGTH_SHORT).show()
                val file = downloader.downloadTrack(target)
                if (file != null) {
                    Toast.makeText(context, context.getString(R.string.toast_download_saved, file.name), Toast.LENGTH_LONG).show()
                } else {
                    val reason = downloader.lastError
                    val message = if (reason.isNullOrBlank()) {
                        context.getString(R.string.toast_download_failed)
                    } else {
                        context.getString(R.string.toast_download_failed_detail, reason)
                    }
                    Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                }
            } finally {
                isDownloading = false
            }
        }
    }

    var queueSheetOpen by remember { mutableStateOf(false) }
    val sheetProgress = remember { Animatable(0f) }
    val sheetMaxPx = with(density) { 440.dp.toPx() }
    var sheetJob by remember { mutableStateOf<Job?>(null) }

    fun setSheetOpen(open: Boolean) {
        queueSheetOpen = open
        sheetJob?.cancel()
        sheetJob = scope.launch {
            sheetProgress.animateTo(
                if (open) 1f else 0f,
                spring(dampingRatio = 0.85f, stiffness = 300f)
            )
        }
    }

    fun onSheetDrag(dragY: Float) {
        sheetJob?.cancel()
        sheetJob = scope.launch {
            sheetProgress.snapTo((sheetProgress.value - dragY / sheetMaxPx).coerceIn(0f, 1f))
        }
    }

    val t = track
    if (t == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack),
            contentAlignment = Alignment.Center
        ) {
            Text(stringResource(R.string.player_no_track), color = scheme.onSurfaceVariant)
        }
    } else {
        val scrimAlpha = 0.68f

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(PureBlack)
                .pointerInput(queueSheetOpen) {
                    if (queueSheetOpen) return@pointerInput
                    var totalDragY = 0f
                    val velocityTracker = VelocityTracker()
                    detectVerticalDragGestures(
                        onDragStart = {
                            totalDragY = 0f
                            velocityTracker.resetTracking()
                        },
                        onVerticalDrag = { change, dragAmount ->
                            totalDragY += dragAmount
                            velocityTracker.addPosition(change.uptimeMillis, Offset(0f, totalDragY))
                            onDragDown(dragAmount)
                            change.consume()
                        },
                        onDragEnd = {
                            onDragDownEnd(velocityTracker.calculateVelocity().y)
                        },
                        onDragCancel = {
                            onDragDownEnd(0f)
                        },
                    )
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Black.copy(alpha = scrimAlpha),
                            0.5f to Color.Black.copy(alpha = scrimAlpha * 0.75f),
                            1f to Color.Black.copy(alpha = (scrimAlpha + 0.25f).coerceAtMost(1f)),
                        )
                    )
            )

            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassIconButton(
                        icon = Icons.Default.KeyboardArrowDown,
                        contentDescription = stringResource(R.string.cd_close),
                        onClick = onBackClick
                    )
                    Text(
                        text = stringResource(R.string.player_now_playing),
                        color = scheme.onSurfaceVariant,
                        style = MaterialTheme.typography.labelLarge
                    )
                    Spacer(modifier = Modifier.size(48.dp))
                }

                Spacer(modifier = Modifier.height(16.dp))

                AsyncImage(
                    model = t.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.HERO),
                    contentDescription = t.title,
                    modifier = Modifier
                        .size(310.dp)
                        .shadow(
                            elevation = 24.dp,
                            shape = RoundedCornerShape(28.dp),
                            ambientColor = Color.Black,
                            spotColor = Color.Black
                        )
                        .clip(RoundedCornerShape(28.dp)),
                    contentScale = ContentScale.Crop
                )

                Spacer(modifier = Modifier.height(26.dp))

                Box(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .fillMaxWidth(0.34f)
                    ) {
                        MarqueeText(
                            text = t.title,
                            color = scheme.onSurface,
                            style = MaterialTheme.typography.titleLarge
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        MarqueeText(
                            text = t.artist,
                            color = scheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.clickable { onArtistClick(t.artistId) }
                        )
                    }

                    OutlinedButton(
                        onClick = onKaraokeClick,
                        modifier = Modifier.align(Alignment.Center),
                        shape = RoundedCornerShape(20.dp),
                        border = BorderStroke(1.dp, scheme.onSurfaceVariant.copy(alpha = 0.45f)),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = Color.Transparent,
                            contentColor = scheme.onSurface
                        ),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.player_lyrics_text),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    IconButton(
                        modifier = Modifier.align(Alignment.CenterEnd),
                        enabled = !isDownloading,
                        onClick = { startDownload(t) }
                    ) {
                        if (isDownloading) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Default.Download, contentDescription = stringResource(R.string.cd_download), tint = scheme.onSurface)
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                ProgressSection(playerController = playerController, isPlaying = isPlaying)

                Spacer(modifier = Modifier.height(20.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    GlassIconButton(
                        icon = Icons.Default.SkipPrevious,
                        contentDescription = stringResource(R.string.cd_previous),
                        onClick = { playerController.playPrevious() },
                        size = 54.dp,
                        iconSize = 32.dp
                    )

                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .shadow(
                                elevation = 20.dp,
                                shape = CircleShape,
                                ambientColor = scheme.primary,
                                spotColor = scheme.primary,
                                clip = false
                            )
                            .clip(CircleShape)
                            .background(scheme.primary)
                            .clickable { playerController.togglePlayPause() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isBuffering) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(34.dp),
                                color = scheme.onPrimary,
                                strokeWidth = 3.dp
                            )
                        } else {
                            Icon(
                                imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                contentDescription = stringResource(R.string.cd_play_pause),
                                tint = scheme.onPrimary,
                                modifier = Modifier.size(42.dp)
                            )
                        }
                    }

                    GlassIconButton(
                        icon = Icons.Default.SkipNext,
                        contentDescription = stringResource(R.string.cd_next),
                        onClick = { playerController.playNext() },
                        size = 54.dp,
                        iconSize = 32.dp
                    )
                }

                Spacer(modifier = Modifier.weight(1f))

                QueueSheetHandle(
                    onToggle = { setSheetOpen(!queueSheetOpen) },
                    onDragDelta = { onSheetDrag(it) },
                    onDragEnd = { setSheetOpen(sheetProgress.value > 0.35f) }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(440.dp)
                    .graphicsLayer {
                        translationY = (1f - sheetProgress.value) * sheetMaxPx
                    }
                    .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                    .background(scheme.surfaceContainerHigh.copy(alpha = 0.96f))
                    .navigationBarsPadding()
            ) {
                QueueSheetHandle(
                    onToggle = { setSheetOpen(false) },
                    onDragDelta = { onSheetDrag(it) },
                    onDragEnd = { setSheetOpen(sheetProgress.value > 0.5f) }
                )
                Text(
                    text = stringResource(R.string.queue_title),
                    color = scheme.onSurface,
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(uniqueQueue, key = { it.id }) { item ->
                        val isCurrent = item.id == t.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { playerController.playTrack(item) }
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AsyncImage(
                                model = item.artworkUrl?.withImageQuality(LocalImageQuality.current, ImageTier.ROW),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(10.dp)),
                                contentScale = ContentScale.Crop
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = item.title,
                                    color = if (isCurrent) scheme.primary else scheme.onSurface,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                                Text(
                                    text = item.artist,
                                    color = scheme.onSurfaceVariant,
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 1
                                )
                            }
                            IconButton(onClick = {
                                val realIndex = queue.indexOfFirst { it.id == item.id }
                                if (realIndex >= 0) playerController.removeFromQueue(realIndex)
                            }) {
                                Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cd_remove), tint = scheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QueueSheetHandle(
    onToggle: () -> Unit,
    onDragDelta: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(Unit) {
                detectVerticalDragGestures(
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        onDragDelta(dragAmount)
                    },
                    onDragEnd = { onDragEnd() },
                    onDragCancel = { onDragEnd() },
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(width = 48.dp, height = 4.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f))
                .clickable { onToggle() }
        )
    }
}

@Composable
fun ProgressSection(playerController: PlayerController, isPlaying: Boolean) {
    WaveLineScrubber(playerController = playerController, isPlaying = isPlaying)
}

@Composable
private fun WaveLineScrubber(playerController: PlayerController, isPlaying: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val positionState = playerController.currentPositionMs.collectAsState()
    val durationState = playerController.durationMs.collectAsState()

    var isDragging by remember { mutableStateOf(false) }
    val dragProgress = remember { mutableFloatStateOf(0f) }

    val phaseState = remember { mutableFloatStateOf(0f) }
    val twoPi = (2.0 * kotlin.math.PI).toFloat()
    LaunchedEffect(isPlaying) {
        if (!isPlaying) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dtSec = (nanos - lastNanos) / 1_000_000_000f
                    phaseState.floatValue = (phaseState.floatValue + dtSec * (twoPi / 5.2f)) % twoPi
                }
                lastNanos = nanos
            }
        }
    }

    val wavePath = remember { Path() }

    // Перф: позиция читается в draw-фазе (ниже) — тики позиций (5 Гц) больше не вызывают
    // рекомпозицию скруббера. Метки времени обновляются только при смене секунды (1 Гц).
    val shownSeconds by remember {
        derivedStateOf {
            val ms = if (isDragging) {
                (dragProgress.floatValue * durationState.value).toLong()
            } else {
                positionState.value
            }
            (ms / 1000L).coerceAtLeast(0L)
        }
    }
    val totalSeconds by remember {
        derivedStateOf { durationState.value.coerceAtLeast(0L) / 1000L }
    }

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(64.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    playerController.seekTo((fraction * durationState.value).toLong())
                }
            }
            .pointerInput(ScrubberDragKey) {
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragProgress.floatValue = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragProgress.floatValue = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        isDragging = false
                        playerController.seekTo((dragProgress.floatValue * durationState.value).toLong())
                    },
                    onDragCancel = { isDragging = false },
                )
            },
    ) {
        val durationMs = durationState.value
        val headX = if (isDragging) {
            dragProgress.floatValue * size.width
        } else if (durationMs > 0) {
            (positionState.value.toFloat() / durationMs).coerceIn(0f, 1f) * size.width
        } else {
            0f
        }
        val centerY = size.height / 2f
        val strokeWidth = 3.dp.toPx()
        val amplitude = 9.dp.toPx()
        val omega = (2.0 * kotlin.math.PI * 7 / size.width).toFloat()
        val phase = phaseState.floatValue

        // Статичная базовая линия на всю ширину (слева волна ляжет поверх неё).
        drawLine(
            color = scheme.onSurfaceVariant.copy(alpha = 0.45f),
            start = Offset(0f, centerY),
            end = Offset(size.width, centerY),
            strokeWidth = strokeWidth,
            cap = StrokeCap.Round,
        )

        fun waveY(x: Float): Float {
            val fade = ((headX - x) / (size.width * 0.12f)).coerceIn(0f, 1f)
            return centerY + kotlin.math.sin(x * omega + phase) * amplitude * fade
        }

        // Перф: волна существует только на проигранном отрезке — число точек
        // пропорционально пройденной доле (24…160 вместо постоянных 160 на кадр).
        if (headX > 0f) {
            val steps = (160 * (headX / size.width)).toInt().coerceIn(24, 160)
            wavePath.reset()
            for (i in 0..steps) {
                val x = i.toFloat() / steps * headX
                val y = waveY(x)
                if (i == 0) wavePath.moveTo(x, y) else wavePath.lineTo(x, y)
            }
            drawPath(wavePath, color = scheme.primary, style = Stroke(width = strokeWidth, cap = StrokeCap.Round))
        }

        val thumbWidth = 7.dp.toPx()
        val thumbHeight = 34.dp.toPx()
        drawRoundRect(
            color = scheme.primary,
            topLeft = Offset(headX - thumbWidth / 2f, centerY - thumbHeight / 2f),
            size = Size(thumbWidth, thumbHeight),
            cornerRadius = CornerRadius(thumbWidth / 2f, thumbWidth / 2f),
        )
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = formatScrubberTime(shownSeconds * 1000L), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        Text(text = formatScrubberTime(totalSeconds * 1000L), color = scheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
}

private fun formatScrubberTime(ms: Long): String {
    val totalSecs = (ms / 1000).coerceAtLeast(0L)
    return String.format(Locale.ROOT, "%d:%02d", totalSecs / 60, totalSecs % 60)
}
