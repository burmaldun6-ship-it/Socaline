package com.socaline.app.core.player

import android.app.ForegroundServiceStartNotAllowedException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.socaline.app.R
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.SoundCloudParser
import com.socaline.app.core.soundcloud.models.Track
import com.socaline.app.core.storage.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

class PlayerController(
    context: Context,
    val exoPlayer: ExoPlayer,
    private val scClient: SoundCloudClient
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private val settings = SettingsRepository(appContext)

    private val _currentTrack = MutableStateFlow<Track?>(null)
    val currentTrack: StateFlow<Track?> = _currentTrack.asStateFlow()

    private val _isPlaying = MutableStateFlow(false)
    val isPlaying: StateFlow<Boolean> = _isPlaying.asStateFlow()

    /** Загрузка потока (буферизация): трек стартует, seek или перемотка — показываем спиннер. */
    private val _isBuffering = MutableStateFlow(false)
    val isBuffering: StateFlow<Boolean> = _isBuffering.asStateFlow()

    private val _currentPositionMs = MutableStateFlow(0L)
    val currentPositionMs: StateFlow<Long> = _currentPositionMs.asStateFlow()

    private val _durationMs = MutableStateFlow(0L)
    val durationMs: StateFlow<Long> = _durationMs.asStateFlow()

    private val _queue = MutableStateFlow<List<Track>>(emptyList())
    val queue: StateFlow<List<Track>> = _queue.asStateFlow()

    private val _playbackError = MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val playbackError: SharedFlow<Int> = _playbackError.asSharedFlow()

    private var positionJob: Job? = null
    private var playJob: Job? = null
    private var relatedJob: Job? = null
    private var prefetchJob: Job? = null
    private var playGeneration = 0L
    private var consecutiveDrmSkips = 0
    private val released = AtomicBoolean(false)
    private val playHistory = ArrayDeque<Long>()

    private val playerListener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) {
            _isPlaying.value = isPlaying
            if (isPlaying) startPositionTracking() else stopPositionTracking()
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            AppLogger.d("PlayerCtl", "player state → $playbackState (buffering=${playbackState == Player.STATE_BUFFERING})")
            _isBuffering.value = playbackState == Player.STATE_BUFFERING
            if (playbackState == Player.STATE_READY) {
                _durationMs.value = exoPlayer.duration.coerceAtLeast(0L)
            } else if (playbackState == Player.STATE_ENDED) {
                playNext()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            AppLogger.e("PlayerCtl", "ExoPlayer error code=${error.errorCodeName}", error)
            _isBuffering.value = false
            _isPlaying.value = false
            _playbackError.tryEmit(R.string.toast_stream_unavailable)
        }
    }

    init {
        exoPlayer.addListener(playerListener)
        applyAudioSettings()
    }

    fun playTrack(track: Track, newQueue: List<Track> = emptyList()) {
        playJob?.cancel()
        relatedJob?.cancel()
        val generation = ++playGeneration
        _currentTrack.value?.let { prev ->
            if (prev.id != track.id && playHistory.lastOrNull() != prev.id) {
                playHistory.addLast(prev.id)
                if (playHistory.size > 50) playHistory.removeFirst()
            }
        }
        _currentTrack.value = track
        _currentPositionMs.value = 0L
        _durationMs.value = track.durationMs.coerceAtLeast(0L)
        if (newQueue.isNotEmpty()) {
            _queue.value = newQueue.distinctBy { it.id }
            playHistory.clear()
        } else if (!_queue.value.any { it.id == track.id }) {
            _queue.value = listOf(track)
        }

        startPlaybackServiceSafely()

        AppLogger.i("PlayerCtl", "play: ${AppLogger.media()} id=${track.id} gen=$generation queue=${_queue.value.size}")
        playJob = scope.launch {
            val quality = settings.audioQuality
            val streamUrl = try {
                scClient.resolveStreamUrl(track, quality)
            } catch (e: CancellationException) {
                throw e
            } catch (e: SoundCloudParser.DeepScanRequiredException) {
                AppLogger.i("PlayerCtl", "play: deep scan required id=${track.id}")
                return@launch
            } catch (e: SoundCloudClient.DrmProtectedTrackException) {
                AppLogger.w("PlayerCtl", "play: DRM-protected track id=${track.id}")
                if (generation == playGeneration) {
                    _playbackError.tryEmit(R.string.toast_drm_protected)
                    val delaySec = settings.drmSkipDelaySeconds
                    val maxSkips = _queue.value.size.coerceAtLeast(1)
                    if (delaySec > 0 && consecutiveDrmSkips < maxSkips) {
                        consecutiveDrmSkips++
                        delay(delaySec * 1000L)
                        ensureActive()
                        if (generation == playGeneration) {
                            playNext()
                        }
                    } else {
                        consecutiveDrmSkips = 0
                    }
                }
                return@launch
            } catch (e: Exception) {
                AppLogger.e("PlayerCtl", "play: stream resolve threw id=${track.id}", e)
                null
            }
            if (streamUrl == null) {
                AppLogger.w("PlayerCtl", "play: stream resolve failed — ${AppLogger.media()} id=${track.id}")
                if (generation == playGeneration) {
                    _playbackError.tryEmit(R.string.toast_stream_unavailable)
                }
                return@launch
            }
            AppLogger.i("PlayerCtl", "play: stream ready — ${AppLogger.media()}")
            ensureActive()
            if (generation != playGeneration) {
                AppLogger.d("PlayerCtl", "play: stale generation $generation — skipped")
                return@launch
            }

            val metadataBuilder = MediaMetadata.Builder()
                .setTitle(track.title)
                .setArtist(track.artist)
            val art = track.artworkUrl?.takeIf { it.isNotBlank() && it != "null" }
            if (art != null) {
                metadataBuilder.setArtworkUri(Uri.parse(art))
            }

            val mediaItem = MediaItem.Builder()
                .setUri(streamUrl)
                .setMediaMetadata(metadataBuilder.build())
                .build()

            exoPlayer.setMediaItem(mediaItem)
            exoPlayer.prepare()
            exoPlayer.play()
            consecutiveDrmSkips = 0

            prefetchJob?.cancel()
            val queueList = _queue.value
            val currentIdx = queueList.indexOfFirst { it.id == track.id }
            val nextTrack = when {
                settings.shuffleEnabled -> null
                currentIdx != -1 && currentIdx + 1 < queueList.size -> queueList[currentIdx + 1]
                settings.repeatMode == SettingsRepository.REPEAT_ALL && queueList.size > 1 -> queueList.first()
                else -> null
            }
            if (nextTrack != null) {
                prefetchJob = scope.launch {
                    scClient.prefetchStreamUrl(nextTrack, quality)
                }
            }
        }
    }

    private fun startPlaybackServiceSafely() {
        val intent = Intent(appContext, PlaybackService::class.java)
        try {
            appContext.startForegroundService(intent)
        } catch (e: Exception) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                e is ForegroundServiceStartNotAllowedException
            ) {
                AppLogger.w("PlayerCtl", "ForegroundServiceStartNotAllowedException: starting playback without FGS")
            } else {
                AppLogger.w("PlayerCtl", "startForegroundService failed: ${e.javaClass.simpleName}")
            }
        }
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) {
            exoPlayer.pause()
        } else {
            exoPlayer.play()
        }
    }

    fun seekTo(positionMs: Long) {
        AppLogger.d("PlayerCtl", "seekTo: ${positionMs}мс")
        exoPlayer.seekTo(positionMs)
        _currentPositionMs.value = positionMs
    }

    fun playNext() {
        val queueList = _queue.value
        val current = _currentTrack.value ?: return
        AppLogger.d("PlayerCtl", "playNext: queue=${queueList.size} current=${current.id}")

        if (settings.shuffleEnabled && queueList.size > 1) {
            val candidates = queueList.filter { it.id != current.id }
            val next = candidates[Random.nextInt(candidates.size)]
            playTrack(next)
            return
        }

        val currentIdx = queueList.indexOfFirst { it.id == current.id }
        if (currentIdx != -1 && currentIdx + 1 < queueList.size) {
            playTrack(queueList[currentIdx + 1])
        } else if (settings.repeatMode == SettingsRepository.REPEAT_ALL && queueList.isNotEmpty()) {
            playTrack(queueList.first())
        } else if (settings.autoPlayRelated) {
            relatedJob?.cancel()
            val expectedGeneration = playGeneration
            relatedJob = scope.launch {
                val related = try {
                    scClient.getRelatedTracks(current.id, limit = 10)
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    emptyList()
                }
                ensureActive()
                if (expectedGeneration != playGeneration) return@launch
                val fresh = related.filterNot { candidate -> _queue.value.any { it.id == candidate.id } }
                if (fresh.isNotEmpty()) {
                    _queue.value = _queue.value + fresh
                    playTrack(fresh.first())
                }
            }
        }
    }

    fun playPrevious() {
        AppLogger.d("PlayerCtl", "playPrevious: current=${_currentTrack.value?.id}")
        if (exoPlayer.currentPosition > 3000L) {
            seekTo(0)
            return
        }
        val current = _currentTrack.value ?: return
        val queueList = _queue.value
        if (settings.shuffleEnabled && playHistory.isNotEmpty()) {
            while (playHistory.isNotEmpty()) {
                val prevId = playHistory.removeLast()
                val prevTrack = queueList.firstOrNull { it.id == prevId }
                if (prevTrack != null) {
                    playTrack(prevTrack)
                    return
                }
            }
        }
        val currentIdx = queueList.indexOfFirst { it.id == current.id }
        if (currentIdx > 0) {
            playTrack(queueList[currentIdx - 1])
        } else if (settings.repeatMode == SettingsRepository.REPEAT_ALL && queueList.size > 1) {
            playTrack(queueList.last())
        } else {
            seekTo(0)
        }
    }

    fun removeFromQueue(index: Int) {
        val currentList = _queue.value.toMutableList()
        if (index in currentList.indices) {
            currentList.removeAt(index)
            _queue.value = currentList
        }
    }

    private fun startPositionTracking() {
        positionJob?.cancel()
        positionJob = scope.launch {
            while (isActive) {
                _currentPositionMs.value = exoPlayer.currentPosition
                delay(200)
            }
        }
    }

    private fun stopPositionTracking() {
        positionJob?.cancel()
        positionJob = null
    }

    fun applyAudioSettings() {
        val attributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()
        exoPlayer.setAudioAttributes(attributes, settings.audioFocusEnabled)
        exoPlayer.setHandleAudioBecomingNoisy(settings.handleAudioNoisy)
        // ExoPlayer держит один MediaItem, поэтому REPEAT_ALL и Shuffle обрабатываем на уровне очереди.
        exoPlayer.repeatMode = if (settings.repeatMode == SettingsRepository.REPEAT_ONE) {
            Player.REPEAT_MODE_ONE
        } else {
            Player.REPEAT_MODE_OFF
        }
        exoPlayer.shuffleModeEnabled = false
    }

    fun release() {
        if (!released.compareAndSet(false, true)) return
        exoPlayer.removeListener(playerListener)
        stopPositionTracking()
        playJob?.cancel()
        relatedJob?.cancel()
        scope.cancel()
    }
}
