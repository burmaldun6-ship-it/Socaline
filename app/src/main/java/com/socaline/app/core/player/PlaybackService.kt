package com.socaline.app.core.player

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.socaline.app.R
import com.socaline.app.SocalineApp

class PlaybackService : MediaSessionService() {
    private var mediaSession: MediaSession? = null
    private val player get() = SocalineApp.exoPlayer

    @UnstableApi
    override fun onCreate() {
        super.onCreate()
        mediaSession = MediaSession.Builder(this, player)
            .build()
        // КРИТИЧНО: startForegroundService() обязан перейти в foreground за 5 секунд
        // (иначе система убивает процесс с ForegroundServiceDidNotStartInTimeException).
        // Media3 вызывает startForeground только при фактическом старте воспроизведения,
        // а resolveStreamUrl может тянуть дольше 5 секунд (первый запуск, разрешение
        // client_id). Поэтому ставим "тихую" заглушку уведомления сразу, media3 затем
        // заменит её полноценной уведомлением плеера (тот же id = 1000).
        startForegroundPlaceholder()
    }

    private fun startForegroundPlaceholder() {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            manager.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    getString(R.string.notification_channel_playback),
                    NotificationManager.IMPORTANCE_LOW
                )
            )
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Socaline") // имя приложения захардкожено в манифесте (android:label)
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()
        // Тип mediaPlayback обязателен на Android 10+ (объявлен в манифесте).
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
            } else {
                0
            }
        )
    }

    @UnstableApi
    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val sessionPlayer = mediaSession?.player
        if (sessionPlayer == null || !sessionPlayer.playWhenReady || sessionPlayer.mediaItemCount == 0) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        mediaSession?.release()
        mediaSession = null
        super.onDestroy()
    }

    private companion object {
        const val CHANNEL_ID = "socaline_playback"
        // Совпадает с DefaultMediaNotificationProvider.NOTIFICATION_ID — media3
        // обновит нашу заглушку настоящим уведомлением воспроизведения.
        const val NOTIFICATION_ID = 1000
    }
}
