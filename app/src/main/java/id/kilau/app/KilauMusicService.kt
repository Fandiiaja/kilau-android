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
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import java.net.URL
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import androidx.compose.ui.graphics.asImageBitmap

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

        // Mengembalikan false kalau sistem menolak start dari background,
        // supaya pemanggil bisa memberi tahu pengguna alih-alih diam.
        fun start(ctx: Context): Boolean =
            runCatching { ctx.startForegroundService(Intent(ctx, KilauMusicService::class.java)) }.isSuccess

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, KilauMusicService::class.java))
        }
    }

    private lateinit var nm: NotificationManager
    private lateinit var session: MediaSession
    private val handler = Handler(Looper.getMainLooper())
    private var endedTicks = 0
    private var lastTrackId: String? = null
    private var lastPos = -1L
    private var stuckTicks = 0
    private var wl: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    @Volatile private var artId: String? = null
    @Volatile private var art: Bitmap? = null
    private val scope = CoroutineScope(Dispatchers.Main + Job())
    private var lyricFetchId: String? = null
    private var lyricFetchWithDur = false
    // Dynamic Island: pulau melayang di atas aplikasi lain.
    private var islandRoot: LinearLayout? = null
    private var islandCover: ImageView? = null
    private var islandTitle: TextView? = null
    private var islandState: TextView? = null
    private var islandExpandedBox: LinearLayout? = null
    private var islandBigTitle: TextView? = null
    private var islandChannel: TextView? = null
    private var islandLyric: TextView? = null
    private var islandNextLyric: TextView? = null
    private var islandPlayBtn: TextView? = null
    private var islandTime: TextView? = null
    private var islandExpanded = false
    private var islandHiddenForId: String? = null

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
                override fun onPlay() = MusicState.resume()
                override fun onPause() =
                    MusicState.pause("jeda dari sistem/headset/notifikasi (MediaSession)")
                override fun onSkipToNext() = MusicState.next()
                override fun onSkipToPrevious() = MusicState.prev()
                override fun onSeekTo(pos: Long) = MusicState.seekTo(pos / 1000.0)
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
        hideIsland()
        scope.cancel()
        endedTicks = 0
        releaseLocks()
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
        if (t == null) {
            artId = null
            art = null
            return
        }
        if (t.id == artId) return
        // Ganti lagu: art lama dibersihkan SEKETIKA (diganti cache lagu
        // baru bila ada, atau kosong), tidak menunggu unduhan selesai —
        // notifikasi/MediaSession tidak boleh menampilkan cover lagu
        // sebelumnya. refresh() memanggil loadArt sebelum
        // updateSessionMetadata, jadi metadata ikut bersih di tick sama.
        artId = t.id
        art = cachedArt(t)
        val hasHq = thumbCache.containsKey("https://i.ytimg.com/vi/${t.id}/hqdefault.jpg") ||
            thumbCache.containsKey("https://i.ytimg.com/vi/${t.id}/maxresdefault.jpg")
        if (hasHq && art != null) return
        Thread {
            val b = runCatching {
                URL("https://i.ytimg.com/vi/${t.id}/hqdefault.jpg").openStream()
                    .use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
            // Simpan ke cache app juga, supaya cover di layar ikut cepat.
            if (b != null) {
                thumbCache["https://i.ytimg.com/vi/${t.id}/hqdefault.jpg"] =
                    b.asImageBitmap()
            }
            // Hanya pasang kalau lagu ini masih yang diputar; unduhan
            // lagu lama yang selesai belakangan tidak boleh menimpa.
            if (t.id == artId && MusicState.current?.id == t.id && b != null) {
                art = b
                handler.post {
                    if (::nm.isInitialized && ::session.isInitialized &&
                        MusicState.current?.id == t.id
                    ) {
                        updateSessionMetadata(MusicState.current)
                        nm.notify(NID, buildNotif())
                    }
                }
            }
        }.start()
    }

    private fun releaseLocks() {
        runCatching { wl?.release() }
        wl = null
        runCatching { wifiLock?.release() }
        wifiLock = null
    }

    // Tahan CPU & Wi-Fi saat lagu muter supaya perangkat agresif (MIUI dkk.)
    // tidak membekukan proses atau jaringan ketika layar mati.
    private fun syncWake() {
        // wantPlay ikut dihitung: saat WebView auto-pause sesaat dan
        // pemulihan otomatis sedang menunggu, wake/wifi lock jangan
        // dilepas dulu — XOS bisa membekukan proses di celah itu.
        if (playing() || MusicState.wantPlay) {
            if (wl == null) {
                wl = getSystemService(PowerManager::class.java)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "kilau:music")
                    .apply { setReferenceCounted(false) }
                runCatching { wl?.acquire(4 * 60 * 60 * 1000L) }
            }
            if (wifiLock == null) {
                val mode = if (Build.VERSION.SDK_INT >= 29) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    @Suppress("DEPRECATION")
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = applicationContext.getSystemService(WifiManager::class.java)
                    ?.createWifiLock(mode, "kilau:music_wifi")
                    ?.apply { setReferenceCounted(false) }
                runCatching { wifiLock?.acquire() }
            }
        } else {
            releaseLocks()
        }
    }

    // Baris lirik yang sedang dinyanyikan, mengikuti posisi lagu +
    // offset timing pilihan pengguna. Null bila lirik tersinkron
    // belum ada / lagu belum sampai baris pertama.
    private fun currentLyric(): String? {
        val lines = LyricsState.synced
        if (lines.isEmpty()) return null
        var pos = MusicState.posMs + MusicState.lyricOffsetMs
        if (playing() && MusicState.posAt > 0L) {
            pos += (System.currentTimeMillis() - MusicState.posAt)
                .coerceIn(0L, 1500L)
        }
        val idx = lines.indexOfLast { it.timeMs <= pos }
        if (idx < 0) return null
        return lines[idx].text.takeIf { it.isNotBlank() }
    }

    private fun nextLyric(): String? {
        val lines = LyricsState.synced
        if (lines.isEmpty()) return null
        var pos = MusicState.posMs + MusicState.lyricOffsetMs
        if (playing() && MusicState.posAt > 0L) {
            pos += (System.currentTimeMillis() - MusicState.posAt)
                .coerceIn(0L, 1500L)
        }
        val idx = lines.indexOfLast { it.timeMs <= pos }
        return lines.getOrNull(idx + 1)?.text?.takeIf { it.isNotBlank() }
    }

    // Lirik harus tetap termuat walau pengguna langsung keluar
    // aplikasi tanpa membuka Now Playing: service yang memicunya.
    private fun ensureLyrics(t: Track?) {
        if (t == null) return
        val withDur = MusicState.durS > 0.0
        if (lyricFetchId == t.id && (lyricFetchWithDur || !withDur)) return
        lyricFetchId = t.id
        lyricFetchWithDur = withDur
        scope.launch { LyricsState.fetch(t, MusicState.durS) }
    }

    private fun updateSessionMetadata(t: Track?) {
        val lyric = currentLyric()
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, t?.title ?: "")
                .putString(MediaMetadata.METADATA_KEY_ARTIST, t?.channel ?: "")
                .putString(MediaMetadata.METADATA_KEY_ALBUM, t?.channel ?: "")
                .putString(
                    MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE,
                    lyric ?: (t?.channel ?: ""),
                )
                .putString(
                    MediaMetadata.METADATA_KEY_DISPLAY_DESCRIPTION,
                    lyric ?: "",
                )
                .putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, art)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, (MusicState.durS * 1000).toLong())
                .build()
        )
    }

    private fun buildNotif(): Notification {
        val t = MusicState.current
        val playing = playing()
        val posS = (MusicState.posMs / 1000).toInt()
        val durS = MusicState.durS.toInt()
        loadArt(t)
        ensureLyrics(t)
        val lyric = currentLyric()
        val next = nextLyric()
        return Notification.Builder(this, CH)
            .setContentTitle(t?.title ?: "Gabsy")
            .setContentText(
                when {
                    lyric != null && next != null -> "♪ $lyric\n$next"
                    lyric != null -> "♪ $lyric"
                    else -> t?.channel ?: ""
                }
            )
            .setSubText(if (lyric != null) t?.channel else null)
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
        // Pemutar sudah tidak ada (activity dimatikan) -> tidak ada
        // yang bisa diputar, tutup service.
        if (MusicState.current == null ||
            (!MusicState.usingDirect && MusicState.web == null && !MusicState.isLoadActive())
        ) {
            quit()
            return
        }
        // Lagu berakhir dan tidak ada antrian berikutnya -> selesai sendiri.
        // Tapi kalau pengguna masih ingin memutar (wantPlay), beri waktu
        // lebih lama: antrian radio mungkin sedang mengambil lagu
        // berikutnya. Quit terlalu cepat lalu mencoba start lagi dari
        // background adalah jalur yang ditolak Android 13 / XOS,
        // sehingga musik mati total saat keluar app.
        endedTicks = if (MusicState.pState == 0) endedTicks + 1 else 0
        if (endedTicks >= if (MusicState.wantPlay) 15 else 3) {
            quit()
            return
        }
        val t = MusicState.current
        if (t?.id != lastTrackId) {
            lastTrackId = t?.id
            stuckTicks = 0
            lastPos = -1L
        }
        syncWake()
        loadArt(t)
        updateSessionMetadata(t)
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
                        PlaybackState.ACTION_SEEK_TO or PlaybackState.ACTION_STOP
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


    // ---------- Dynamic Island ----------
    // Lirik di notifikasi tidak tampil di XOS, jadi penggantinya
    // pulau melayang (overlay) di bagian atas layar saat aplikasi
    // di luar. Kecil: cover + judul. Diketuk: membesar menampilkan
    // judul, lirik yang sedang dinyanyikan + baris berikutnya, dan
    // tombol lagu sebelumnya / putar-jeda / lagu berikutnya.
    // Lirik hanya tampil saat pulau membesar sepenuhnya.
    // Butuh izin "tampil di atas aplikasi lain" dari pengguna.

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pillBg(radiusDp: Int, color: Int = Color.BLACK): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            setStroke(dp(1), Color.argb(70, 255, 255, 255))
        }

    private fun islandText(
        sizeSp: Float,
        bold: Boolean = false,
        color: Int = Color.WHITE,
    ): TextView = TextView(this).apply {
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private fun controlBtn(label: String, big: Boolean, onTap: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = if (big) 20f else 16f
            setTextColor(if (big) Color.BLACK else Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(if (big) Color.WHITE else Color.argb(45, 255, 255, 255))
            }
            val size = dp(if (big) 54 else 44)
            layoutParams = LinearLayout.LayoutParams(size, size).apply {
                marginStart = dp(10)
                marginEnd = dp(10)
            }
            setOnClickListener { onTap() }
        }

    private fun buildIsland(): LinearLayout {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(28)
            setPadding(dp(12), dp(9), dp(12), dp(9))
            elevation = dp(10).toFloat()
        }
        // Baris kecil: cover + judul + status.
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        islandCover = ImageView(this).apply {
            layoutParams = LinearLayout.LayoutParams(dp(34), dp(34))
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = pillBg(10, Color.DKGRAY)
            clipToOutline = true
        }
        islandTitle = islandText(13f, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(dp(150), LinearLayout.LayoutParams.WRAP_CONTENT)
                .apply { marginStart = dp(10) }
        }
        islandState = islandText(14f, bold = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(8) }
        }
        headRow.addView(islandCover)
        headRow.addView(islandTitle)
        headRow.addView(islandState)
        headRow.setOnClickListener { setIslandExpanded(!islandExpanded) }
        headRow.setOnLongClickListener {
            islandHiddenForId = MusicState.current?.id
            hideIsland()
            true
        }
        root.addView(headRow)

        // Bagian membesar: judul besar, channel, lirik, kontrol.
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(4), dp(10), dp(4), dp(2))
        }
        islandBigTitle = islandText(17f, bold = true).apply {
            maxLines = 2
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        islandChannel = islandText(12f, color = Color.argb(180, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            )
        }
        islandLyric = islandText(16f, bold = true).apply {
            maxLines = 2
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(12) }
        }
        islandNextLyric = islandText(13f, color = Color.argb(160, 255, 255, 255)).apply {
            maxLines = 2
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(4) }
        }
        islandTime = islandText(11f, color = Color.argb(150, 255, 255, 255)).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(10) }
        }
        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        controls.addView(controlBtn("‹‹", big = false) { MusicState.prev() })
        islandPlayBtn = controlBtn("❚❚", big = true) { MusicState.togglePlay() }
        controls.addView(islandPlayBtn)
        controls.addView(controlBtn("››", big = false) { MusicState.next() })
        val hideBtn = islandText(11f, color = Color.argb(150, 255, 255, 255)).apply {
            text = "Tekan lama pulau untuk menyembunyikan"
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(8) }
        }
        box.addView(islandBigTitle)
        box.addView(islandChannel)
        box.addView(islandLyric)
        box.addView(islandNextLyric)
        box.addView(islandTime)
        box.addView(controls)
        box.addView(hideBtn)
        islandExpandedBox = box
        root.addView(box)
        return root
    }

    private fun islandParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            if (islandExpanded) dp(340) else WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = dp(10)
        }

    private fun setIslandExpanded(expanded: Boolean) {
        islandExpanded = expanded
        islandExpandedBox?.visibility = if (expanded) View.VISIBLE else View.GONE
        val root = islandRoot ?: return
        runCatching {
            getSystemService(WindowManager::class.java)
                ?.updateViewLayout(root, islandParams())
        }
        root.alpha = 0.4f
        root.scaleX = 0.92f
        root.scaleY = 0.92f
        root.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(220).start()
        updateIsland()
    }

    private fun hideIsland() {
        val root = islandRoot ?: return
        islandRoot = null
        islandExpanded = false
        runCatching { getSystemService(WindowManager::class.java)?.removeView(root) }
    }

    private fun fmtTime(ms: Long): String {
        val total = (ms / 1000).coerceAtLeast(0)
        return "%d:%02d".format(total / 60, total % 60)
    }

    private fun updateIsland() {
        val t = MusicState.current
        val shouldShow = t != null &&
            !MusicState.appInForeground &&
            islandHiddenForId != t.id &&
            Settings.canDrawOverlays(this)
        if (!shouldShow) {
            if (islandRoot != null) hideIsland()
            return
        }
        if (islandRoot == null) {
            val root = buildIsland()
            val added = runCatching {
                getSystemService(WindowManager::class.java)
                    ?.addView(root, islandParams())
            }.isSuccess
            if (!added) return
            islandRoot = root
            root.alpha = 0f
            root.animate().alpha(1f).setDuration(250).start()
        }
        ensureLyrics(t)
        islandTitle?.text = t.title
        islandState?.text = if (playing()) "♪" else "❚❚"
        if (art != null) islandCover?.setImageBitmap(art)
        if (islandExpanded) {
            islandBigTitle?.text = t.title
            islandChannel?.text = t.channel
            islandLyric?.text = currentLyric()?.let { "♪ $it" }
                ?: if (LyricsState.loading) "Memuat lirik…" else "Lirik tidak tersedia untuk lagu ini"
            islandNextLyric?.text = nextLyric() ?: ""
            islandPlayBtn?.text = if (playing()) "❚❚" else "▶"
            islandTime?.text =
                "${fmtTime(MusicState.posMs)} / ${fmtTime((MusicState.durS * 1000).toLong())}"
        }
    }

    private fun quit() {
        hideIsland()
        MusicState.pause("pemutar dihentikan (service ditutup)")
        endedTicks = 0
        releaseLocks()
        nm.cancel(NID)
        stopSelf()
    }
}
