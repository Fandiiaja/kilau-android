package id.kilau.app

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.text.Html
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Track(val id: String, val title: String, val channel: String, val thumb: String)

data class Shelf(val title: String, val tracks: List<Track>)

class LyricLine(val timeMs: Long, val text: String)

private const val API = "https://music.youtube.com/youtubei/v1/"
private const val IT_CLIENT = "WEB_REMIX"
private const val IT_VERSION = "1.20220606.03.00"
private const val IT_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/74.0.3729.157 Safari/537.36"

private fun httpGet(u: String, ua: String = "gabsy-app"): String {
    val c = URL(u).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", ua)
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        return stream?.bufferedReader()?.use { it.readText() } ?: ""
    } finally {
        c.disconnect()
    }
}

private fun JSONObject.str(k: String): String = if (isNull(k)) "" else optString(k, "")

private fun clean(s: String): String = Html.fromHtml(s, Html.FROM_HTML_MODE_LEGACY).toString()

private fun safeId(id: String): String = id.filter { it.isLetterOrDigit() || it == '_' || it == '-' }

fun videoIdOf(s: String): String? =
    Regex("(?:youtu\\.be/|[?&]v=|/embed/|/shorts/)([A-Za-z0-9_-]{11})").find(s)?.groupValues?.get(1)

// ---------- Innertube (YouTube Music internal API, tanpa kuota) ----------

private fun httpPost(endpoint: String, body: JSONObject): String {
    val c = URL("$API$endpoint?key=${BuildConfig.YT_KEY}&prettyPrint=false")
        .openConnection() as HttpURLConnection
    try {
        c.requestMethod = "POST"
        c.connectTimeout = 10000
        c.readTimeout = 10000
        c.doOutput = true
        c.setRequestProperty("Content-Type", "application/json")
        c.setRequestProperty("User-Agent", IT_UA)
        c.setRequestProperty("X-Goog-Api-Format-Version", "1")
        c.setRequestProperty("X-YouTube-Client-Name", IT_CLIENT)
        c.setRequestProperty("X-YouTube-Client-Version", IT_VERSION)
        c.setRequestProperty("x-origin", "https://music.youtube.com")
        c.setRequestProperty("Referer", "https://music.youtube.com/")
        c.outputStream.use { it.write(body.toString().toByteArray()) }
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        return stream?.bufferedReader()?.use { it.readText() } ?: ""
    } finally {
        c.disconnect()
    }
}

private fun itBody(query: String? = null, browseId: String? = null, videoId: String? = null): JSONObject {
    val client = JSONObject()
        .put("clientName", IT_CLIENT)
        .put("clientVersion", IT_VERSION)
        .put("hl", "id")
        .put("gl", "ID")
    val b = JSONObject().put("context", JSONObject().put("client", client))
    query?.let { b.put("query", it) }
    browseId?.let { b.put("browseId", it) }
    videoId?.let {
        b.put("videoId", it)
        b.put("playlistId", "RDAMVM$it")
        b.put("params", "wAEB")
    }
    return b
}

private fun collectKey(o: Any?, key: String, out: ArrayList<JSONObject>) {
    when (o) {
        is JSONObject -> {
            val item = o.optJSONObject(key)
            if (item != null) {
                out.add(item)
            } else {
                for (k in o.keys()) collectKey(o.opt(k), key, out)
            }
        }
        is JSONArray -> for (i in 0 until o.length()) collectKey(o.opt(i), key, out)
    }
}

private fun runsText(j: JSONObject?): String {
    val runs = j?.optJSONArray("runs") ?: return j?.optString("simpleText", "") ?: ""
    val sb = StringBuilder()
    for (i in 0 until runs.length()) sb.append(runs.optJSONObject(i)?.optString("text", "") ?: "")
    return sb.toString()
}

private fun twoRowTrack(o: JSONObject): Track? {
    val id = o.optJSONObject("navigationEndpoint")
        ?.optJSONObject("watchEndpoint")?.optString("videoId", "") ?: ""
    if (id.isBlank()) return null
    return Track(
        id, clean(runsText(o.optJSONObject("title"))),
        channelOf(runsText(o.optJSONObject("subtitle"))),
        "https://i.ytimg.com/vi/$id/mqdefault.jpg",
    )
}

private fun colText(fc: JSONArray, i: Int): String {
    if (fc.length() <= i) return ""
    val text = fc.optJSONObject(i)
        ?.optJSONObject("musicResponsiveListItemFlexColumnRenderer")
        ?.optJSONObject("text") ?: return ""
    val runs = text.optJSONArray("runs")
    if (runs != null) {
        val sb = StringBuilder()
        for (k in 0 until runs.length()) sb.append(runs.optJSONObject(k)?.optString("text", "") ?: "")
        return sb.toString()
    }
    return text.optString("simpleText", "")
}

private fun channelOf(raw: String): String {
    val parts = raw.split("•").map { it.replace(' ', ' ').trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return ""
    val first = parts[0].lowercase()
    if (first in listOf("lagu", "video", "album", "single", "ep") && parts.size > 1) return parts[1]
    return parts[0]
}

private fun vidOf(item: JSONObject): String {
    var id = item.optJSONObject("playlistItemData")?.optString("videoId", "") ?: ""
    if (id.isBlank()) {
        id = item.optJSONObject("navigationEndpoint")
            ?.optJSONObject("watchEndpoint")?.optString("videoId", "") ?: ""
    }
    return id
}

private fun itemTrack(item: JSONObject): Track? {
    val id = vidOf(item)
    if (id.isBlank()) return null
    val fc = item.optJSONArray("flexColumns") ?: return null
    return Track(id, clean(colText(fc, 0)), channelOf(colText(fc, 1)), "https://i.ytimg.com/vi/$id/mqdefault.jpg")
}

private fun parseTracks(json: String): List<Track> {
    val j = JSONObject(json)
    if (j.has("error")) error(j.getJSONObject("error").optString("message", "Gagal"))
    val items = ArrayList<JSONObject>()
    collectKey(j, "musicResponsiveListItemRenderer", items)
    val seen = LinkedHashMap<String, Track>()
    for (item in items) {
        val t = itemTrack(item) ?: continue
        seen.putIfAbsent(t.id, t)
    }
    return ArrayList(seen.values)
}

// Rak-rak beranda ("Mix lagu" dll) dari FEmusic_home.
private fun parseShelves(json: String): List<Shelf> {
    val j = JSONObject(json)
    val shelfObjs = ArrayList<JSONObject>()
    collectKey(j, "musicCarouselShelfRenderer", shelfObjs)
    val out = ArrayList<Shelf>()
    for (s in shelfObjs) {
        val title = runsText(
            s.optJSONObject("header")
                ?.optJSONObject("musicCarouselShelfBasicHeaderRenderer")
                ?.optJSONObject("title")
        )
        val rawItems = ArrayList<JSONObject>()
        collectKey(s.opt("contents"), "musicResponsiveListItemRenderer", rawItems)
        collectKey(s.opt("contents"), "musicTwoRowItemRenderer", rawItems)
        val seen = HashSet<String>()
        val tracks = ArrayList<Track>()
        for (item in rawItems) {
            val t = itemTrack(item) ?: twoRowTrack(item) ?: continue
            if (seen.add(t.id)) tracks.add(t)
        }
        if (title.isNotBlank() && tracks.isNotEmpty()) out.add(Shelf(title, tracks.take(20)))
    }
    return out
}

// Radio otomatis ("My Mix"): lagu-lagu bervibe sama dari satu lagu benih.
private fun parseRadio(json: String, exclude: String): List<Track> {
    val j = JSONObject(json)
    val panels = ArrayList<JSONObject>()
    collectKey(j, "playlistPanelVideoRenderer", panels)
    val out = ArrayList<Track>()
    val seen = HashSet<String>()
    for (p in panels) {
        val id = p.optString("videoId", "")
        if (id.isBlank() || id == exclude || !seen.add(id)) continue
        out.add(
            Track(
                id, clean(runsText(p.optJSONObject("title"))),
                channelOf(runsText(p.optJSONObject("shortBylineText"))),
                "https://i.ytimg.com/vi/$id/mqdefault.jpg",
            )
        )
    }
    return out
}

// ---------- Lirik (LRCLIB) ----------

private val lrcRe = Regex("^\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]\\s*(.*)$")

private fun parseLrc(s: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    for (raw in s.lines()) {
        val m = lrcRe.find(raw.trim()) ?: continue
        val g = m.groupValues
        val frac = g[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        val ms = g[1].toLong() * 60000L + g[2].toLong() * 1000L + frac
        out.add(LyricLine(ms, g[4].trim()))
    }
    return out.sortedBy { it.timeMs }
}

private fun cleanForSearch(t: String): String {
    var s = t.replace(Regex("\\(.*?\\)|\\[.*?\\]|\\{.*?\\}"), " ")
    s = s.replace(
        Regex("(?i)\\b(official|music video|lyric video|lyrics|lirik|video|audio|remastered|remaster|hd|hq)\\b"),
        " ",
    )
    s = s.replace(Regex("(?i)\\b(feat|ft)\\b.*"), " ")
    s = s.replace(Regex("[-\u2013\u2014|:]"), " ")
    return s.replace(Regex("\\s+"), " ").trim()
}

// ---------- Lirik (Better Lyrics / Kugou, cadangan) ----------

private fun lookupBetterLyricsKugou(t: Track, durS: Double): Triple<List<LyricLine>, String, String>? {
    val title = cleanForSearch(t.title)
    if (title.isEmpty()) return null
    val artist = cleanForSearch(t.channel.replace(Regex("(?i)\\s*-\\s*topic|vevo|official"), " "))
        .ifEmpty { title }
    val url = "https://api.betterlyrics.org/kugou/getLyrics?s=" +
        URLEncoder.encode(title, "UTF-8") +
        "&a=" + URLEncoder.encode(artist, "UTF-8") +
        (if (durS > 0) "&d=" + Math.round(durS) else "")
    val body = httpGet(url, "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)")
    val lrc = JSONObject(body).str("lyrics")
    val synced = parseLrc(lrc)
    if (synced.isEmpty()) return null
    return Triple(synced, synced.joinToString("\n") { it.text }, "Sumber lirik: Better Lyrics (Kugou)")
}

// Coba LRCLIB dulu. Kalau tidak ada lirik tersinkron, coba sumber cadangan.
private fun lookup(t: Track, durS: Double): Triple<List<LyricLine>, String, String> {
    val a = runCatching { lookupLrclib(t, durS) }.getOrNull()
    if (a != null && a.first.isNotEmpty()) return a
    val b = runCatching { lookupBetterLyricsKugou(t, durS) }.getOrNull()
    if (b != null) return b
    return a ?: Triple(emptyList(), "", "Lirik tidak ditemukan di semua sumber.")
}

private fun lookupLrclib(t: Track, durS: Double): Triple<List<LyricLine>, String, String> {
    val title = cleanForSearch(t.title)
    val chan = cleanForSearch(t.channel.replace(Regex("(?i)\\s*-\\s*topic|vevo|official"), " "))
    val queries = listOf(title, "$title $chan").map { it.trim() }.filter { it.isNotEmpty() }.distinct()
    var best: JSONObject? = null
    var bestScore = Double.MAX_VALUE
    for (q in queries) {
        val body = httpGet(
            "https://lrclib.net/api/search?q=" + URLEncoder.encode(q, "UTF-8"),
            "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)",
        )
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
        for (i in 0 until minOf(arr.length(), 10)) {
            val o = arr.getJSONObject(i)
            if (o.optBoolean("instrumental", false)) continue
            val hasSync = o.str("syncedLyrics").isNotBlank()
            val hasPlain = o.str("plainLyrics").isNotBlank()
            if (!hasSync && !hasPlain) continue
            val diff = if (durS > 0) Math.abs(o.optDouble("duration", 0.0) - durS) else 0.0
            val score = diff - (if (hasSync) 2.0 else 0.0)
            if (score < bestScore) {
                best = o
                bestScore = score
            }
        }
        if (best != null && bestScore <= 6.0) break
    }
    val b = best ?: return Triple(emptyList(), "", "Lirik tidak ditemukan untuk lagu ini.")
    val diff = if (durS > 0) Math.abs(b.optDouble("duration", 0.0) - durS) else 0.0
    val okTime = durS <= 0 || diff <= 6.0
    val syncRaw = b.str("syncedLyrics")
    val synced = if (okTime && syncRaw.isNotBlank()) parseLrc(syncRaw) else emptyList()
    var plain = b.str("plainLyrics")
    if (plain.isBlank() && syncRaw.isNotBlank()) plain = parseLrc(syncRaw).joinToString("\n") { it.text }
    val note = if (!okTime && syncRaw.isNotBlank()) {
        "Waktu lirik mungkin tidak cocok dengan video ini, jadi tidak disinkronkan."
    } else ""
    return Triple(synced, plain, note)
}

object LyricsState {
    var loading by mutableStateOf(false)
    var synced by mutableStateOf<List<LyricLine>>(emptyList())
    var plain by mutableStateOf("")
    var note by mutableStateOf("")

    fun reset() {
        loading = true
        synced = emptyList()
        plain = ""
        note = ""
    }

    suspend fun fetch(t: Track, durS: Double) {
        loading = true
        try {
            val r = withContext(Dispatchers.IO) { lookup(t, durS) }
            if (MusicState.current?.id == t.id) {
                synced = r.first
                plain = r.second
                note = r.third
            }
        } catch (e: Exception) {
            synced = emptyList()
            plain = ""
            note = "Gagal memuat lirik."
        } finally {
            loading = false
        }
    }
}

// Saring lagu dangdut/koplo dari rak beranda: beranda harus menonjolkan
// lagu yang biasa didengarkan pengguna, bukan konten dangdut umum.
private val dangdutRe =
    Regex("(?i)dangdut|koplo|campursari|campur sari|pantura|jaipong|monata|soneta|new pallapa|om pallapa")

private fun isDangdut(t: Track): Boolean =
    dangdutRe.containsMatchIn(t.title) || dangdutRe.containsMatchIn(t.channel)

// ---------- Riwayat dengar lokal (tanpa akun) ----------
// Bahan beranda personal: rak "Sering diputar" dan benih "Mix untuk kamu".

private class HistEntry(val track: Track, val count: Long, val last: Long)

object MusicHistory {
    private const val PREFS = "kilau_music_history"
    private const val KEY = "hist"
    private const val MAX = 200
    private var prefs: SharedPreferences? = null

    fun init(ctx: Context) {
        if (prefs == null) prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    private fun read(): JSONObject = synchronized(this) {
        val p = prefs ?: return JSONObject()
        runCatching { JSONObject(p.getString(KEY, "{}")) }.getOrDefault(JSONObject())
    }

    private fun keysOf(j: JSONObject): List<String> {
        val out = ArrayList<String>()
        val it = j.keys()
        while (it.hasNext()) out.add(it.next())
        return out
    }

    fun record(t: Track) {
        if (t.id.isBlank()) return
        synchronized(this) {
            val j = read()
            val e = j.optJSONObject(t.id) ?: JSONObject()
            e.put("title", t.title).put("channel", t.channel).put("thumb", t.thumb)
            e.put("count", e.optInt("count", 0) + 1)
            e.put("last", System.currentTimeMillis())
            j.put(t.id, e)
            val excess = j.length() - MAX
            if (excess > 0) {
                val oldest = keysOf(j).sortedBy { j.optJSONObject(it)?.optLong("last", 0L) ?: 0L }
                for (id in oldest.take(excess)) j.remove(id)
            }
            prefs?.edit()?.putString(KEY, j.toString())?.apply()
        }
    }

    fun top(n: Int): List<Track> {
        val j = read()
        val entries = ArrayList<HistEntry>()
        for (id in keysOf(j)) {
            val e = j.optJSONObject(id) ?: continue
            entries.add(
                HistEntry(
                    Track(id, e.optString("title", ""), e.optString("channel", ""), e.optString("thumb", "")),
                    e.optLong("count", 0L),
                    e.optLong("last", 0L),
                )
            )
        }
        entries.sortWith(compareByDescending<HistEntry> { it.count }.thenByDescending { it.last })
        return entries.take(n).map { it.track }
    }
}

// ---------- Stream audio langsung (client ANDROID_MUSIC) ----------
// Ambil URL audio-only (m4a ±128 kbps ≈ 16 KB/s) langsung dari InnerTube —
// jauh lebih ringan untuk jaringan lambat daripada stream video di pemutar
// WebView, dan tidak bisa dipotong YouTube seperti embed. Mengembalikan
// null kalau YouTube menolak (login/poToken) — pemakai lalu jatuh ke
// pemutar WebView seperti biasa.

private fun playerStream(id: String): String? {
    val key = BuildConfig.YT_KEY
    if (key.isBlank()) return null
    val body = JSONObject()
        .put("videoId", id)
        .put("contentCheckOk", true)
        .put(
            "context",
            JSONObject().put(
                "client",
                JSONObject()
                    .put("clientName", "ANDROID_MUSIC")
                    .put("clientVersion", "8.25.52")
                    .put("hl", "id")
                    .put("gl", "ID"),
            ),
        )
    return try {
        val c = URL("https://music.youtube.com/youtubei/v1/player?key=$key&prettyPrint=false")
            .openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = 10000
            c.readTimeout = 10000
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("User-Agent", "com.google.android.apps.youtube.music/8.25.52 (Linux; U; Android 14) gzip")
            c.setRequestProperty("X-Goog-Api-Format-Version", "1")
            c.setRequestProperty("X-YouTube-Client-Name", "21")
            c.setRequestProperty("X-YouTube-Client-Version", "8.25.52")
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            if (c.responseCode !in 200..299) return null
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            if (j.optJSONObject("playabilityStatus")?.optString("status") != "OK") return null
            val formats = j.optJSONObject("streamingData")
                ?.optJSONArray("adaptiveFormats") ?: return null
            var best: String? = null
            var bestBr = -1
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                if (!f.optString("mimeType", "").startsWith("audio/mp4")) continue
                val u = f.optString("url", "")
                if (u.isBlank()) continue
                val br = f.optInt("bitrate", 0)
                if (br > bestBr) {
                    bestBr = br
                    best = u
                }
            }
            best
        } finally {
            c.disconnect()
        }
    } catch (_: Exception) {
        null
    }
}

// ---------- Status pemutar ----------

object MusicState {
    var results by mutableStateOf<List<Track>>(emptyList())
    var heading by mutableStateOf("Populer sekarang")
    var queue by mutableStateOf<List<Track>>(emptyList())
    var qIndex by mutableIntStateOf(-1)
    var current by mutableStateOf<Track?>(null)
    var loading by mutableStateOf(false)
    var msg by mutableStateOf<String?>(null)
    var tab by mutableIntStateOf(0)
    var posMs by mutableLongStateOf(0L)
    var durS by mutableDoubleStateOf(0.0)
    var pState by mutableIntStateOf(-1)
    @Volatile var posAt = 0L
    var lyricOffsetMs by mutableLongStateOf(0L)
    @Volatile var web: WebView? = null
    @Volatile var ready = false
    @Volatile var pending: String? = null
    var nowPlayingOpen by mutableStateOf(false)
    var shelves by mutableStateOf<List<Shelf>>(emptyList())
    var shuffle by mutableStateOf(false)
    // Diagnostik singkat untuk pemilik app: mesin mana yang aktif dan
    // error terakhir — tampil kecil di bawah header halaman Musik.
    var diag by mutableStateOf<String?>(null)
    private var webErrors = 0
    private var am: AudioManager? = null
    private var appCtx: Context? = null
    private var focusReq: AudioFocusRequest? = null
    private var resumeOnFocus = false
    private val mainHandler = Handler(Looper.getMainLooper())
    private var radioOrder: List<Track> = emptyList()
    private val radioSeeds = HashSet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cache = HashMap<String, List<Track>>()
    @Volatile var direct = false
    @Volatile var usingDirect = false
    private var mp: MediaPlayer? = null
    private var loadJob: Job? = null
    private var pollJob: Job? = null
    private var watchJob: Job? = null

    fun shouldKeepWebAlive(): Boolean = current != null

    fun postMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun startService() {
        appCtx?.let { KilauMusicService.start(it) }
    }

    // Penjaga macet: kalau posisi tidak maju ~12 detik saat "memutar"
    // atau buffering, pindah mesin (langsung ↔ WebView) sekali otomatis.
    private fun startWatchdog() {
        watchJob?.cancel()
        var lastPos = -1L
        var stuck = 0
        watchJob = scope.launch {
            while (isActive) {
                delay(1000)
                val t = current ?: continue
                if (loadJob?.isActive == true) {
                    stuck = 0
                    continue
                }
                if (pState == 1 || pState == 3) {
                    if (posMs == lastPos) stuck++ else { stuck = 0; lastPos = posMs }
                    if (stuck >= 12) {
                        stuck = 0
                        if (usingDirect) {
                            stopDirect()
                            webLoad(safeId(t.id))
                        } else {
                            wakeWeb()
                            js("gpLoad('${safeId(t.id)}')")
                        }
                    }
                } else {
                    stuck = 0
                }
            }
        }
    }

    private fun wakeWeb() {
        val w = web ?: return
        w.post {
            runCatching {
                w.onResume()
                w.resumeTimers()
            }
        }
    }

    private fun js(code: String) {
        val w = web ?: return
        w.post { w.evaluateJavascript(code, null) }
    }

    fun initAudio(ctx: Context) {
        if (appCtx == null) appCtx = ctx.applicationContext
        if (am == null) am = appCtx?.getSystemService(AudioManager::class.java)
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                if (pState == 1) {
                    resumeOnFocus = true
                    pauseNow()
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                if (pState == 1 || pState == 3) pauseNow()
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocus) {
                    resumeOnFocus = false
                    resume()
                }
            }
        }
    }

    // Pegang audio focus saat lagu diputar: (1) etika app musik, (2) ROM
    // seperti MIUI hanya mengizinkan audio bertahan di background untuk
    // app yang memegang fokus audio.
    private fun focus() {
        val a = am ?: return
        runCatching {
            val req = focusReq ?: AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAcceptsDelayedFocusGain(false)
                .setOnAudioFocusChangeListener(focusListener, mainHandler)
                .build()
                .also { focusReq = it }
            a.requestAudioFocus(req)
        }
    }

    fun load(id: String) {
        val s = safeId(id)
        loadJob?.cancel()
        stopDirect()
        pState = 3
        // Mesin utama: stream audio langsung. Kalau YouTube menolak
        // (login/poToken), jatuh otomatis ke pemutar WebView iframe.
        loadJob = scope.launch {
            val url = withContext(Dispatchers.IO) { runCatching { playerStream(s) }.getOrNull() }
            if (current?.id != id) return@launch
            if (url != null) {
                diag = "mesin: stream audio langsung"
                startDirect(id, url)
            } else {
                diag = "mesin: WebView embed (stream langsung ditolak YouTube)"
                webLoad(s)
            }
        }
    }

    private fun webLoad(s: String) {
        direct = false
        usingDirect = false
        wakeWeb()
        if (ready) js("gpLoad('$s')") else pending = s
    }

    fun stopDirect() {
        pollJob?.cancel()
        pollJob = null
        val old = mp
        mp = null
        direct = false
        usingDirect = false
        if (old != null) {
            runCatching { old.stop() }
            runCatching { old.release() }
        }
    }

    private fun startDirect(id: String, url: String) {
        stopDirect()
        usingDirect = true
        // Diamkan WebView supaya tidak dobel bunyi.
        js("gpPause()")
        val m = MediaPlayer()
        try {
            m.setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .build()
            )
            appCtx?.let { runCatching { m.setWakeMode(it, PowerManager.PARTIAL_WAKE_LOCK) } }
            m.setDataSource(url)
        } catch (e: Exception) {
            runCatching { m.release() }
            usingDirect = false
            webLoad(safeId(id))
            return
        }
        m.setOnInfoListener { mm, what, _ ->
            if (mp !== mm) return@setOnInfoListener false
            when (what) {
                MediaPlayer.MEDIA_INFO_BUFFERING_START -> pState = 3
                MediaPlayer.MEDIA_INFO_BUFFERING_END -> if (mm.isPlaying) {
                    pState = 1
                    posAt = System.currentTimeMillis()
                }
            }
            false
        }
        m.setOnPreparedListener { mm ->
            if (mp !== mm || current?.id != id) {
                runCatching { mm.release() }
                return@setOnPreparedListener
            }
            direct = true
            usingDirect = true
            durS = runCatching { mm.duration / 1000.0 }.getOrDefault(0.0)
            posMs = 0L
            posAt = System.currentTimeMillis()
            focus()
            mm.start()
            pState = 1
            startService()
            pollJob?.cancel()
            pollJob = scope.launch {
                while (isActive) {
                    val cur = mp ?: break
                    runCatching {
                        if (cur.isPlaying) {
                            posMs = cur.currentPosition.toLong()
                            posAt = System.currentTimeMillis()
                            pState = 1
                        } else if (pState != 2) {
                            pState = 3
                        }
                    }
                    delay(500)
                }
            }
        }
        m.setOnCompletionListener { mm ->
            if (mp !== mm || current?.id != id) return@setOnCompletionListener
            pState = 0
            next()
        }
        m.setOnErrorListener { mm, _, _ ->
            if (mp !== mm) return@setOnErrorListener true
            // Stream putus/ditolak di tengah jalan: kembali ke WebView.
            diag = "stream langsung putus — kembali ke WebView"
            stopDirect()
            current?.let { webLoad(safeId(it.id)) }
            true
        }
        pState = 3
        mp = m
        runCatching { m.prepareAsync() }.onFailure {
            stopDirect()
            webLoad(safeId(id))
        }
    }

    fun play(list: List<Track>, i: Int) {
        if (i !in list.indices) return
        queue = list
        qIndex = i
        current = list[i]
        MusicHistory.record(list[i])
        webErrors = 0
        resumeOnFocus = false
        focus()
        startService()
        posMs = 0L
        durS = 0.0
        LyricsState.reset()
        load(list[i].id)
        startWatchdog()
    }

    // Putar satu lagu lalu otomatis lanjut ke lagu bervibe sama (radio).
    fun playTrack(t: Track) {
        queue = listOf(t)
        qIndex = 0
        current = t
        MusicHistory.record(t)
        webErrors = 0
        resumeOnFocus = false
        focus()
        startService()
        posMs = 0L
        durS = 0.0
        radioOrder = emptyList()
        radioSeeds.clear()
        LyricsState.reset()
        load(t.id)
        startWatchdog()
        scope.launch { extendRadio(t) }
    }

    // Ambil "My Mix" dari YouTube untuk lagu benih, tambahkan ke antrian.
    private suspend fun extendRadio(seed: Track) {
        if (!radioSeeds.add(seed.id)) return
        try {
            val radio = withContext(Dispatchers.IO) {
                parseRadio(httpPost("next", itBody(videoId = seed.id)), seed.id)
            }
            if (radio.isEmpty()) return
            radioOrder = radioOrder + radio
            val played = queue.take(qIndex + 1)
            val playedIds = played.map { it.id }.toSet()
            val rest = ArrayList(queue.drop(qIndex + 1))
            val restIds = rest.map { it.id }.toHashSet()
            for (t in radio) {
                if (t.id !in playedIds && restIds.add(t.id)) rest.add(t)
            }
            queue = played + (if (shuffle) rest.shuffled() else rest.toList())
        } catch (_: Exception) {
        }
    }

    fun toggleShuffle() {
        shuffle = !shuffle
        val played = queue.take(qIndex + 1)
        val playedIds = played.map { it.id }.toSet()
        val rest = queue.drop(qIndex + 1)
        queue = played + (
            if (shuffle) {
                rest.shuffled()
            } else {
                radioOrder.filter { it.id !in playedIds }.ifEmpty { rest }
            }
        )
    }

    fun next() {
        val n = qIndex + 1
        if (n < queue.size) {
            play(queue, n)
        } else {
            // Antrian radio habis: ambil gelombang baru dari lagu terakhir,
            // lalu lanjut otomatis.
            current?.let { c ->
                scope.launch {
                    extendRadio(c)
                    val n2 = qIndex + 1
                    if (n2 in queue.indices && current?.id == c.id) play(queue, n2)
                }
            }
        }
    }

    fun prev() {
        val p = qIndex - 1
        if (p >= 0) play(queue, p)
    }

    fun seekTo(sec: Double) {
        if (direct) {
            val m = mp ?: return
            runCatching {
                m.seekTo((sec * 1000).toInt())
                posMs = (sec * 1000).toLong()
                posAt = System.currentTimeMillis()
            }
            return
        }
        js("gpSeek($sec)")
    }

    private fun pauseNow() {
        loadJob?.cancel()
        if (direct) {
            val m = mp ?: return
            runCatching {
                if (m.isPlaying) m.pause()
                pState = 2
            }
            return
        }
        js("gpPause()")
        pState = 2
    }

    fun pause() {
        resumeOnFocus = false
        pauseNow()
    }

    fun resume() {
        focus()
        startService()
        if (direct) {
            val m = mp ?: return
            runCatching {
                m.start()
                pState = 1
                posAt = System.currentTimeMillis()
            }
            return
        }
        wakeWeb()
        js("gpPlay()")
    }

    fun togglePlay() {
        if (direct) {
            val m = mp ?: return
            runCatching {
                if (m.isPlaying) {
                    resumeOnFocus = false
                    m.pause()
                    pState = 2
                } else {
                    focus()
                    startService()
                    m.start()
                    pState = 1
                    posAt = System.currentTimeMillis()
                }
            }
            return
        }
        if (pState != 1) {
            focus()
            startService()
        }
        wakeWeb()
        // Keputusan jeda/putar diambil di dalam player YouTube sendiri
        // (gpToggle), supaya tidak salah arah kalau status di app basi —
        // misal tombol "Putar" di notifikasi saat lagu sebenarnya muter.
        js("gpToggle()")
    }

    fun onReady() {
        ready = true
        if (usingDirect) return
        val p = pending
        pending = null
        if (p != null) {
            wakeWeb()
            js("gpLoad('$p')")
        } else {
            current?.let { js("gpCue('${safeId(it.id)}')") }
        }
    }

    // Embed WebView error: coba sekali lagi lewat stream langsung dulu;
    // kalau tetap gagal baru lanjut lagu berikutnya (tidak gonta-ganti
    // instan seperti v0.2.1).
    fun onError(code: Int = 0) {
        if (usingDirect) return
        val t = current ?: return
        webErrors++
        if (!direct && webErrors <= 2) {
            diag = "embed error $code — coba stream langsung"
            scope.launch {
                val s = safeId(t.id)
                val url = withContext(Dispatchers.IO) { runCatching { playerStream(s) }.getOrNull() }
                if (current?.id != t.id) return@launch
                if (url != null) {
                    startDirect(t.id, url)
                } else {
                    msg = "Video ini tidak bisa diputar di aplikasi. Lanjut ke lagu berikutnya."
                    next()
                }
            }
        } else {
            msg = "Video ini tidak bisa diputar di aplikasi. Lanjut ke lagu berikutnya."
            next()
        }
    }

    fun appPaused() {
        val w = web ?: return
        js("gpPause()")
        w.post { w.onPause() }
    }

    fun appResumed() {
        wakeWeb()
    }

    private suspend fun fetch(block: () -> List<Track>) {
        if (BuildConfig.YT_KEY.isBlank()) {
            msg = "API key YouTube belum dipasang di build ini."
            return
        }
        loading = true
        msg = null
        try {
            val r = withContext(Dispatchers.IO) { block() }
            results = r
            if (r.isEmpty()) msg = "Tidak ada hasil."
        } catch (e: Exception) {
            val m = e.message ?: ""
            msg = "Gagal memuat: $m"
        } finally {
            loading = false
        }
    }

    // Beranda personal: rak dari riwayat dengar lokal dulu ("Sering
    // diputar" + "Mix untuk kamu" dari radio My Mix), lalu rak resmi YT
    // Music yang sudah disaring dari dangdut.
    suspend fun popular() {
        heading = "Beranda"
        loading = true
        msg = null
        val out = ArrayList<Shelf>()
        val top = MusicHistory.top(10)
        if (top.isNotEmpty()) {
            out.add(Shelf("Sering diputar", top))
            try {
                val mix = withContext(Dispatchers.IO) {
                    parseRadio(httpPost("next", itBody(videoId = top[0].id)), top[0].id)
                }
                if (mix.isNotEmpty()) out.add(Shelf("Mix untuk kamu", (top + mix).distinctBy { it.id }))
            } catch (_: Exception) {
            }
        }
        try {
            val home = withContext(Dispatchers.IO) {
                parseShelves(httpPost("browse", itBody(browseId = "FEmusic_home"))).mapNotNull { s ->
                    val kept = s.tracks.filterNot(::isDangdut)
                    if (kept.isEmpty()) null else Shelf(s.title, kept)
                }
            }
            out.addAll(home)
        } catch (e: Exception) {
            msg = "Gagal memuat: ${e.message ?: ""}"
        }
        shelves = out
        loading = false
        val genres = listOf(
            "Pop Indonesia" to "lagu pop indonesia terpopuler",
            "Indie Indonesia" to "lagu indie indonesia terbaik",
            "Rock Indonesia" to "lagu rock indonesia",
            "Santai & Akustik" to "lagu santai akustik",
        )
        for ((name, q) in genres) {
            try {
                val r = withContext(Dispatchers.IO) {
                    parseTracks(httpPost("search", itBody(query = q))).filterNot(::isDangdut).take(14)
                }
                if (r.isNotEmpty()) shelves = shelves + Shelf(name, r)
            } catch (_: Exception) {
            }
        }
    }

    suspend fun search(q: String) {
        heading = "Hasil untuk: $q"
        val key = q.lowercase()
        cache[key]?.let {
            results = it
            msg = null
            return
        }
        fetch {
            parseTracks(httpPost("search", itBody(query = q))).also { cache[key] = it }
        }
    }

    suspend fun playLink(id: String) {
        loading = true
        msg = null
        try {
            val t = withContext(Dispatchers.IO) {
                val url = URLEncoder.encode("https://www.youtube.com/watch?v=$id", "UTF-8")
                val j = JSONObject(httpGet("https://www.youtube.com/oembed?format=json&url=$url"))
                Track(
                    id, clean(j.optString("title", "Video")), clean(j.optString("author_name", "")),
                    "https://i.ytimg.com/vi/$id/mqdefault.jpg",
                )
            }
            heading = "Dari tautan"
            results = listOf(t)
            playTrack(t)
        } catch (e: Exception) {
            msg = "Video tidak ditemukan atau tidak bisa disematkan."
        } finally {
            loading = false
        }
    }
}

class PlayerBridge {
    @JavascriptInterface
    fun onReady() {
        MusicState.postMain { MusicState.onReady() }
    }

    @JavascriptInterface
    fun onState(s: Double) {
        val state = s.toInt()
        MusicState.postMain {
            if (MusicState.usingDirect) return@postMain
            if (state == 1 || state == 2 || state == 3 || state == 0) {
                MusicState.pState = state
            }
            if (state == 0) MusicState.next()
        }
    }

    @JavascriptInterface
    fun onTime(t: Double, d: Double, s: Double) {
        val state = s.toInt()
        MusicState.postMain {
            if (MusicState.usingDirect) return@postMain
            if (state == 1 || state == 2 || state == 3) {
                MusicState.posMs = (t * 1000).toLong()
                MusicState.posAt = System.currentTimeMillis()
                MusicState.durS = d
                MusicState.pState = state
            }
        }
    }

    @JavascriptInterface
    fun onError(c: Double) {
        val code = c.toInt()
        MusicState.postMain {
            if (MusicState.usingDirect) return@postMain
            MusicState.onError(code)
        }
    }
}

private val PLAYER_HTML = """
<!DOCTYPE html><html><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>html,body{margin:0;height:100%;background:#000;overflow:hidden}#p{position:absolute;top:0;left:0;width:100%;height:100%}</style>
</head><body><div id="p"></div>
<script>
var pl=null,ready=false,pendId=null;
function cb(n,a){try{if(window.Android&&Android[n]){Android[n].apply(Android,a||[]);}}catch(e){}}
function onYouTubeIframeAPIReady(){
 pl=new YT.Player('p',{width:'100%',height:'100%',
  playerVars:{playsinline:1,rel:0,fs:0,iv_load_policy:3,origin:location.origin},
  events:{
   onReady:function(){ready=true;cb('onReady');if(pendId){gpLoad(pendId);pendId=null;}},
   onStateChange:function(e){cb('onState',[e.data]);},
   onError:function(e){cb('onError',[e.data]);}
  }});
}
function gpLoad(id){if(!ready){pendId=id;return;}pl.loadVideoById(id);}
function gpCue(id){if(ready){pl.cueVideoById(id);}}
function gpPlay(){if(ready){pl.playVideo();}}
function gpPause(){if(ready){pl.pauseVideo();}}
function gpToggle(){if(!ready){return;}if(pl.getPlayerState()==1){pl.pauseVideo();}else{pl.playVideo();}}
function gpSeek(s){if(ready){pl.seekTo(s,true);}}
setInterval(function(){
 if(ready&&pl&&pl.getCurrentTime&&pl.getPlayerState){
  var s=pl.getPlayerState();
  if(s===1||s===2||s===3){cb('onTime',[pl.getCurrentTime()||0,pl.getDuration()||0,s]);}
 }
},500);
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()

val thumbCache = ConcurrentHashMap<String, ImageBitmap>()
private val noMaxResIds = ConcurrentHashMap.newKeySet<String>()

// Cover untuk notifikasi: pakai thumbnail yang sudah ada di cache app
// (terunduh oleh daftar lagu) supaya berganti seketika saat ganti lagu,
// tanpa menunggu unduhan baru di jaringan lambat.
fun cachedArt(t: Track): Bitmap? {
    for (u in listOf(
        "https://i.ytimg.com/vi/${t.id}/maxresdefault.jpg",
        "https://i.ytimg.com/vi/${t.id}/hqdefault.jpg",
        "https://i.ytimg.com/vi/${t.id}/mqdefault.jpg",
    )) {
        val b = runCatching { thumbCache[u]?.asAndroidBitmap() }.getOrNull()
        if (b != null) return b
    }
    return null
}

// Cover HD: tampilkan versi cache SEKARANG, lalu tingkatkan ke HD
// (maxresdefault, jatuh ke hqdefault) diam-diam di belakang.
// Pakai remember(id) + LaunchedEffect(id) agar gambar langsung reset
// saat ganti lagu (produceState mempertahankan nilai lagu sebelumnya).
@Composable
fun rememberHdThumb(id: String): ImageBitmap? {
    val maxUrl = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
    val hqUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    val mqUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    var bmp by remember(id) {
        mutableStateOf(
            if (id.isBlank()) null
            else thumbCache[maxUrl] ?: thumbCache[hqUrl] ?: thumbCache[mqUrl]
        )
    }
    LaunchedEffect(id) {
        if (id.isBlank()) {
            bmp = null
            return@LaunchedEffect
        }
        thumbCache[maxUrl]?.let {
            bmp = it
            return@LaunchedEffect
        }
        thumbCache[hqUrl]?.let {
            bmp = it
            if (noMaxResIds.contains(id)) return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            val urls = if (noMaxResIds.contains(id)) listOf(hqUrl) else listOf(maxUrl, hqUrl)
            for (u in urls) {
                thumbCache[u]?.let { return@withContext it }
                val b = runCatching {
                    URL(u).openStream().use { BitmapFactory.decodeStream(it) }
                }.getOrNull()
                if (b != null && b.width >= 320) {
                    val ib = b.asImageBitmap()
                    thumbCache[u] = ib
                    return@withContext ib
                } else if (u == maxUrl) {
                    noMaxResIds.add(id)
                }
            }
            null
        }
        if (loaded != null) bmp = loaded
    }
    return bmp
}

@Composable
fun rememberThumb(url: String): ImageBitmap? {
    var bmp by remember(url) {
        mutableStateOf(if (url.isBlank()) null else thumbCache[url])
    }
    LaunchedEffect(url) {
        if (url.isBlank()) {
            bmp = null
            return@LaunchedEffect
        }
        thumbCache[url]?.let {
            bmp = it
            return@LaunchedEffect
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                URL(url).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
            }.getOrNull()
        }
        if (loaded != null) {
            thumbCache[url] = loaded
            bmp = loaded
        }
    }
    return bmp
}

// WebView khusus agar Chromium tidak membekukan timer JS dan pemutaran
// media saat aplikasi masuk ke background (onWindowVisibilityChanged GONE).
private class BackgroundWebView(ctx: Context) : WebView(ctx) {
    override fun onWindowVisibilityChanged(visibility: Int) {
        if (visibility != View.GONE && visibility != View.INVISIBLE) {
            super.onWindowVisibilityChanged(visibility)
        } else if (MusicState.shouldKeepWebAlive()) {
            super.onWindowVisibilityChanged(View.VISIBLE)
        } else {
            super.onWindowVisibilityChanged(visibility)
        }
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlayerBox(modifier: Modifier) {
    val ctx = LocalContext.current
    val web = remember {
        BackgroundWebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(PlayerBridge(), "Android")
            // Origin domain sendiri: base URL youtube.com (v0.2.1) justru
            // membuat embed error instan di semua video, jadi kembali ke
            // domain app seperti versi yang bisa memutar.
            loadDataWithBaseURL("https://id.kilau.app", PLAYER_HTML, "text/html", "UTF-8", null)
        }
    }
    DisposableEffect(web) {
        MusicState.ready = false
        MusicState.web = web
        onDispose {
            MusicState.web = null
            MusicState.ready = false
            MusicState.stopDirect()
            runCatching { web.evaluateJavascript("gpPause()", null) }
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier)
}
