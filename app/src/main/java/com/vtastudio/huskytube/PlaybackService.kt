package com.vtastudio.huskytube

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.support.v4.media.MediaMetadataCompat
import android.support.v4.media.session.MediaSessionCompat
import android.support.v4.media.session.PlaybackStateCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat

/**
 * Dịch vụ chạy nền: giữ app sống khi tắt màn hình, hiện thông báo
 * có nút Phát/Dừng/Tua và điều khiển trên màn hình khoá / tai nghe.
 */
class PlaybackService : Service() {

    companion object {
        var instance: PlaybackService? = null
        private const val CH = "husky_play"
        private const val ID = 7
        private const val A_PLAY = "play"
        private const val A_PAUSE = "pause"
        private const val A_BACK = "back10"
        private const val A_FWD = "fwd10"
        private const val A_STOP = "stop"
        const val A_TOGGLE = "toggle"
    }

    private lateinit var session: MediaSessionCompat
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var playing = false
    private var title = "HuskyTube"

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CH, "Phát nền", NotificationManager.IMPORTANCE_LOW)
            )
        }
        session = MediaSessionCompat(this, "HuskyTube").apply {
            setCallback(object : MediaSessionCompat.Callback() {
                override fun onPlay() = MainActivity.runJs("window.__vtaPlay&&__vtaPlay()")
                override fun onPause() = MainActivity.runJs("window.__vtaPause&&__vtaPause()")
                override fun onFastForward() = MainActivity.runJs("window.__vtaSeek&&__vtaSeek(10)")
                override fun onRewind() = MainActivity.runJs("window.__vtaSeek&&__vtaSeek(-10)")
                override fun onSkipToNext() = MainActivity.runJs("window.__vtaSeek&&__vtaSeek(10)")
                override fun onSkipToPrevious() = MainActivity.runJs("window.__vtaSeek&&__vtaSeek(-10)")
            })
            isActive = true
        }
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "HuskyTube:play").apply {
                setReferenceCounted(false); acquire()
            }
        @Suppress("DEPRECATION")
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "HuskyTube:wifi").apply {
                setReferenceCounted(false); acquire()
            }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra("title")?.let { if (it.isNotBlank()) title = it }
        when (intent?.action) {
            A_PLAY -> MainActivity.runJs("window.__vtaPlay&&__vtaPlay()")
            A_PAUSE -> MainActivity.runJs("window.__vtaPause&&__vtaPause()")
            A_TOGGLE -> MainActivity.runJs("window.__vtaToggle&&__vtaToggle()")
            A_BACK -> MainActivity.runJs("window.__vtaSeek&&__vtaSeek(-10)")
            A_FWD -> MainActivity.runJs("window.__vtaSeek&&__vtaSeek(10)")
            A_STOP -> {
                MainActivity.runJs("window.__vtaPause&&__vtaPause()")
                stopSelf(); return START_NOT_STICKY
            }
        }
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK else 0
        ServiceCompat.startForeground(this, ID, build(), type)
        return START_NOT_STICKY
    }

    /** Gọi khi video phát/dừng hoặc đổi bài. */
    fun update(isPlaying: Boolean, newTitle: String) {
        playing = isPlaying
        if (newTitle.isNotBlank()) title = newTitle
        getSystemService(NotificationManager::class.java).notify(ID, build())
    }

    private fun pi(action: String, code: Int): PendingIntent =
        PendingIntent.getService(
            this, code, Intent(this, PlaybackService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )

    private fun build(): android.app.Notification {
        session.setMetadata(
            MediaMetadataCompat.Builder()
                .putString(MediaMetadataCompat.METADATA_KEY_TITLE, title)
                .putString(MediaMetadataCompat.METADATA_KEY_ARTIST, "HuskyTube • VTA Studio")
                .build()
        )
        session.setPlaybackState(
            PlaybackStateCompat.Builder()
                .setActions(
                    PlaybackStateCompat.ACTION_PLAY or PlaybackStateCompat.ACTION_PAUSE or
                        PlaybackStateCompat.ACTION_PLAY_PAUSE or PlaybackStateCompat.ACTION_FAST_FORWARD or
                        PlaybackStateCompat.ACTION_REWIND or PlaybackStateCompat.ACTION_SKIP_TO_NEXT or
                        PlaybackStateCompat.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(
                    if (playing) PlaybackStateCompat.STATE_PLAYING else PlaybackStateCompat.STATE_PAUSED,
                    PlaybackStateCompat.PLAYBACK_POSITION_UNKNOWN, 1f
                )
                .build()
        )

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(if (playing) "Đang phát" else "Sẵn sàng phát nền")
            .setContentIntent(open)
            .setOngoing(playing)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_media_rew, "Lùi 10s", pi(A_BACK, 1))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Dừng" else "Phát",
                pi(if (playing) A_PAUSE else A_PLAY, 2)
            )
            .addAction(android.R.drawable.ic_media_ff, "Tới 10s", pi(A_FWD, 3))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Tắt", pi(A_STOP, 4))
            .setStyle(
                androidx.media.app.NotificationCompat.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .build()
    }

    override fun onDestroy() {
        instance = null
        session.isActive = false
        session.release()
        wake?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }
}
