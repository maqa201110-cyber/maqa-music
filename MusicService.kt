package com.maqa.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.IBinder
import android.os.PowerManager

/** Bildirim / kulaklık tuşlarından gelen komutları eklentiye iletir. */
fun interface MediaCmd { fun on(cmd: String) }

object MusicBus {
    @JvmField var listener: MediaCmd? = null
    @JvmField var service: MusicService? = null
}

class MusicService : Service() {
    private var session: MediaSession? = null
    private var wl: PowerManager.WakeLock? = null
    private var title = ""
    private var artist = ""
    private var playing = true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        MusicBus.service = this
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager::class.java).createNotificationChannel(
                NotificationChannel(CHANNEL, "Müzik çalıyor", NotificationManager.IMPORTANCE_LOW)
            )
        }
        session = MediaSession(this, "MAQA Pro").apply {
            @Suppress("DEPRECATION") setFlags(MediaSession.FLAG_HANDLES_MEDIA_BUTTONS or MediaSession.FLAG_HANDLES_TRANSPORT_CONTROLS)
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = send("play")
                override fun onPause() = send("pause")
                override fun onStop() = send("pause")
                override fun onSkipToNext() = send("next")
                override fun onSkipToPrevious() = send("prev")
            })
            isActive = true
        }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maqa:play").apply { acquire(6 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val act = intent?.action
        when (act) {
            "prev", "next", "toggle" -> { send(act ?: ""); return START_NOT_STICKY }
            "close" -> { send("pause"); stopSelf(); return START_NOT_STICKY }
        }
        title = intent?.getStringExtra("title") ?: title
        artist = intent?.getStringExtra("artist") ?: artist
        playing = true
        show()
        return START_NOT_STICKY
    }

    fun update(t: String, a: String, p: Boolean) {
        title = t; artist = a; playing = p
        show()
    }

    private fun send(cmd: String) { MusicBus.listener?.on(cmd) }

    private fun act(icon: Int, label: String, action: String): Notification.Action {
        val pi = PendingIntent.getService(
            this, action.hashCode(), Intent(this, MusicService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(Icon.createWithResource("android", icon), label, pi).build()
    }

    private fun show() {
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist).build()
        )
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS
                )
                .setState(
                    if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    PlaybackState.PLAYBACK_POSITION_UNKNOWN, 1f
                ).build()
        )
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        @Suppress("DEPRECATION")
        val b: Notification.Builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(this, CHANNEL) else Notification.Builder(this)
        b.setSmallIcon(android.R.drawable.ic_media_play)
        b.setContentTitle(title)
        b.setContentText(artist)
        b.setContentIntent(open)
        b.setOnlyAlertOnce(true)
        b.setShowWhen(false)
        b.setVisibility(Notification.VISIBILITY_PUBLIC)
        b.addAction(act(android.R.drawable.ic_media_previous, "Önceki", "prev"))
        b.addAction(
            act(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Duraklat" else "Oynat", "toggle"
            )
        )
        b.addAction(act(android.R.drawable.ic_media_next, "Sonraki", "next"))
        b.addAction(act(android.R.drawable.ic_menu_close_clear_cancel, "Kapat", "close"))
        val style = Notification.MediaStyle().setShowActionsInCompactView(0, 1, 2)
        session?.let { style.setMediaSession(it.sessionToken) }
        b.setStyle(style)
        val n = b.build()
        if (Build.VERSION.SDK_INT >= 29) startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        else startForeground(1, n)
    }

    override fun onTaskRemoved(rootIntent: Intent?) { stopSelf() }

    override fun onDestroy() {
        MusicBus.service = null
        session?.isActive = false
        session?.release()
        wl?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object { private const val CHANNEL = "maqa" }
}
