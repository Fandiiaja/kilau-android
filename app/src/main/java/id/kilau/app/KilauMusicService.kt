package id.kilau.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import java.net.URL

/**
 * Foreground service (mediaPlayback) yang menjaga musik tetap bunyi saat
 * aplikasi keluar dari layar. WebView pemutar tetap hidup di proses yang
 * sama; service ini hanya memastikan sistem tidak membekukan proses dan
 * menampilkan notifikasi + kontrol media (lock screen).
 */
class KilauMusicService : Service() {

    companion object {
        private const val CH = "kilau_music"
        private const val NID = 1

        fun start(ctx: Context) {
            runCatching { ctx.startForegroundService(Intent(ctx, KilauMusicService::class.java)) }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KilauMusicService::class.java))
        }
    }

    private lateinit var nm: NotificationManager
    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private var endedTicks = 0
    private var lastPos = -1L
    private var stuckTicks = 0
    private var wl: PowerManager.WakeLock? = null
    private var artId: String? = null
    private var art: Bitmap? = null

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onCreate() {
        super.onCreate()
        nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "Pemutar Musik", NotificationManager.IMPORTANCE_LOW)
        )
        session = MediaSession(this, "KilauMusic").apply {
            isActive = true
            setCallback(object : MediaSession.Callback() {
                override fun onPlay() = MusicState.togglePlay()
                override fun onPause() = MusicState.togglePlay()
                override fun onSkipToNext() = MusicState.next()
                override fun onSkipToPrevious() = MusicState.prev()
                override fun onStop() = quit()
            })
            setSessionActivity(openApp())
        }
        startMe()
        handler.post(tick)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            "toggle" -> MusicState.togglePlay()
            "next" -> MusicState.next()
            "prev" -> MusicState.prev()
            "stop" -> quit()
            else -> startMe()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        endedTicks = 0
        runCatching { wl?.release() }
        wl = null
        handler.removeCallbacksAndMessages(null)
        if (::session.isInitialized) {
            session.isActive = false
            session.release()
        }
        super.onDestroy()
    }

    // ---------- notifikasi & sesi ----------

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun pi(action: String): PendingIntent = PendingIntent.getService(
        this, action.hashCode(),
        Intent(this, KilauMusicService::class.java).setAction(action),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun startMe() {
        val n = buildNotif()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NID, n)
        }
    }

    private fun playing(): Boolean = MusicState.pState == 1 || MusicState.pState == 3

    // Cover notifikasi: pakai cache app dulu (instan saat ganti lagu),
    // lalu unduh versi hqdefault di thread belakang untuk memperjelas.
    private fun loadArt(t: Track?) {
        if (t == null || t.id == artId) return
        artId = t.id
        art = cachedArt(t)
        Thread {
            val b = runCatching {
                URL("https://i.ytimg.com/vi/${t.id}/hqdefault.jpg").openStream()
                    .use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            if (t.id == artId && b != null) {
                art = b
                handler.post { if (::nm.isInitialized) nm.notify(NID, buildNotif()) }
            }
        }.start()
    }

    // Tahan CPU saat lagu muter supaya perangkat agresif (MIUI dkk.)
    // tidak membekukan proses ketika layar mati.
    private fun syncWake() {
        if (playing()) {
            if (wl == null) {
                wl = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kilau:music")
                    .apply { setReferenceCounted(false) }
                runCatching { wl?.acquire(4 * 60 * 60 * 1000L) }
            }
        } else {
            runCatching { wl?.release() }
            wl = null
        }
    }

    private fun buildNotif(): Notification {
        val t = MusicState.current
        val playing = playing()
        val posS = (MusicState.posMs / 1000).toInt()
        val durS = MusicState.durS.toInt()
        loadArt(t)
        return Notification.Builder(this, CH)
            .setContentTitle(t?.title ?: "Gabsy")
            .setContentText(t?.channel ?: "")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setLargeIcon(art)
            .setContentIntent(openApp())
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setDeleteIntent(pi("stop"))
            .setProgress(if (durS > 0) durS else 100, posS, durS <= 0)
            .setStyle(
                Notification.MediaStyle()
                    .setMediaSession(session.sessionToken)
                    .setShowActionsInCompactView(0, 1, 2)
            )
            .addAction(android.R.drawable.ic_media_previous, "Sebelumnya", pi("prev"))
            .addAction(
                if (playing) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                if (playing) "Jeda" else "Putar",
                pi("toggle")
            )
            .addAction(android.R.drawable.ic_media_next, "Berikutnya", pi("next"))
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Tutup", pi("stop"))
            .build()
    }

    private fun refresh() {
        // Pemutar WebView sudah tidak ada (activity dimatikan) -> tidak ada
        // yang bisa diputar, tutup service.
        if (MusicState.current == null || MusicState.web == null) {
            quit()
            return
        }
        // Lagu berakhir dan tidak ada antrian berikutnya -> selesai sendiri.
        endedTicks = if (MusicState.pState == 0) endedTicks + 1 else 0
        if (endedTicks >= 3) {
            quit()
            return
        }
        val t = MusicState.current
        syncWake()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t?.title ?: "")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t?.channel ?: "")
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, (MusicState.durS * 1000).toLong())
                .build()
        )
        // Deteksi macet: posisi tidak maju padahal "memutar" → tampilkan
        // sebagai buffering dengan speed 0 supaya posisi di notifikasi
        // tidak diekstrapolasi sistem (tidak "bohong muter").
        val frozen = playing() && MusicState.posMs == lastPos
        stuckTicks = if (frozen) stuckTicks + 1 else 0
        lastPos = MusicState.posMs
        val stalled = stuckTicks >= 3
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_SKIP_TO_NEXT or PlaybackState.ACTION_SKIP_TO_PREVIOUS or
                        PlaybackState.ACTION_STOP
                )
                .setState(
                    when {
                        !playing() -> PlaybackState.STATE_PAUSED
                        stalled -> PlaybackState.STATE_BUFFERING
                        else -> PlaybackState.STATE_PLAYING
                    },
                    MusicState.posMs, if (stalled) 0f else 1f
                )
                .build()
        )
        nm.notify(NID, buildNotif())
    }

    private fun quit() {
        if (playing()) MusicState.togglePlay()
        endedTicks = 0
        nm.cancel(NID)
        stopSelf()
    }
}
