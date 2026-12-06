package com.socaline.app

import android.app.Application
import android.util.Log
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.util.Logger
import com.socaline.app.core.logging.AppLogger
import com.socaline.app.core.lyrics.LyricsEngine
import com.socaline.app.core.network.HttpProvider
import com.socaline.app.core.player.PlayerController
import com.socaline.app.core.soundcloud.SoundCloudClient
import com.socaline.app.core.soundcloud.SoundCloudParser
import com.socaline.app.core.storage.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File
import java.util.concurrent.TimeUnit

class SocalineApp : Application(), ImageLoaderFactory {
    companion object {
        lateinit var instance: SocalineApp
            private set
        lateinit var exoPlayer: ExoPlayer
            private set
        lateinit var scClient: SoundCloudClient
            private set
        lateinit var playerController: PlayerController
            private set
        lateinit var lyricsEngine: LyricsEngine
            private set

        val sharedHttpClient: okhttp3.OkHttpClient by lazy {
            HttpProvider.client(instance)
        }

        val downloadHttpClient: okhttp3.OkHttpClient by lazy {
            sharedHttpClient.newBuilder()
                .callTimeout(120, TimeUnit.SECONDS)
                .build()
        }
    }

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @UnstableApi
    override fun onCreate() {
        super.onCreate()
        if (isCrashProcess()) return
        instance = this
        AppLogger.init(this)

        val settings = SettingsRepository(this)
        val bufferMs = settings.audioBufferMs
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                bufferMs,
                (bufferMs * 2).coerceAtMost(30000),
                bufferMs.coerceAtMost(1500),
                bufferMs.coerceAtMost(2500)
            )
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .setUsage(C.USAGE_MEDIA)
            .build()

        val shared = sharedHttpClient
        val mediaSourceFactory = DefaultMediaSourceFactory(OkHttpDataSource.Factory(shared))
        exoPlayer = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, settings.audioFocusEnabled)
            .setHandleAudioBecomingNoisy(settings.handleAudioNoisy)
            .build()

        scClient = SoundCloudClient(
            parser = SoundCloudParser(shared, settings),
            client = shared,
            cacheDir = cacheDir
        )
        playerController = PlayerController(this, exoPlayer, scClient)
        lyricsEngine = LyricsEngine(
            this,
            shared.newBuilder()
                .connectTimeout(8, TimeUnit.SECONDS)
                .readTimeout(8, TimeUnit.SECONDS)
                .build()
        )

        appScope.launch {
            scClient.prewarmClientId()
        }
    }

    private fun isCrashProcess(): Boolean = try {
        File("/proc/self/cmdline").readBytes().toString(Charsets.UTF_8)
            .substringBefore('\u0000').endsWith(":crash")
    } catch (_: Exception) {
        false
    }

    override fun newImageLoader(): ImageLoader = ImageLoader.Builder(this)
        .okHttpClient(sharedHttpClient)
        .crossfade(true)
        // Перф: URL обложек SoundCloud неизменяемы (содержимое зафиксировано за URL),
        // поэтому заголовки CDN можно игнорировать — повторная прокрутка лент
        // отдает картинки из дискового кэша мгновенно, без повторных загрузок.
        .respectCacheHeaders(false)
        .logger(object : Logger {
            override var level: Int = Log.WARN

            override fun log(tag: String, priority: Int, message: String?, throwable: Throwable?) {
                if (priority < Log.WARN) return
                val safe = AppLogger.redact(message.orEmpty())
                when (priority) {
                    Log.ERROR -> AppLogger.e("Coil", safe, throwable)
                    else -> AppLogger.w("Coil", safe)
                }
            }
        })
        .build()
}
