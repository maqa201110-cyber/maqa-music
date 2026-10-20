package com.maqa.pro

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.util.Size

/** Bildirim / kilit ekranı / kulaklık tuşlarından gelen komutları eklentiye iletir. */
fun interface MediaCmd { fun on(cmd: String) }

object MusicBus {
    @JvmField var listener: MediaCmd? = null
    @JvmField var service: MusicService? = null
}

class MusicService : Service() {
    private var session: MediaSession? = null
    private var wl: PowerManager.WakeLock? = null
    private val ui = Handler(Looper.getMainLooper())
    private var title = ""
    private var artist = ""
    private var playing = true
    private var fav = false
    private var pos = 0L
    private var dur = 0L
    private var speed = 1f
    private var uri = ""
    private var art = ""
    private var artKey = ""
    private var bmp: Bitmap? = null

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
                override fun onSeekTo(pos: Long) = send("seek:$pos")
                override fun onCustomAction(action: String, extras: Bundle?) {
                    when (action) {
                        "fav" -> send("fav")
                        "close" -> { send("pause"); stopSelf() }
                    }
                }
            })
            isActive = true
        }
        val pm = getSystemService(POWER_SERVICE) as PowerManager
        wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maqa:play").apply { acquire(6 * 60 * 60 * 1000L) }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val a = intent?.action
        when (a) {
            "prev", "next", "toggle", "fav" -> { send(a ?: ""); return START_NOT_STICKY }
            "close" -> { send("pause"); stopSelf(); return START_NOT_STICKY }
        }
        update(
            intent?.getStringExtra("title") ?: title, intent?.getStringExtra("artist") ?: artist, true,
            intent?.getIntExtra("pos", 0) ?: 0, intent?.getIntExtra("dur", 0) ?: 0,
            intent?.getFloatExtra("spd", 1f) ?: 1f, intent?.getBooleanExtra("fav", false) ?: false,
            intent?.getStringExtra("uri") ?: "", intent?.getStringExtra("art") ?: ""
        )
        return START_NOT_STICKY
    }

    fun update(t: String, a: String, p: Boolean, ps: Int, d: Int, sp: Float, f: Boolean, u: String, ar: String) {
        title = t; artist = a; playing = p; pos = ps.toLong(); dur = d.toLong(); speed = sp; fav = f
        val key = "$u|$ar"
        if (key != artKey) { artKey = key; bmp = null; uri = u; art = ar; loadArt(key) }
        show()
    }

    /** Albüm kapağını arka planda yükle, gelince bildirimi yenile. */
    private fun loadArt(key: String) {
        val u = uri
        val ar = art
        Thread {
            var b: Bitmap? = null
            try {
                if (Build.VERSION.SDK_INT >= 29 && u.isNotEmpty()) b = contentResolver.loadThumbnail(Uri.parse(u), Size(512, 512), null)
            } catch (e: Exception) { }
            if (b == null && ar.isNotEmpty()) {
                try { b = contentResolver.openInputStream(Uri.parse(ar))?.use { BitmapFactory.decodeStream(it) } } catch (e: Exception) { }
            }
            ui.post { if (artKey == key) { bmp = b; show() } }
        }.start()
    }

    private fun send(cmd: String) { MusicBus.listener?.on(cmd) }

    private fun act(icon: Icon, label: String, action: String): Notification.Action {
        val pi = PendingIntent.getService(
            this, action.hashCode(), Intent(this, MusicService::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return Notification.Action.Builder(icon, label, pi).build()
    }

    private fun sys(id: Int) = Icon.createWithResource("android", id)
    private fun mine(id: Int) = Icon.createWithResource(this, id)

    private fun show() {
        session?.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, artist)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, dur)
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, bmp).build()
        )
        session?.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or PlaybackState.ACTION_SEEK_TO
                )
                .setState(if (playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED, pos, if (playing) speed else 0f)
                .addCustomAction(PlaybackState.CustomAction.Builder("fav", "Favori", if (fav) R.drawable.ic_heart_on else R.drawable.ic_heart).build())
                .addCustomAction(PlaybackState.CustomAction.Builder("close", "Kapat", R.drawable.ic_close).build())
                .build()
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
        b.setLargeIcon(bmp)
        b.setContentIntent(open)
        b.setOnlyAlertOnce(true)
        b.setShowWhen(false)
        b.setVisibility(Notification.VISIBILITY_PUBLIC)
        b.addAction(act(mine(if (fav) R.drawable.ic_heart_on else R.drawable.ic_heart), "Favori", "fav"))
        b.addAction(act(sys(android.R.drawable.ic_media_previous), "Önceki", "prev"))
        b.addAction(
            act(
                sys(if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play),
                if (playing) "Duraklat" else "Oynat", "toggle"
            )
        )
        b.addAction(act(sys(android.R.drawable.ic_media_next), "Sonraki", "next"))
        b.addAction(act(mine(R.drawable.ic_close), "Kapat", "close"))
        val style = Notification.MediaStyle().setShowActionsInCompactView(1, 2, 3)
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
