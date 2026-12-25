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
import android.text.SpannableString
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.graphics.drawable.GradientDrawable
import android.provider.Settings
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.animation.ValueAnimator
import android.widget.FrameLayout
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
    private var islandRoot: FrameLayout? = null
    private var islandPill: LinearLayout? = null
    private var islandTitle: TextView? = null
    private var islandState: TextView? = null
    private var islandExpandedBox: LinearLayout? = null
    private var islandBigTitle: TextView? = null
    private var islandChannel: TextView? = null
    private var islandLyric: TextView? = null
    private var islandPlayBtn: TextView? = null
    private var islandExpanded = false
    private var islandHiddenForId: String? = null

    private val tick = object : Runnable {
        override fun run() {
            refresh()
            handler.postDelayed(this, 1000)
        }
    }

    private val islandTick = object : Runnable {
        override fun run() {
            if (islandRoot != null) updateIsland()
            handler.postDelayed(this, 220)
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
        handler.post(islandTick)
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
        // Pulau harus diperbarui tiap tick: inilah yang memunculkan
        // Dynamic Island saat aplikasi keluar layar dan
        // menyembunyikannya saat aplikasi dibuka lagi. Tanpa
        // panggilan ini pulau tidak pernah muncul walau izin overlay
        // sudah diberikan (bug build 88).
        updateIsland()
    }

    // ---------- Dynamic Island ----------
    // Persis referensi pemilik (screenshot 25 Des 2026):
    // - Kecil: kapsul abu-abu kaca selebar ~68% layar di bawah jam,
    //   ikon gelombang di lingkaran hitam, baris lirik berjalan,
    //   titik-titik di kanan. Lirik yang tidak muat bergeser ke
    //   samping (marquee), dan kata-katanya muncul satu-satu
    //   mengikuti waktu baris liriknya, tidak langsung semua.
    // - Diketuk membesar selebar ~92% layar: gelombang, judul +
    //   artis, tombol prev/pause/next di kanan, satu baris lirik
    //   berjalan di bawahnya. Tidak ada baris tambahan lain supaya
    //   tidak kegedean seperti build 90.
    // Jendela overlay ukurannya tetap; yang berubah hanya lebar
    // kapsul di dalamnya. Mengubah ukuran jendela overlay saat
    // diketuk membuat pulau hilang di XOS (bug build 90), jadi
    // jalur itu tidak dipakai lagi.
    // Butuh izin "tampil di atas aplikasi lain" dari pengguna.

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun pillBg(radiusDp: Int, color: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radiusDp).toFloat()
            setColor(color)
            setStroke(dp(1), Color.argb(55, 255, 255, 255))
        }

    private fun islandText(
        sizeSp: Float,
        bold: Boolean = false,
        color: Int = Color.WHITE,
        marquee: Boolean = false,
    ): TextView = TextView(this).apply {
        textSize = sizeSp
        setTextColor(color)
        if (bold) typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
        if (marquee) {
            // Lirik tidak muat -> jalan/geser ke samping terus.
            ellipsize = TextUtils.TruncateAt.MARQUEE
            marqueeRepeatLimit = -1
            setHorizontallyScrolling(true)
            isSelected = true
        } else {
            ellipsize = TextUtils.TruncateAt.END
        }
    }

    private fun setIslandText(tv: TextView?, value: String) {
        if (tv == null || tv.text.toString() == value) return
        tv.text = value
        tv.isSelected = true
    }

    private fun waveBadge(sizeDp: Int): TextView = TextView(this).apply {
        text = "≋"
        textSize = if (sizeDp > 40) 22f else 16f
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        typeface = Typeface.DEFAULT_BOLD
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(Color.BLACK)
        }
        layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp))
    }

    private fun controlBtn(label: String, big: Boolean, onTap: () -> Unit): TextView =
        TextView(this).apply {
            text = label
            textSize = if (big) 15f else 18f
            setTextColor(if (big) Color.BLACK else Color.WHITE)
            gravity = Gravity.CENTER
            typeface = Typeface.DEFAULT_BOLD
            if (big) {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.WHITE)
                }
            }
            val size = dp(if (big) 42 else 36)
            layoutParams = LinearLayout.LayoutParams(size, size)
            setOnClickListener { onTap() }
        }

    private fun collapsedWidth(): Int =
        (resources.displayMetrics.widthPixels * 0.68f).toInt()

    private fun expandedWidth(): Int =
        (resources.displayMetrics.widthPixels * 0.92f).toInt()

    private fun buildIsland(): FrameLayout {
        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = pillBg(28, Color.argb(228, 56, 56, 61))
            setPadding(dp(9), dp(7), dp(13), dp(7))
            elevation = dp(12).toFloat()
            layoutParams = FrameLayout.LayoutParams(
                collapsedWidth(),
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL,
            )
        }
        islandPill = pill

        // Pulau kecil: gelombang + lirik berjalan satu-satu + titik.
        val headRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        headRow.addView(waveBadge(32))
        islandTitle = islandText(14f, bold = true, marquee = true).apply {
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(10) }
        }
        islandState = islandText(
            14f, bold = true, color = Color.argb(220, 255, 255, 255),
        ).apply {
            gravity = Gravity.END
            layoutParams = LinearLayout.LayoutParams(
                dp(30), LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { marginStart = dp(7) }
        }
        headRow.addView(islandTitle)
        headRow.addView(islandState)
        pill.addView(headRow)

        // Pulau membesar: judul + artis + kontrol, lirik di bawah.
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
            setPadding(dp(3), dp(9), dp(1), dp(3))
        }
        val topRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        topRow.addView(waveBadge(48))
        val titleCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f,
            ).apply { marginStart = dp(11) }
        }
        islandBigTitle = islandText(15f, bold = true)
        islandChannel = islandText(12f, color = Color.argb(190, 255, 255, 255))
        titleCol.addView(islandBigTitle)
        titleCol.addView(islandChannel)
        topRow.addView(titleCol)
        topRow.addView(controlBtn("‹‹", big = false) { MusicState.prev() })
        islandPlayBtn = controlBtn("❚❚", big = true) { MusicState.togglePlay() }
        topRow.addView(islandPlayBtn)
        topRow.addView(controlBtn("››", big = false) { MusicState.next() })
        box.addView(topRow)

        islandLyric = islandText(14f, bold = true, marquee = true).apply {
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { topMargin = dp(9) }
        }
        box.addView(islandLyric)
        islandExpandedBox = box
        pill.addView(box)

        pill.setOnClickListener { setIslandExpanded(!islandExpanded) }
        pill.setOnLongClickListener {
            islandHiddenForId = MusicState.current?.id
            hideIsland()
            true
        }

        return FrameLayout(this).apply { addView(pill) }
    }

    private fun islandParams(): WindowManager.LayoutParams =
        WindowManager.LayoutParams(
            expandedWidth(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            // Di bawah jam/status bar, seperti referensi.
            y = dp(34)
        }

    private fun setIslandExpanded(expanded: Boolean) {
        islandExpanded = expanded
        islandExpandedBox?.let { box ->
            box.visibility = if (expanded) View.VISIBLE else View.GONE
            if (expanded) {
                box.alpha = 0f
                box.animate().alpha(1f).setDuration(240).start()
            }
        }
        val pill = islandPill ?: return
        val from = pill.layoutParams.width
        val to = if (expanded) expandedWidth() else collapsedWidth()
        if (from != to) {
            ValueAnimator.ofInt(from, to).apply {
                duration = 240
                addUpdateListener { anim ->
                    val lp = pill.layoutParams
                    lp.width = anim.animatedValue as Int
                    pill.layoutParams = lp
                }
                start()
            }
        }
        updateIsland()
    }

    private fun hideIsland() {
        val root = islandRoot ?: return
        islandRoot = null
        islandPill = null
        islandExpanded = false
        runCatching { getSystemService(WindowManager::class.java)?.removeView(root) }
    }

    // Baris lirik saat ini + berapa kata yang sudah dinyanyikan.
    // Rentang waktunya dibatasi perkiraan durasi menyanyi baris itu
    // (sekitar 480ms per kata): tanpa batas ini, baris sebelum jeda
    // instrumen panjang kata-katanya merayap terlalu lambat lalu
    // selesai jauh sebelum baris berikutnya, terasa acak.
    private fun lyricProgress(): Pair<String, Int>? {
        val lines = LyricsState.synced
        if (lines.isEmpty()) return null
        var pos = MusicState.posMs + MusicState.lyricOffsetMs
        if (playing() && MusicState.posAt > 0L) {
            pos += (System.currentTimeMillis() - MusicState.posAt)
                .coerceIn(0L, 1500L)
        }
        val idx = lines.indexOfLast { it.timeMs <= pos }
        if (idx < 0) return null
        val line = lines[idx]
        val words = line.text.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
        if (words.size <= 1) return line.text to 1
        val rawSpan = (lines.getOrNull(idx + 1)?.timeMs ?: (line.timeMs + 4000L)) -
            line.timeMs
        val span = minOf(rawSpan, maxOf(1200L, words.size * 480L))
            .coerceAtLeast(800L)
        val progress = ((pos - line.timeMs).toFloat() / span).coerceIn(0f, 1f)
        val shown = (progress * words.size).toInt().coerceIn(1, words.size)
        return line.text to shown
    }

    // Tampilkan baris penuh sekali, lalu kata yang belum dinyanyikan
    // dibuat redup lewat span. Teksnya tidak diganti tiap kata,
    // jadi marquee lirik panjang tetap bergeser mulus dan kata
    // berikutnya tinggal menyala satu-satu.
    private fun applyLyric(tv: TextView?, prefix: String, line: String, shown: Int) {
        if (tv == null) return
        val full = prefix + line
        if (tv.tag != full) {
            tv.tag = full
            tv.text = SpannableString(full)
            tv.isSelected = true
        }
        val spannable = tv.text as? SpannableString ?: return
        spannable.getSpans(0, spannable.length, ForegroundColorSpan::class.java)
            .forEach { spannable.removeSpan(it) }
        var wordIndex = 0
        var i = prefix.length
        while (i < full.length) {
            if (full[i].isWhitespace()) {
                i++
                continue
            }
            var j = i
            while (j < full.length && !full[j].isWhitespace()) j++
            val alpha = if (wordIndex < shown) 255 else 85
            spannable.setSpan(
                ForegroundColorSpan(Color.argb(alpha, 255, 255, 255)),
                i, j, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            wordIndex++
            i = j
        }
        tv.invalidate()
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
        val lyric = lyricProgress()
        if (lyric != null) {
            applyLyric(islandTitle, "", lyric.first, lyric.second)
        } else {
            islandTitle?.tag = null
            setIslandText(islandTitle, t.title)
        }
        islandState?.text = if (playing()) {
            when ((System.currentTimeMillis() / 420L) % 3L) {
                0L -> "•"
                1L -> "••"
                else -> "•••"
            }
        } else {
            "❚❚"
        }
        if (islandExpanded) {
            setIslandText(islandBigTitle, t.title)
            setIslandText(islandChannel, t.channel)
            if (lyric != null) {
                applyLyric(islandLyric, "♪ ", lyric.first, lyric.second)
            } else {
                islandLyric?.tag = null
                setIslandText(
                    islandLyric,
                    if (LyricsState.loading) "Memuat lirik…"
                    else "Lirik tidak tersedia untuk lagu ini",
                )
            }
            islandPlayBtn?.text = if (playing()) "❚❚" else "▶"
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
