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
        c.connectTimeout = 6000
        c.readTimeout = 6000
        c.setRequestProperty("User-Agent", ua)
        c.setRequestProperty("Accept", "application/json")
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

// ---------- Lirik (LRCLIB + Better Lyrics/Kugou cadangan) ----------
//
// Kecocokan lirik TIDAK boleh hanya berdasarkan durasi: dulu kandidat
// LRCLIB dipilih dari selisih durasi terdekat saja, jadi lagu lain yang
// durasinya mirip bisa tampil liriknya. Sekarang judul + artis wajib
// mirip, versi lagu (live/akustik/remix/cover/dll) harus sama, dan
// lirik tersinkron hanya dipakai bila durasi cukup dekat. Kalau tidak
// yakin, lebih baik tampil lirik polos tanpa sinkron atau tidak sama
// sekali daripada lirik lagu lain yang berjalan mengikuti suara.

private val versionMarkers = listOf(
    "live", "acoustic", "akustik", "remix", "cover", "karaoke",
    "instrumental", "sped", "slowed", "nightcore", "demo", "reprise",
)

private fun lyricTokens(s: String): Set<String> = s.lowercase()
    .replace(Regex("[^a-z0-9 ]"), " ")
    .split(Regex("\\s+"))
    .filter { it.isNotBlank() }
    .toSet()

private fun tokenSimilarity(a: String, b: String): Double {
    val ta = lyricTokens(a)
    val tb = lyricTokens(b)
    if (ta.isEmpty() || tb.isEmpty()) return 0.0
    val dice = 2.0 * ta.intersect(tb).size / (ta.size + tb.size)
    val na = ta.joinToString(" ")
    val nb = tb.joinToString(" ")
    val containment = if (minOf(na.length, nb.length) >= 4 && (na.contains(nb) || nb.contains(na))) {
        0.92
    } else {
        0.0
    }
    return maxOf(dice, containment)
}

private fun cleanArtist(raw: String): String = cleanForSearch(
    raw.replace(
        Regex("(?i)\\s*-\\s*topic|vevo|official|records?|recordings|entertainment"),
        " ",
    ),
)

// Judul YouTube sering berbentuk "Artis - Judul (Official Video)".
// Pisahkan supaya perbandingan judul/artis ke LRCLIB akurat.
private fun parsedTitleArtist(t: Track): Pair<String, String> {
    val channelArtist = cleanArtist(t.channel)
    val parts = t.title.split(Regex("\\s[-\\u2013\\u2014]\\s"), limit = 2)
    return if (parts.size == 2 && lyricTokens(parts[0]).size in 1..6) {
        val parsedArtist = cleanArtist(parts[0])
        val parsedTitle = cleanForSearch(parts[1])
        if (parsedTitle.isNotBlank()) {
            parsedTitle to listOf(parsedArtist, channelArtist)
                .filter { it.isNotBlank() }
                .distinct()
                .joinToString(" ")
        } else {
            cleanForSearch(t.title) to channelArtist
        }
    } else {
        cleanForSearch(t.title) to channelArtist
    }
}

private fun syncedLooksValid(lines: List<LyricLine>, durS: Double): Boolean {
    if (lines.size < 4) return false
    if (durS <= 0) return true
    val lastMs = lines.maxOfOrNull { it.timeMs } ?: return false
    // Baris terakhir tidak boleh jauh melewati akhir lagu.
    return lastMs <= ((durS + 20.0) * 1000).toLong()
}

private fun lookupBetterLyricsKugou(t: Track, durS: Double): Triple<List<LyricLine>, String, String>? {
    val (title, artist) = parsedTitleArtist(t)
    // Tanpa judul + artis + durasi yang jelas, Kugou rawan mengembalikan
    // lirik lagu lain; lebih baik tidak menampilkan apa-apa.
    if (title.isBlank() || artist.isBlank() || durS <= 0) return null
    val url = "https://api.betterlyrics.org/kugou/getLyrics?s=" +
        URLEncoder.encode(title, "UTF-8") +
        "&a=" + URLEncoder.encode(artist, "UTF-8") +
        "&d=" + Math.round(durS)
    val body = httpGet(url, "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)")
    val lrc = JSONObject(body).str("lyrics")
    val synced = parseLrc(lrc)
    if (!syncedLooksValid(synced, durS)) return null
    return Triple(synced, synced.joinToString("\n") { it.text }, "Sumber lirik: Better Lyrics (Kugou)")
}

private class LyricCandidate(
    val json: JSONObject,
    val titleSim: Double,
    val artistSim: Double,
    val durationDiff: Double,
    val hasSync: Boolean,
    val score: Double,
)

// Coba LRCLIB dulu. Kalau tidak ada lirik yang cukup yakin cocok,
// coba sumber cadangan.
private fun lookup(t: Track, durS: Double): Triple<List<LyricLine>, String, String> {
    val a = runCatching { lookupLrclib(t, durS) }.getOrNull()
    if (a != null && a.first.isNotEmpty()) return a
    val b = runCatching { lookupBetterLyricsKugou(t, durS) }.getOrNull()
    if (b != null) return b
    if (a != null && a.second.isNotBlank()) return a
    val c = runCatching { lookupLyricsOvh(t) }.getOrNull()
    if (c != null) return c
    return a ?: Triple(emptyList(), "", "Lirik tidak ditemukan di semua sumber.")
}

// Cadangan lirik polos dari lyrics.ovh (tanpa kunci API).
private fun lookupLyricsOvh(t: Track): Triple<List<LyricLine>, String, String>? {
    val (title, artist) = parsedTitleArtist(t)
    if (title.isBlank()) return null
    val artists = listOf(artist, cleanArtist(t.channel))
        .map { it.trim() }.filter { it.isNotBlank() }.distinct()
    for (a in artists) {
        val url = "https://api.lyrics.ovh/v1/" +
            URLEncoder.encode(a, "UTF-8").replace("+", "%20") + "/" +
            URLEncoder.encode(title, "UTF-8").replace("+", "%20")
        val body = runCatching {
            httpGet(url, "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)")
        }.getOrNull() ?: continue
        val plain = runCatching { JSONObject(body).str("lyrics") }.getOrDefault("")
            .replace("\r\n", "\n").trim()
        if (plain.length > 80) {
            return Triple(emptyList(), plain, "Sumber lirik: lyrics.ovh")
        }
    }
    return null
}

private fun lookupLrclib(t: Track, durS: Double): Triple<List<LyricLine>, String, String> {
    val (title, artist) = parsedTitleArtist(t)
    if (title.isBlank()) return Triple(emptyList(), "", "Lirik tidak ditemukan untuk lagu ini.")
    val fullTitle = cleanForSearch(t.title)
    val trackMarkers = versionMarkers.filter { it in lyricTokens(t.title) }.toSet()

    val urls = ArrayList<String>()
    if (artist.isNotBlank()) {
        urls += "https://lrclib.net/api/search?track_name=" +
            URLEncoder.encode(title, "UTF-8") +
            "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
    }
    urls += "https://lrclib.net/api/search?q=" +
        URLEncoder.encode(listOf(title, artist).filter { it.isNotBlank() }.joinToString(" "), "UTF-8")
    if (fullTitle.isNotBlank() && fullTitle != title) {
        urls += "https://lrclib.net/api/search?q=" + URLEncoder.encode(fullTitle, "UTF-8")
    }
    // Judul saja: menangkap lagu yang channel-nya label/VEVO sehingga
    // nama artis dari channel tidak cocok dengan data LRCLIB.
    urls += "https://lrclib.net/api/search?q=" + URLEncoder.encode(title, "UTF-8")

    // Endpoint exact-match LRCLIB dulu: judul + artis (+durasi) persis.
    if (artist.isNotBlank()) {
        val exactUrls = ArrayList<String>()
        if (durS > 0) {
            exactUrls += "https://lrclib.net/api/get?track_name=" +
                URLEncoder.encode(title, "UTF-8") +
                "&artist_name=" + URLEncoder.encode(artist, "UTF-8") +
                "&duration=" + Math.round(durS)
        }
        exactUrls += "https://lrclib.net/api/get?track_name=" +
            URLEncoder.encode(title, "UTF-8") +
            "&artist_name=" + URLEncoder.encode(artist, "UTF-8")
        for (url in exactUrls) {
            val body = runCatching {
                httpGet(url, "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)")
            }.getOrNull() ?: continue
            val o = runCatching { JSONObject(body) }.getOrNull() ?: continue
            if (o.str("trackName").isBlank() || o.optBoolean("instrumental", false)) continue
            val titleSim = maxOf(
                tokenSimilarity(o.str("trackName"), title),
                tokenSimilarity(o.str("trackName"), fullTitle),
            )
            if (titleSim < 0.60) continue
            val synced = parseLrc(o.str("syncedLyrics"))
            if (synced.isNotEmpty() && syncedLooksValid(synced, durS)) {
                var plain = o.str("plainLyrics")
                if (plain.isBlank()) plain = synced.joinToString("\n") { it.text }
                return Triple(synced, plain, "")
            }
            val plain = o.str("plainLyrics")
            if (plain.isNotBlank()) {
                return Triple(emptyList(), plain, "Sumber lirik: LRCLIB")
            }
        }
    }

    val seen = HashSet<String>()
    val candidates = ArrayList<LyricCandidate>()
    for (url in urls.distinct()) {
        val body = runCatching {
            httpGet(url, "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)")
        }.getOrNull() ?: continue
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
        for (i in 0 until minOf(arr.length(), 30)) {
            val o = arr.optJSONObject(i) ?: continue
            if (o.optBoolean("instrumental", false)) continue
            val key = o.optLong("id", 0L).toString() + "|" +
                o.str("trackName") + "|" + o.str("artistName") + "|" + o.optDouble("duration", 0.0)
            if (!seen.add(key)) continue
            val hasSync = o.str("syncedLyrics").isNotBlank()
            val hasPlain = o.str("plainLyrics").isNotBlank()
            if (!hasSync && !hasPlain) continue

            val candTitle = o.str("trackName")
            val candArtist = o.str("artistName")
            val titleSim = maxOf(
                tokenSimilarity(candTitle, title),
                tokenSimilarity(candTitle, fullTitle),
            )
            val artistSim = if (artist.isBlank()) {
                0.0
            } else {
                val candTokens = lyricTokens(candArtist)
                val subsetBonus = if (
                    candTokens.isNotEmpty() &&
                    (candTokens.all { it in lyricTokens(artist) } ||
                        candTokens.all { it in lyricTokens(cleanArtist(t.channel)) })
                ) {
                    0.9
                } else {
                    0.0
                }
                maxOf(
                    tokenSimilarity(candArtist, artist),
                    tokenSimilarity(candArtist, cleanArtist(t.channel)),
                    subsetBonus,
                )
            }
            // Versi lagu harus sama: lirik versi live/akustik/remix
            // tidak boleh dipakai untuk versi studio, dan sebaliknya.
            val candMarkers = versionMarkers.filter {
                it in lyricTokens(candTitle)
            }.toSet()
            if (candMarkers != trackMarkers) continue

            val candDuration = o.optDouble("duration", 0.0)
            val diff = if (durS > 0 && candDuration > 0) Math.abs(candDuration - durS) else 999.0
            val durationPenalty = when {
                durS <= 0 -> 12.0
                diff <= 2.0 -> diff
                diff <= 5.0 -> 5.0 + diff
                else -> 30.0 + diff
            }
            val score = (1.0 - titleSim) * 100.0 +
                (1.0 - artistSim) * 35.0 +
                durationPenalty -
                if (hasSync) 3.0 else 0.0
            candidates += LyricCandidate(o, titleSim, artistSim, diff, hasSync, score)
        }
        // Sudah ada kandidat yang sangat yakin: tidak perlu query lagi.
        if (candidates.any {
                it.titleSim >= 0.92 && it.artistSim >= 0.60 && it.durationDiff <= 3.0 && it.hasSync
            }
        ) {
            break
        }
    }

    val ranked = candidates.sortedBy { it.score }
    // Syarat lirik tersinkron: judul sangat mirip, artis cocok (atau
    // judul persis sama), dan durasi dekat supaya timing mengikuti suara.
    val syncedBest = ranked.firstOrNull {
        it.hasSync &&
            it.titleSim >= 0.65 &&
            (it.artistSim >= 0.35 || it.titleSim >= 0.90) &&
            (durS <= 0 || it.durationDiff <= 5.0 ||
                (it.titleSim >= 0.90 && it.artistSim >= 0.50 && it.durationDiff <= 8.0))
    }
    if (syncedBest != null) {
        val syncRaw = syncedBest.json.str("syncedLyrics")
        val synced = parseLrc(syncRaw)
        if (syncedLooksValid(synced, durS)) {
            var plain = syncedBest.json.str("plainLyrics")
            if (plain.isBlank()) plain = synced.joinToString("\n") { it.text }
            return Triple(synced, plain, "")
        }
    }

    // Cadangan: lirik polos hanya bila judul + artis cukup yakin,
    // tanpa sinkronisasi yang bisa meleset dari suara.
    val plainBest = ranked.firstOrNull {
        it.titleSim >= 0.60 && (it.artistSim >= 0.20 || it.titleSim >= 0.85)
    }
    if (plainBest != null) {
        var plain = plainBest.json.str("plainLyrics")
        if (plain.isBlank() && plainBest.json.str("syncedLyrics").isNotBlank()) {
            plain = parseLrc(plainBest.json.str("syncedLyrics")).joinToString("\n") { it.text }
        }
        if (plain.isNotBlank()) {
            return Triple(
                emptyList(),
                plain,
                "Lirik ditemukan, tetapi sinkronisasi tidak dipakai karena " +
                    "kecocokan versi/durasi lagu kurang pasti.",
            )
        }
    }

    return Triple(emptyList(), "", "Lirik tidak ditemukan untuk lagu ini.")
}

object LyricsState {
    var loading by mutableStateOf(false)
    var synced by mutableStateOf<List<LyricLine>>(emptyList())
    var plain by mutableStateOf("")
    var note by mutableStateOf("")
    private var fetchedForId = ""
    private var fetchedWithDuration = false
    private var generation = 0
    private val cache = HashMap<String, Triple<List<LyricLine>, String, String>>()

    fun reset() {
        loading = true
        synced = emptyList()
        plain = ""
        note = ""
        fetchedForId = ""
        fetchedWithDuration = false
    }

    suspend fun fetch(t: Track, durS: Double, force: Boolean = false) {
        // Sudah dimuat dengan durasi yang diketahui: tidak perlu ulang.
        // Kalau muatan pertama terjadi sebelum durasi diketahui, muat
        // ulang sekali setelah durasi ada supaya pencocokan akurat.
        if (!force && fetchedForId == t.id && fetchedWithDuration) return
        if (!force && loading && fetchedForId == t.id) return
        val cached = if (force) null else cache[t.id]
        if (cached != null && (cached.first.isNotEmpty() || cached.second.isNotBlank())) {
            fetchedForId = t.id
            fetchedWithDuration = true
            synced = cached.first
            plain = cached.second
            note = cached.third
            loading = false
            return
        }
        val gen = ++generation
        if (fetchedForId != t.id) {
            MusicState.lyricOffsetMs = MusicState.lyricOffsetFor(t.id)
            synced = emptyList()
            plain = ""
            note = ""
        }
        fetchedForId = t.id
        fetchedWithDuration = durS > 0
        loading = true
        try {
            val r = withContext(Dispatchers.IO) { lookup(t, durS) }
            if (gen == generation && MusicState.current?.id == t.id) {
                synced = r.first
                plain = r.second
                note = r.third
                if (r.first.isNotEmpty() || r.second.isNotBlank()) cache[t.id] = r
            }
        } catch (e: Exception) {
            if (gen == generation && MusicState.current?.id == t.id) {
                synced = emptyList()
                plain = ""
                note = "Gagal memuat lirik. Periksa koneksi, lalu ketuk untuk coba lagi."
                fetchedWithDuration = false
            }
        } finally {
            if (gen == generation && MusicState.current?.id == t.id) loading = false
        }
    }

    // Geser timing lirik per lagu (disimpan), untuk intro video yang
    // lebih panjang/pendek dari versi rekaman liriknya.
    fun adjustOffset(deltaMs: Long) {
        val id = MusicState.current?.id ?: return
        val next = (MusicState.lyricOffsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        MusicState.lyricOffsetMs = next
        MusicState.saveLyricOffset(id, next)
    }

    fun resetOffset() {
        val id = MusicState.current?.id ?: return
        MusicState.lyricOffsetMs = 0L
        MusicState.saveLyricOffset(id, 0L)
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

// ---------- Stream audio langsung (InnerTube, beberapa client) ----------
// Ambil URL audio-only (m4a <=160 kbps) langsung dari InnerTube — jauh
// lebih ringan untuk jaringan lambat daripada stream video di pemutar
// WebView, dan tidak bisa dipotong YouTube seperti embed.
//
// Satu client saja tidak cukup: ANDROID_MUSIC bisa ditolak
// (LOGIN_REQUIRED/poToken) untuk lagu tertentu padahal client lain
// masih mengembalikan URL langsung. Jadi coba berurutan
// ANDROID_MUSIC -> ANDROID_VR -> IOS, berhenti di yang pertama
// berhasil. Header client-name/version dan User-Agent dibuat konsisten
// per client. Timeout per percobaan dibatasi supaya total waktu cari
// stream tetap wajar. Bila semua gagal, alasan terakhir
// (playabilityStatus/HTTP) dikembalikan untuk ditampilkan di diag —
// tanpa pernah menampilkan API key.

// Hasil pencarian stream: stream = URL + bitrate (bps) bila berhasil;
// failure = alasan singkat kegagalan terakhir bila tidak.
private class StreamResult(
    val stream: Pair<String, Int>?,
    val failure: String?,
)

private class StreamClient(
    val label: String,
    val host: String,
    val clientName: String,
    val clientVersion: String,
    val clientId: String,
    val userAgent: String,
    val timeoutMs: Int,
    val extraClientFields: Map<String, Any> = emptyMap(),
)

private val STREAM_CLIENTS = listOf(
    StreamClient(
        label = "ANDROID_MUSIC",
        host = "music.youtube.com",
        clientName = "ANDROID_MUSIC",
        clientVersion = "8.25.52",
        clientId = "21",
        userAgent = "com.google.android.apps.youtube.music/8.25.52 " +
            "(Linux; U; Android 14) gzip",
        timeoutMs = 8_000,
    ),
    StreamClient(
        label = "ANDROID_VR",
        host = "www.youtube.com",
        clientName = "ANDROID_VR",
        clientVersion = "1.65.10",
        clientId = "28",
        userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 " +
            "(Linux; U; Android 12L) gzip",
        timeoutMs = 6_000,
        extraClientFields = mapOf(
            "deviceMake" to "Oculus",
            "deviceModel" to "Quest 3",
            "androidSdkVersion" to 32,
            "osName" to "Android",
            "osVersion" to "12L",
        ),
    ),
    StreamClient(
        label = "IOS",
        host = "www.youtube.com",
        clientName = "IOS",
        clientVersion = "19.45.4",
        clientId = "5",
        userAgent = "com.google.ios.youtube/19.45.4 " +
            "(iPhone16,2; U; CPU iOS 18_1_0 like Mac OS X)",
        timeoutMs = 6_000,
        extraClientFields = mapOf(
            "deviceMake" to "Apple",
            "deviceModel" to "iPhone16,2",
            "osName" to "iOS",
            "osVersion" to "18.1.0",
        ),
    ),
)

private fun playerStream(id: String): StreamResult {
    val key = BuildConfig.YT_KEY
    if (key.isBlank()) return StreamResult(null, "API key kosong")
    var lastFailure = "tidak diketahui"
    for (client in STREAM_CLIENTS) {
        val result = playerStreamWithClient(id, key, client)
        if (result.stream != null) return result
        if (!result.failure.isNullOrBlank()) lastFailure = result.failure
    }
    return StreamResult(null, lastFailure)
}

private fun playerStreamWithClient(
    id: String,
    key: String,
    client: StreamClient,
): StreamResult {
    val clientJson = JSONObject()
        .put("clientName", client.clientName)
        .put("clientVersion", client.clientVersion)
        .put("hl", "id")
        .put("gl", "ID")
    for ((k, v) in client.extraClientFields) clientJson.put(k, v)
    val body = JSONObject()
        .put("videoId", id)
        .put("contentCheckOk", true)
        .put("context", JSONObject().put("client", clientJson))
    return try {
        val c = URL(
            "https://${client.host}/youtubei/v1/player" +
                "?key=$key&prettyPrint=false"
        ).openConnection() as HttpURLConnection
        try {
            c.requestMethod = "POST"
            c.connectTimeout = client.timeoutMs
            c.readTimeout = client.timeoutMs
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("User-Agent", client.userAgent)
            c.setRequestProperty("X-Goog-Api-Format-Version", "1")
            c.setRequestProperty("X-YouTube-Client-Name", client.clientId)
            c.setRequestProperty("X-YouTube-Client-Version", client.clientVersion)
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            if (code !in 200..299) {
                return StreamResult(null, "HTTP $code (${client.label})")
            }
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val playability = j.optJSONObject("playabilityStatus")
            val status = playability?.optString("status", "") ?: ""
            if (status != "OK") {
                // Alasan singkat untuk diag, mis.
                // "LOGIN_REQUIRED: Sign in to confirm..." — dipotong
                // dan dibersihkan supaya muat di teks diagnostik.
                val reason = playability?.optString("reason", "")
                    ?.replace(Regex("\\s+"), " ")?.trim()?.take(70).orEmpty()
                val detail = listOf(status, reason)
                    .filter { it.isNotBlank() }.joinToString(": ")
                return StreamResult(
                    null,
                    (detail.ifBlank { "ditolak YouTube" }) +
                        " (${client.label})",
                )
            }
            val formats = j.optJSONObject("streamingData")
                ?.optJSONArray("adaptiveFormats")
                ?: return StreamResult(
                    null, "tanpa streamingData (${client.label})"
                )
            // Pilih bitrate tertinggi yang <=160 kbps supaya stabil di
            // jaringan pas-pasan / layar mati; bitrate tertinggi (mis.
            // 256 kbps) gampang buffering berulang yang terasa seperti
            // ke-pause terus. Kalau semua di atas 160, ambil yang
            // terendah di atasnya; format tanpa bitrate jadi cadangan.
            // Format yang URL-nya tidak langsung tersedia
            // (signatureCipher) dilewati: tidak bisa diputar apa adanya.
            var bestUnder: Pair<String, Int>? = null
            var bestOver: Pair<String, Int>? = null
            var fallback: Pair<String, Int>? = null
            for (i in 0 until formats.length()) {
                val f = formats.optJSONObject(i) ?: continue
                if (!f.optString("mimeType", "").startsWith("audio/mp4")) continue
                val u = f.optString("url", "")
                if (u.isBlank()) continue
                val br = f.optInt("bitrate", 0)
                when {
                    br in 1..160_000 -> {
                        if (br > (bestUnder?.second ?: -1)) bestUnder = u to br
                    }
                    br > 160_000 -> {
                        val overBr = bestOver?.second
                        if (overBr == null || br < overBr) bestOver = u to br
                    }
                    fallback == null -> fallback = u to 0
                }
            }
            val picked = bestUnder ?: bestOver ?: fallback
            if (picked != null) {
                StreamResult(picked, null)
            } else {
                StreamResult(
                    null,
                    "OK tapi tanpa URL audio langsung (${client.label})",
                )
            }
        } finally {
            c.disconnect()
        }
    } catch (e: Exception) {
        StreamResult(
            null,
            "jaringan ${e.javaClass.simpleName} (${client.label})",
        )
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
    // Untuk Dynamic Island: pulau hanya muncul saat aplikasi di luar
    // layar (background), dan sembunyi lagi begitu aplikasi dibuka.
    @Volatile var appInForeground = true
    var lyricOffsetMs by mutableLongStateOf(0L)

    fun lyricOffsetFor(id: String): Long =
        appCtx?.getSharedPreferences("kilau_lyric_offsets", Context.MODE_PRIVATE)
            ?.getLong(id, 0L) ?: 0L

    fun saveLyricOffset(id: String, offsetMs: Long) {
        appCtx?.getSharedPreferences("kilau_lyric_offsets", Context.MODE_PRIVATE)
            ?.edit()?.putLong(id, offsetMs)?.apply()
    }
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
    private var radioGen = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val cache = HashMap<String, List<Track>>()
    // direct = stream langsung sudah prepared & siap bunyi.
    // usingDirect = mesin yang dipilih adalah stream langsung (termasuk
    // saat masih preparing). Kontrol (pause/resume/seek/toggle) harus
    // bercabang pada usingDirect, bukan direct — kalau tidak, menekan
    // jeda saat lagu masih loading justru mengirim perintah ke WebView
    // dan lagu tetap bunyi begitu prepared.
    @Volatile var direct = false
    @Volatile var usingDirect = false
    // Niat terakhir pengguna: true = ingin bunyi, false = ingin jeda.
    // Dipakai saat lagu selesai loading (onPrepared / WebView ready)
    // supaya jeda yang ditekan saat loading tidak diabaikan.
    @Volatile var wantPlay = false
    // Posisi (detik) yang harus diteruskan saat pindah mesin atau saat
    // seek dilakukan sebelum stream siap; null = mulai dari awal.
    @Volatile private var pendingSeekSec: Double? = null
    // Penanda generasi load: hasil load lama (mis. lagu yang sama
    // diputar ulang) tidak boleh menimpa load yang lebih baru.
    @Volatile private var loadGen = 0
    private var mp: MediaPlayer? = null
    private var loadJob: Job? = null
    private var pollJob: Job? = null
    private var watchJob: Job? = null
    // Bitrate stream langsung yang sedang dipakai (kbps, 0 = tidak tahu),
    // untuk diagnostik yang bisa dilaporkan pengguna.
    @Volatile private var streamKbps = 0
    // Berapa kali watchdog sudah memuat ulang stream langsung yang macet
    // untuk lagu ini; direset saat posisi maju lagi / ganti lagu.
    private var directStuckRetries = 0
    // Pemulihan WebView yang berhenti sendiri: dibatasi per lagu dan
    // diberi cooldown supaya tidak loop melawan sistem.
    private var webAutoPauseRecoveries = 0
    private var lastWebRecoveryAt = 0L
    private var webRecoveryJob: Job? = null

    private fun directDiag(): String =
        if (streamKbps > 0) {
            "mesin: stream audio langsung $streamKbps kbps (build ${BuildConfig.BUILD_NUMBER})"
        } else {
            "mesin: stream audio langsung (build ${BuildConfig.BUILD_NUMBER})"
        }

    fun shouldKeepWebAlive(): Boolean = current != null

    fun postMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun startService() {
        val ctx = appCtx ?: return
        if (!KilauMusicService.start(ctx) && current != null) {
            // startForegroundService dari background bisa ditolak sistem.
            // Service normalnya sudah dinyalakan saat play() ketika app
            // masih di foreground; kalau tetap gagal, beri tahu lewat diag
            // alih-alih diam-diam musik mati saat layar dikunci.
            diag = "service background gagal dimulai — buka app sekali, lalu putar lagu"
        }
    }

    // Penjaga macet: kalau posisi tidak maju saat "memutar" atau
    // buffering, pindah mesin (langsung ↔ WebView) sekali otomatis,
    // meneruskan posisi terakhir (dulu selalu mulai lagi dari 0).
    // Stream langsung diberi waktu lebih lama (30 dtk): di background
    // buffering sesaat itu wajar, dan memindahkannya ke WebView justru
    // rawan dibekukan sistem. WebView tetap 12 dtk.
    private fun startWatchdog() {
        watchJob?.cancel()
        var lastPos = -1L
        var stuck = 0
        watchJob = scope.launch {
            while (isActive) {
                delay(1000)
                val t = current ?: continue
                if (!wantPlay || loadJob?.isActive == true) {
                    stuck = 0
                    continue
                }
                if (pState == 1 || pState == 3) {
                    if (posMs == lastPos) {
                        stuck++
                    } else {
                        // Posisi maju lagi: lagu sehat, hitungan retry
                        // stream macet boleh mulai dari nol lagi.
                        stuck = 0
                        lastPos = posMs
                        directStuckRetries = 0
                    }
                    val limit = if (usingDirect) 30 else 12
                    if (stuck >= limit) {
                        stuck = 0
                        val atSec = posMs / 1000.0
                        if (usingDirect && directStuckRetries == 0) {
                            // Percobaan pertama: muat ulang stream
                            // langsung dengan URL segar dari posisi
                            // terakhir. Langsung pindah ke WebView
                            // justru rawan auto-pause (1dp/background).
                            directStuckRetries++
                            diag = "stream langsung macet/buffering lama — " +
                                "muat ulang URL segar dari posisi terakhir"
                            val gen = ++loadGen
                            loadJob = scope.launch {
                                val stream = withContext(Dispatchers.IO) {
                                    runCatching { playerStream(safeId(t.id)) }.getOrNull()?.stream
                                }
                                if (gen != loadGen || current?.id != t.id || !wantPlay) return@launch
                                if (stream != null) {
                                    startDirect(t.id, stream.first, atSec, stream.second / 1000)
                                    diag = "stream dimuat ulang — " + directDiag()
                                } else {
                                    diag = "muat ulang stream gagal — pindah ke WebView " +
                                        "di posisi terakhir"
                                    stopDirect()
                                    webLoad(safeId(t.id), atSec)
                                }
                            }
                        } else if (usingDirect) {
                            diag = "stream langsung masih macet — pindah ke WebView " +
                                "di posisi terakhir"
                            stopDirect()
                            webLoad(safeId(t.id), atSec)
                        } else {
                            // WebView macet: coba stream langsung dulu
                            // (lebih tahan background), baru muat ulang
                            // WebView dari posisi terakhir.
                            diag = "WebView macet — coba stream langsung"
                            val gen = ++loadGen
                            loadJob = scope.launch {
                                val stream = withContext(Dispatchers.IO) {
                                    runCatching { playerStream(safeId(t.id)) }.getOrNull()?.stream
                                }
                                if (gen != loadGen || current?.id != t.id || !wantPlay) return@launch
                                if (stream != null) {
                                    startDirect(t.id, stream.first, atSec, stream.second / 1000)
                                    diag = "WebView macet — pindah ke " + directDiag()
                                } else {
                                    webLoad(safeId(t.id), atSec)
                                }
                            }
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

    // Kepemilikan audio focus PER MESIN — ini akar loop pause <1 detik
    // yang dilaporkan pengguna (diag bergantian "audio focus hilang"
    // dan "WebView berhenti sendiri"):
    //  - Mesin stream langsung (MediaPlayer): APLIKASI yang memegang
    //    audio focus lewat focusDirect(), listener ini yang menjeda.
    //  - Mesin WebView: Chromium meminta audio focus SENDIRI saat
    //    video YouTube bunyi. Kalau aplikasi juga memegang focus,
    //    sistem mengirim AUDIOFOCUS_LOSS ke listener ini begitu
    //    WebView mulai bunyi -> pauseNow() -> gpPause(). Tekan play
    //    -> aplikasi minta focus lagi -> gpPlay() -> WebView minta
    //    focus lagi -> LOSS lagi -> pause. Berulang terus, di semua
    //    output (speaker/Bluetooth/kabel).
    // Jadi listener ini HANYA bertindak untuk mesin direct. Untuk
    // WebView, focus dilepas (abandonFocus di webLoad) dan Chromium
    // yang mengelolanya; bila aplikasi lain benar-benar mengambil
    // alih, WebView akan pause dan jalur pemulihan auto-pause
    // (batas 3x + cooldown) yang menangani.
    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (!usingDirect) {
            // Bukan mesin kita yang memegang focus. Jangan pauseNow,
            // jangan diag "aplikasi lain" yang menyesatkan. GAIN yang
            // nyasar ke sini juga tidak boleh membunyikan apa-apa.
            resumeOnFocus = false
            return@OnAudioFocusChangeListener
        }
        when (change) {
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> {
                // Termasuk saat masih buffering/loading (wantPlay true
                // tapi belum bunyi): jangan sampai lagu tiba-tiba bunyi
                // menimpa app lain begitu selesai loading.
                if (wantPlay) {
                    resumeOnFocus = true
                    pauseNow()
                    diag = "jeda sementara: audio focus diambil aplikasi lain/" +
                        "panggilan — akan lanjut otomatis"
                }
            }
            AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> {
                // Suara singkat (notifikasi dll): sistem mengecilkan
                // volume kita, lagu TIDAK dijeda total. Jangan sentuh
                // wantPlay/resumeOnFocus di sini.
                if (wantPlay) {
                    diag = "volume dikecilkan sementara oleh sistem " +
                        "(notifikasi/aplikasi lain), lagu tetap jalan"
                }
            }
            AudioManager.AUDIOFOCUS_LOSS -> {
                resumeOnFocus = false
                if (wantPlay) {
                    pauseNow()
                    diag = "jeda: audio focus hilang, aplikasi lain mengambil " +
                        "alih — tekan play untuk lanjut"
                }
            }
            AudioManager.AUDIOFOCUS_GAIN -> {
                if (resumeOnFocus) {
                    resumeOnFocus = false
                    diag = "audio focus kembali — melanjutkan lagu"
                    resume()
                }
            }
        }
    }

    // Minta audio focus HANYA untuk mesin stream langsung: (1) etika
    // app musik, (2) ROM seperti MIUI/XOS hanya mengizinkan audio
    // bertahan di background untuk app yang memegang fokus audio.
    // JANGAN panggil ini untuk mesin WebView atau saat stream masih
    // dicari — Chromium meminta focus sendiri dan keduanya akan
    // berebut (lihat catatan di focusListener).
    private fun focusDirect() {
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
            // Hasil permintaan dicatat di diag saja, pemutaran tidak
            // diblokir: sebagian OEM mengembalikan gagal semu padahal
            // audio tetap bisa bunyi.
            if (a.requestAudioFocus(req) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) {
                diag = "permintaan audio focus ditolak sistem — lagu tetap " +
                    "dicoba putar, tapi bisa dijeda aplikasi lain"
            }
        }
    }

    // Lepas audio focus aplikasi. Wajib saat beralih ke mesin WebView
    // supaya Chromium bisa memegang focus tanpa dilawan listener
    // aplikasi. Objek request disimpan untuk dipakai lagi saat
    // kembali ke stream langsung; melepas request yang sedang tidak
    // dipegang tidak berbahaya.
    private fun abandonFocus() {
        val req = focusReq ?: return
        runCatching { am?.abandonAudioFocusRequest(req) }
    }

    fun load(id: String, startSec: Double = 0.0) {
        val s = safeId(id)
        val gen = ++loadGen
        loadJob?.cancel()
        stopDirect()
        pendingSeekSec = if (startSec > 0) startSec else null
        pState = if (wantPlay) 3 else 2
        // Mesin utama: stream audio langsung. Kalau YouTube menolak
        // (login/poToken), jatuh otomatis ke pemutar WebView iframe.
        loadJob = scope.launch {
            val hasil = withContext(Dispatchers.IO) {
                runCatching { playerStream(s) }.getOrNull()
            }
            if (gen != loadGen || current?.id != id) return@launch
            val atSec = pendingSeekSec ?: 0.0
            val stream = hasil?.stream
            if (stream != null) {
                startDirect(id, stream.first, atSec, stream.second / 1000)
                diag = directDiag()
            } else {
                // Bedakan API key kosong vs benar-benar ditolak: kalau
                // key kosong, mesin SELALU WebView dan musik di
                // background memang rawan dibunuh sistem (mis. XOS) —
                // itu masalah build, bukan lagu. Key-nya sendiri tidak
                // pernah ditampilkan.
                diag = if (BuildConfig.YT_KEY.isBlank()) {
                    "mesin: WebView embed — API key kosong di build ini " +
                        "(build ${BuildConfig.BUILD_NUMBER}), background rawan mati"
                } else {
                    // Sebut alasan terakhir dari YouTube (mis.
                    // LOGIN_REQUIRED) supaya kegagalan berikutnya
                    // langsung terdiagnosis, bukan sekadar "ditolak".
                    "mesin: WebView embed (stream langsung gagal: " +
                        "${hasil?.failure ?: "tidak diketahui"}, " +
                        "build ${BuildConfig.BUILD_NUMBER})"
                }
                webLoad(s, atSec)
            }
        }
    }

    // Muat lagu di WebView dari posisi tertentu. Kalau pengguna sedang
    // ingin jeda (wantPlay=false), lagu hanya di-cue, tidak dibunyikan.
    private fun webLoad(s: String, startSec: Double = 0.0) {
        direct = false
        usingDirect = false
        // Beralih ke WebView: lepas audio focus aplikasi SEBELUM video
        // dimuat/dibunyikan, supaya permintaan focus dari Chromium
        // tidak dibalas AUDIOFOCUS_LOSS ke listener aplikasi yang
        // lalu menjeda lagu yang baru mulai (<1 detik).
        resumeOnFocus = false
        abandonFocus()
        pendingSeekSec = if (startSec > 0) startSec else null
        wakeWeb()
        if (ready) {
            pending = null
            pendingSeekSec = null
            if (wantPlay) js("gpLoad('$s', $startSec)") else js("gpCue('$s', $startSec)")
        } else {
            pending = s
        }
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

    private fun startDirect(id: String, url: String, startSec: Double = 0.0, kbps: Int = 0) {
        stopDirect()
        usingDirect = true
        streamKbps = kbps
        pendingSeekSec = if (startSec > 0) startSec else null
        // Hentikan video WebView SEPENUHNYA (bukan hanya pause) supaya
        // tidak dobel bunyi dan WebView yang ter-pause tidak ikut
        // meminta/memegang audio focus + media session melawan
        // MediaPlayer. usingDirect sudah true di atas, jadi event
        // state dari stop ini diabaikan PlayerBridge. Beralih kembali
        // ke WebView tetap bisa: webLoad memuat lagu dari posisi
        // terakhir dengan gpLoad.
        js("gpStop()")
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
            webLoad(safeId(id), pendingSeekSec ?: 0.0)
            return
        }
        m.setOnInfoListener { mm, what, _ ->
            if (mp !== mm) return@setOnInfoListener false
            when (what) {
                // Buffering hanya ditampilkan kalau memang ingin bunyi;
                // kalau pengguna sudah jeda, status tetap jeda. Alasannya
                // ditulis ke diag supaya "ke-pause" yang sebenarnya
                // buffering tidak terlihat seperti pause misterius.
                MediaPlayer.MEDIA_INFO_BUFFERING_START -> if (wantPlay) {
                    pState = 3
                    diag = "buffering stream langsung" +
                        (if (streamKbps > 0) " $streamKbps kbps" else "") +
                        " — jaringan lambat/stream macet, menunggu…"
                }
                MediaPlayer.MEDIA_INFO_BUFFERING_END -> if (mm.isPlaying) {
                    pState = 1
                    posAt = System.currentTimeMillis()
                    if (diag?.startsWith("buffering") == true) diag = directDiag()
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
            // Teruskan posisi pindah-mesin / seek saat loading, jangan
            // selalu mulai dari 0.
            val atSec = pendingSeekSec ?: 0.0
            pendingSeekSec = null
            if (atSec > 0) runCatching { mm.seekTo((atSec * 1000).toInt()) }
            posMs = (atSec * 1000).toLong()
            posAt = System.currentTimeMillis()
            if (wantPlay) {
                // Mesin direct siap bunyi: di sinilah aplikasi meminta
                // audio focus (bukan di play/resume generik).
                focusDirect()
                runCatching { mm.start() }
                pState = 1
                startService()
            } else {
                // Pengguna menekan jeda saat lagu masih loading:
                // hormati, jangan bunyikan tiba-tiba.
                pState = 2
            }
            pollJob?.cancel()
            pollJob = scope.launch {
                while (isActive) {
                    val cur = mp ?: break
                    runCatching {
                        if (cur.isPlaying) {
                            posMs = cur.currentPosition.toLong()
                            posAt = System.currentTimeMillis()
                            pState = 1
                            if (diag?.startsWith("buffering") == true) diag = directDiag()
                        } else if (wantPlay && pState != 2) {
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
            if (wantPlay) next()
        }
        m.setOnErrorListener { mm, _, _ ->
            if (mp !== mm) return@setOnErrorListener true
            // Stream putus/ditolak di tengah jalan: kembali ke WebView
            // dari posisi terakhir, bukan dari awal.
            diag = "stream langsung putus — kembali ke WebView di posisi terakhir"
            val atSec = runCatching { mm.currentPosition / 1000.0 }.getOrNull()
                ?.takeIf { it > 0 } ?: (posMs / 1000.0)
            stopDirect()
            current?.let { webLoad(safeId(it.id), atSec) }
            true
        }
        pState = if (wantPlay) 3 else 2
        mp = m
        runCatching { m.prepareAsync() }.onFailure {
            val atSec = pendingSeekSec ?: 0.0
            stopDirect()
            webLoad(safeId(id), atSec)
        }
    }

    fun play(list: List<Track>, i: Int) {
        if (i !in list.indices) return
        queue = list
        qIndex = i
        current = list[i]
        MusicHistory.record(list[i])
        webErrors = 0
        directStuckRetries = 0
        webAutoPauseRecoveries = 0
        webRecoveryJob?.cancel()
        resumeOnFocus = false
        wantPlay = true
        // TIDAK minta audio focus di sini: mesin belum tentu direct.
        // Focus diminta di onPrepared bila stream langsung, atau
        // dipegang Chromium sendiri bila jatuh ke WebView.
        // Service dinyalakan SEKARANG selagi app masih di foreground
        // (termasuk saat lagu masih loading), supaya tidak perlu
        // startForegroundService dari background yang bisa ditolak.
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
        directStuckRetries = 0
        webAutoPauseRecoveries = 0
        webRecoveryJob?.cancel()
        resumeOnFocus = false
        wantPlay = true
        // TIDAK minta audio focus di sini: mesin belum tentu direct.
        // Focus diminta di onPrepared bila stream langsung, atau
        // dipegang Chromium sendiri bila jatuh ke WebView.
        // Service dinyalakan SEKARANG selagi app masih di foreground
        // (termasuk saat lagu masih loading), supaya tidak perlu
        // startForegroundService dari background yang bisa ditolak.
        startService()
        posMs = 0L
        durS = 0.0
        radioOrder = emptyList()
        radioSeeds.clear()
        val gen = ++radioGen
        LyricsState.reset()
        load(t.id)
        startWatchdog()
        scope.launch { extendRadio(t, gen) }
    }

    // Ambil "My Mix" dari YouTube untuk lagu benih, tambahkan ke antrian.
    // Satu radio YouTube mentok sekitar 50 lagu dan isinya cenderung
    // satu pola. Supaya antrian panjang dan tidak monoton ("template"),
    // setelah gelombang pertama kita ambil radio lanjutan dari beberapa
    // lagu berbeda channel di gelombang itu, lalu hasilnya diselingi
    // dan didedupe. Target antrian ratusan lagu, bukan 50.
    private suspend fun extendRadio(seed: Track, gen: Int = radioGen) {
        if (!radioSeeds.add(seed.id)) return
        try {
            val first = withContext(Dispatchers.IO) {
                parseRadio(httpPost("next", itBody(videoId = seed.id)), seed.id)
            }
            if (gen != radioGen) return
            if (first.isEmpty()) return
            appendRadio(first, gen)
            // Benih lanjutan: lagu-lagu dari channel berbeda, tersebar
            // di gelombang pertama, supaya arah radionya bercabang.
            val extraSeeds = first
                .filter { it.id != seed.id }
                .distinctBy { it.channel.lowercase() }
                .filterIndexed { i, _ -> i % 3 == 1 }
                .take(5)
            for (extra in extraSeeds) {
                if (gen != radioGen) return
                if (queue.size >= 300) return
                if (!radioSeeds.add(extra.id)) continue
                val wave = runCatching {
                    withContext(Dispatchers.IO) {
                        parseRadio(httpPost("next", itBody(videoId = extra.id)), extra.id)
                    }
                }.getOrNull() ?: continue
                if (gen != radioGen) return
                appendRadio(wave, gen)
            }
        } catch (_: Exception) {
        }
    }

    private fun appendRadio(radio: List<Track>, gen: Int) {
        if (gen != radioGen || radio.isEmpty()) return
        radioOrder = radioOrder + radio
        val played = queue.take(qIndex + 1)
        val queuedIds = queue.map { it.id }.toHashSet()
        val queuedTitles = queue.map {
            (it.title + "|" + it.channel).lowercase()
        }.toHashSet()
        // Batasi lagu dari channel yang sama di antrian mendatang
        // supaya tidak berderet satu artis terus.
        val channelCount = HashMap<String, Int>()
        for (t in queue.drop(qIndex + 1)) {
            val c = t.channel.lowercase()
            channelCount[c] = (channelCount[c] ?: 0) + 1
        }
        val fresh = ArrayList<Track>()
        for (t in radio) {
            val key = (t.title + "|" + t.channel).lowercase()
            val c = t.channel.lowercase()
            if (t.id in queuedIds || key in queuedTitles) continue
            if ((channelCount[c] ?: 0) >= 4) continue
            queuedIds.add(t.id)
            queuedTitles.add(key)
            channelCount[c] = (channelCount[c] ?: 0) + 1
            fresh.add(t)
        }
        if (fresh.isEmpty()) return
        val rest = queue.drop(qIndex + 1) +
            (if (shuffle) fresh.shuffled() else fresh)
        queue = (played + rest).take(320)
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
        var n = qIndex + 1
        val cur = current
        if (cur != null) {
            val curKey = (cur.title + "|" + cur.channel).lowercase()
            while (n < queue.size &&
                (queue[n].id == cur.id ||
                    (queue[n].title + "|" + queue[n].channel).lowercase() == curKey)
            ) {
                n++
            }
        }
        if (n < queue.size) {
            play(queue, n)
        } else {
            // Antrian radio habis: ambil gelombang baru dari lagu terakhir,
            // lalu lanjut otomatis.
            current?.let { c ->
                scope.launch {
                    extendRadio(c)
                    var n2 = qIndex + 1
                    val curKey = (c.title + "|" + c.channel).lowercase()
                    while (n2 < queue.size &&
                        (queue[n2].id == c.id ||
                            (queue[n2].title + "|" + queue[n2].channel).lowercase() == curKey)
                    ) {
                        n2++
                    }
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
        val target = sec.coerceAtLeast(0.0)
        if (usingDirect) {
            val m = mp
            if (direct && m != null) {
                runCatching {
                    m.seekTo((target * 1000).toInt())
                    posMs = (target * 1000).toLong()
                    posAt = System.currentTimeMillis()
                }
            } else {
                // Stream masih preparing: simpan dulu, diterapkan di
                // onPrepared. Dulu seek saat loading dikirim ke WebView
                // dan hilang begitu saja.
                pendingSeekSec = target
                posMs = (target * 1000).toLong()
                posAt = System.currentTimeMillis()
            }
            return
        }
        pendingSeekSec = if (loadJob?.isActive == true || !ready) target else null
        posMs = (target * 1000).toLong()
        posAt = System.currentTimeMillis()
        js("gpSeek($target)")
    }

    private fun pauseNow() {
        // Jangan batalkan loadJob: niat jeda dicatat di wantPlay dan
        // dihormati saat loading selesai, sehingga resume sesudahnya
        // tetap bisa membunyikan lagu yang sama.
        wantPlay = false
        if (usingDirect) {
            val m = mp
            if (direct && m != null) {
                runCatching { if (m.isPlaying) m.pause() }
            }
            // Kalau masih preparing, onPrepared akan melihat
            // wantPlay=false dan tidak membunyikan lagu.
            pState = 2
            return
        }
        js("gpPause()")
        pState = 2
    }

    // reason diisi untuk pause yang bukan dari tombol di layar
    // (MediaSession sistem/headset, service ditutup) supaya pengguna
    // bisa melihat kenapa lagu berhenti.
    fun pause(reason: String? = null) {
        resumeOnFocus = false
        pauseNow()
        if (reason != null) diag = reason
    }

    fun resume() {
        val t = current ?: return
        wantPlay = true
        // Play manual = niat baru pengguna; batas pemulihan otomatis
        // WebView boleh mulai dari nol lagi.
        webAutoPauseRecoveries = 0
        // Audio focus TIDAK diminta generik di sini: itu pemicu loop
        // rebutan focus dengan WebView. Cabang direct meminta di
        // bawah, cabang WebView justru melepasnya.
        startService()
        if (!usingDirect && loadJob?.isActive != true && (pState == 0 || pState == -1)) {
            // Lagu sudah berakhir / mesin belum pernah dimuat: gpPlay()
            // saja tidak akan membunyikan apa-apa, muat ulang dari awal.
            diag = "memuat ulang lagu dari awal"
            posMs = 0L
            load(t.id)
            return
        }
        if (usingDirect) {
            val m = mp
            if (direct && m != null) {
                // Resume stream langsung: aplikasi yang memegang focus.
                focusDirect()
                runCatching {
                    m.start()
                    pState = 1
                    posAt = System.currentTimeMillis()
                }
            } else {
                // Masih preparing: onPrepared yang meminta focus lalu
                // membunyikan.
                pState = 3
            }
            return
        }
        if (loadJob?.isActive == true) {
            // Stream masih dicari; hasil load menghormati wantPlay.
            // Focus belum diminta: belum tahu mesinnya apa.
            pState = 3
            return
        }
        // Resume WebView: lepas focus aplikasi, Chromium yang pegang.
        abandonFocus()
        wakeWeb()
        js("gpPlay()")
        if (pState == 2) pState = 3
    }

    fun togglePlay() {
        if (current == null) return
        // Keputusan dari niat + status terakhir, bukan dari isPlaying
        // saja: saat buffering/loading lagu belum bunyi tapi niatnya
        // memutar, jadi tap berikutnya harus menjeda (dan sebaliknya).
        if (wantPlay && (pState == 1 || pState == 3)) {
            pause()
        } else {
            resume()
        }
    }

    fun onReady() {
        ready = true
        if (usingDirect) return
        val p = pending
        pending = null
        if (p != null) {
            val atSec = pendingSeekSec ?: 0.0
            pendingSeekSec = null
            wakeWeb()
            if (wantPlay) js("gpLoad('$p', $atSec)") else js("gpCue('$p', $atSec)")
        } else if (current != null && loadJob?.isActive != true) {
            // WebView baru siap (mis. setelah activity dibuat ulang):
            // cue lagu saat ini di posisi terakhir, jangan bunyikan
            // sendiri tanpa niat pengguna.
            val atSec = posMs / 1000.0
            if (wantPlay) js("gpLoad('${safeId(current!!.id)}', $atSec)")
            else js("gpCue('${safeId(current!!.id)}', $atSec)")
        }
    }

    // Embed WebView error: coba sekali lagi lewat stream langsung dulu;
    // kalau tetap gagal baru lanjut lagu berikutnya (tidak gonta-ganti
    // instan seperti v0.2.1). Posisi terakhir diteruskan ke mesin baru.
    fun onError(code: Int = 0) {
        if (usingDirect) return
        val t = current ?: return
        webErrors++
        if (webErrors <= 2) {
            diag = "embed error $code — coba stream langsung"
            val atSec = posMs / 1000.0
            val gen = ++loadGen
            loadJob = scope.launch {
                val s = safeId(t.id)
                val stream = withContext(Dispatchers.IO) {
                    runCatching { playerStream(s) }.getOrNull()?.stream
                }
                if (gen != loadGen || current?.id != t.id) return@launch
                if (stream != null) {
                    startDirect(t.id, stream.first, atSec, stream.second / 1000)
                    diag = "embed error — pindah ke " + directDiag()
                } else if (wantPlay) {
                    msg = "Video ini tidak bisa diputar di aplikasi. Lanjut ke lagu berikutnya."
                    next()
                }
            }
        } else if (wantPlay) {
            msg = "Video ini tidak bisa diputar di aplikasi. Lanjut ke lagu berikutnya."
            next()
        }
    }

    // Status dari pemutar WebView. State 2 (paused) padahal wantPlay
    // masih true berarti pause BUKAN dari pengguna: pause tombol dan
    // pause audio-focus sama-sama menyetel wantPlay=false lebih dulu
    // lewat pauseNow(). Itu auto-pause WebView/sistem, coba pulihkan.
    fun onWebState(state: Int) {
        if (usingDirect) return
        if (state == 1 || state == 2 || state == 3 || state == 0) {
            pState = state
        }
        if (state == 0) {
            if (wantPlay) next()
            return
        }
        if (state == 2 && wantPlay) onWebAutoPaused()
    }

    // WebView berhenti sendiri padahal pengguna ingin memutar. Tunggu
    // sebentar (mungkin hanya transisi), lalu utamakan pindah ke stream
    // langsung dari posisi terakhir; fallback gpPlay(). Dibatasi 3x per
    // lagu dengan cooldown 20 dtk antar pemulihan agar tidak loop
    // melawan sistem; play manual / ganti lagu mereset batasnya.
    fun onWebAutoPaused() {
        val t = current ?: return
        if (!wantPlay || usingDirect || loadJob?.isActive == true) return
        if (webRecoveryJob?.isActive == true) return
        if (webAutoPauseRecoveries >= 3) {
            diag = "WebView berhenti sendiri berulang kali — pemulihan " +
                "otomatis berhenti, tekan play untuk coba lagi"
            return
        }
        val trackId = t.id
        val gen = loadGen
        diag = "WebView berhenti sendiri padahal ingin memutar — " +
            "mencoba pulih otomatis"
        webRecoveryJob = scope.launch {
            val sejakTerakhir = System.currentTimeMillis() - lastWebRecoveryAt
            delay(maxOf(1_800L, 20_000L - sejakTerakhir))
            if (!wantPlay || usingDirect || current?.id != trackId ||
                gen != loadGen || pState != 2 || loadJob?.isActive == true
            ) {
                return@launch
            }
            if (webAutoPauseRecoveries >= 3) {
                diag = "WebView berhenti sendiri berulang kali — pemulihan " +
                    "otomatis berhenti, tekan play untuk coba lagi"
                return@launch
            }
            webAutoPauseRecoveries++
            lastWebRecoveryAt = System.currentTimeMillis()
            val atSec = posMs / 1000.0
            diag = "memulihkan lagu yang dijeda WebView — coba stream " +
                "langsung dari posisi terakhir " +
                "(percobaan $webAutoPauseRecoveries/3)"
            val hasil = withContext(Dispatchers.IO) {
                runCatching { playerStream(safeId(trackId)) }.getOrNull()
            }
            if (!wantPlay || current?.id != trackId || gen != loadGen) return@launch
            val stream = hasil?.stream
            if (stream != null) {
                startDirect(trackId, stream.first, atSec, stream.second / 1000)
                diag = "pulih dari jeda WebView — " + directDiag()
            } else {
                diag = "stream langsung tidak tersedia " +
                    "(${hasil?.failure ?: "tidak diketahui"}) — " +
                    "memutar lagi WebView"
                // Mesin WebView yang memegang audio focus sendiri;
                // jangan minta focus atas nama aplikasi di sini,
                // itu yang dulu memicu rebutan focus <1 detik.
                abandonFocus()
                wakeWeb()
                js("gpPlay()")
                pState = 3
            }
        }
    }

    // App masuk background (layar mati / pindah app): JANGAN menjeda
    // musik. Pastikan foreground service jalan selagi proses masih
    // diizinkan menyalakannya, termasuk saat lagu masih loading
    // (pState 3 / loadJob aktif) — dulu hanya pState 1/3 yang dicek
    // di MainActivity dan jeda-saat-loading membuat service tidak
    // pernah menyala.
    fun onAppBackground() {
        appInForeground = false
        if (current == null) return
        if (wantPlay || pState == 1 || pState == 3) {
            startService()
            if (!usingDirect) wakeWeb()
        }
    }

    fun appResumed() {
        appInForeground = true
        if (!usingDirect) wakeWeb()
    }

    // True selagi URL stream lagu saat ini masih dicari; service tidak
    // boleh quit di celah ini hanya karena WebView belum/tidak ada.
    fun isLoadActive(): Boolean = loadJob?.isActive == true

    // Hentikan total pemutaran (logout / tutup pemutar): jeda kedua
    // mesin, bersihkan antrian, dan matikan foreground service supaya
    // notifikasi tidak tertinggal untuk akun berikutnya.
    fun stopAll() {
        wantPlay = false
        resumeOnFocus = false
        loadGen++
        loadJob?.cancel()
        loadJob = null
        watchJob?.cancel()
        watchJob = null
        webRecoveryJob?.cancel()
        webRecoveryJob = null
        directStuckRetries = 0
        webAutoPauseRecoveries = 0
        stopDirect()
        js("gpStop()")
        abandonFocus()
        pending = null
        pendingSeekSec = null
        current = null
        queue = emptyList()
        qIndex = -1
        pState = -1
        posMs = 0L
        durS = 0.0
        nowPlayingOpen = false
        appCtx?.let { KilauMusicService.stop(it) }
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
    private var homeRefreshCount = 0
    var homeRefreshing by mutableStateOf(false)

    // refresh=true: tarik ulang beranda dengan benih dan urutan yang
    // diacak, supaya lagu yang muncul berganti, bukan itu-itu saja.
    suspend fun popular(refresh: Boolean = false) {
        heading = "Beranda"
        if (refresh) {
            homeRefreshCount++
            homeRefreshing = true
        } else {
            loading = true
        }
        msg = null
        val seedSalt = homeRefreshCount
        val out = ArrayList<Shelf>()
        val top = MusicHistory.top(10)
        if (top.isNotEmpty()) {
            out.add(Shelf("Sering diputar", if (refresh) top.shuffled() else top))
            try {
                val seedTrack = if (refresh) top.random() else top[0]
                val mix = withContext(Dispatchers.IO) {
                    parseRadio(httpPost("next", itBody(videoId = seedTrack.id)), seedTrack.id)
                }
                if (mix.isNotEmpty()) {
                    val mixTracks = (top + mix).distinctBy { it.id }
                    out.add(
                        Shelf(
                            "Mix untuk kamu",
                            if (refresh) mixTracks.shuffled() else mixTracks,
                        )
                    )
                }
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
            out.addAll(
                if (refresh) {
                    home.shuffled().map { Shelf(it.title, it.tracks.shuffled()) }
                } else {
                    home
                }
            )
        } catch (e: Exception) {
            msg = "Gagal memuat: ${e.message ?: ""}"
        }
        shelves = out
        loading = false
        // Query genre bergeser tiap refresh supaya hasil raknya berganti.
        val genreQueries = listOf(
            "Pop Indonesia" to listOf(
                "lagu pop indonesia terpopuler",
                "lagu pop indonesia terbaru",
                "hits pop indonesia",
                "lagu indonesia viral terbaru",
            ),
            "Indie Indonesia" to listOf(
                "lagu indie indonesia terbaik",
                "indie pop indonesia",
                "lagu indie lokal santai",
                "folk indie indonesia",
            ),
            "Rock Indonesia" to listOf(
                "lagu rock indonesia",
                "band rock indonesia legendaris",
                "rock alternatif indonesia",
                "lagu rock indonesia terbaru",
            ),
            "Santai & Akustik" to listOf(
                "lagu santai akustik",
                "akustik indonesia santai",
                "lagu akustik cover indonesia",
                "musik santai sore hari",
            ),
        )
        for ((name, queries) in genreQueries) {
            val q = queries[seedSalt % queries.size]
            try {
                val r = withContext(Dispatchers.IO) {
                    parseTracks(httpPost("search", itBody(query = q))).filterNot(::isDangdut)
                }
                val picked = (if (refresh) r.shuffled() else r).take(14)
                if (picked.isNotEmpty()) shelves = shelves + Shelf(name, picked)
            } catch (_: Exception) {
            }
        }
        homeRefreshing = false
    }

    // Normalisasi judul/kueri untuk pencarian langsung: huruf kecil,
    // tanda baca dibuang, spasi dirapikan. Dengan begitu mengetik "A"
    // menampilkan judul berawalan A, lalu makin lengkap ketikannya
    // makin persis judul yang tampil di urutan teratas.
    private fun normTitle(s: String): String = s.lowercase()
        .replace(Regex("[^a-z0-9 ]"), " ")
        .replace(Regex("\\s+"), " ")
        .trim()

    private fun rankByTitle(tracks: List<Track>, q: String): List<Track> {
        val query = normTitle(q)
        if (query.isBlank()) return tracks
        fun score(t: Track): Int {
            val title = normTitle(t.title)
            return when {
                title == query -> 0
                title.startsWith(query) -> 1
                title.split(' ').any { it.startsWith(query) } -> 2
                title.contains(query) -> 3
                normTitle(t.channel).startsWith(query) -> 4
                normTitle(t.channel).contains(query) -> 5
                else -> 6
            }
        }
        val ranked = tracks.withIndex()
            .sortedWith(compareBy({ score(it.value) }, { it.index }))
            .map { it.value }
        // Tampilkan hanya yang judulnya memang cocok dengan ketikan.
        // Kecocokan nama channel hanya dipakai kalau tidak ada judul
        // yang cocok sama sekali, supaya hasil tidak kosong melompong
        // saat pengguna mencari berdasarkan penyanyi.
        val titleMatches = ranked.filter { score(it) <= 3 }
        return if (titleMatches.isNotEmpty()) titleMatches else ranked.filter { score(it) <= 5 }
    }

    suspend fun search(q: String) {
        heading = "Hasil untuk: $q"
        val key = q.lowercase()
        cache[key]?.let {
            results = rankByTitle(it, q)
            msg = if (results.isEmpty()) "Tidak ada judul yang cocok dengan \"$q\"." else null
            return
        }
        fetch {
            val raw = parseTracks(httpPost("search", itBody(query = q)))
            cache[key] = raw
            rankByTitle(raw, q)
        }
        if (results.isEmpty() && msg == "Tidak ada hasil.") {
            msg = "Tidak ada judul yang cocok dengan \"$q\"."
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
        MusicState.postMain { MusicState.onWebState(state) }
    }

    @JavascriptInterface
    fun onTime(t: Double, d: Double, s: Double) {
        val state = s.toInt()
        MusicState.postMain {
            if (MusicState.usingDirect) return@postMain
            if (state == 1 || state == 2 || state == 3) {
                val sebelumnya = MusicState.pState
                MusicState.posMs = (t * 1000).toLong()
                MusicState.posAt = System.currentTimeMillis()
                MusicState.durS = d
                MusicState.pState = state
                // Cadangan bila onStateChange terlewat: transisi ke
                // paused padahal ingin memutar = auto-pause WebView.
                if (state == 2 && sebelumnya != 2 && MusicState.wantPlay) {
                    MusicState.onWebAutoPaused()
                }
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
var pl=null,ready=false,pendId=null,pendSec=0,pendPlay=true;
function cb(n,a){try{if(window.Android&&Android[n]){Android[n].apply(Android,a||[]);}}catch(e){}}
function onYouTubeIframeAPIReady(){
 pl=new YT.Player('p',{width:'100%',height:'100%',
  playerVars:{playsinline:1,rel:0,fs:0,iv_load_policy:3,origin:location.origin},
  events:{
   onReady:function(){ready=true;cb('onReady');if(pendId){var id=pendId,s=pendSec,ap=pendPlay;pendId=null;if(ap){gpLoad(id,s);}else{gpCue(id,s);}}},
   onStateChange:function(e){cb('onState',[e.data]);},
   onError:function(e){cb('onError',[e.data]);}
  }});
}
// startSeconds diteruskan supaya pindah mesin (stream langsung <->
// WebView) melanjutkan dari posisi terakhir, bukan dari awal.
function gpLoad(id,sec){sec=sec||0;if(!ready){pendId=id;pendSec=sec;pendPlay=true;return;}pl.loadVideoById({videoId:id,startSeconds:sec});}
function gpCue(id,sec){sec=sec||0;if(!ready){pendId=id;pendSec=sec;pendPlay=false;return;}pl.cueVideoById({videoId:id,startSeconds:sec});}
function gpPlay(){if(!ready){pendPlay=true;return;}pl.playVideo();}
function gpPause(){if(!ready){pendPlay=false;return;}pl.pauseVideo();}
function gpStop(){pendPlay=false;pendId=null;if(!ready){return;}try{if(pl.stopVideo){pl.stopVideo();return;}}catch(e){}try{pl.pauseVideo();}catch(e){}}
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

// Unduh satu thumbnail (cek cache dulu). Dipanggil dari IO.
private fun fetchThumb(url: String): ImageBitmap? {
    if (url.isBlank()) return null
    thumbCache[url]?.let { return it }
    val b = runCatching {
        URL(url).openStream().use { BitmapFactory.decodeStream(it) }
    }.getOrNull() ?: return null
    val ib = b.asImageBitmap()
    thumbCache[url] = ib
    return ib
}

// Cover HD: tampilkan versi kecil/cache SEKARANG (fallbackUrl dari
// track.thumb ikut diunduh bila belum ada di cache — lagu radio yang
// thumbnail-nya belum pernah dirender dulu bisa blank lama karena
// mqdefault hanya dibaca dari cache, tidak pernah diunduh), lalu
// tingkatkan ke HD (maxresdefault, jatuh ke hqdefault) di belakang.
// remember(id, fallbackUrl) membuat gambar langsung reset saat ganti
// lagu, dan hasil unduhan lama tidak ditulis bila effect sudah batal
// (lagu sudah berganti) supaya cover lagu lama tidak menimpa yang baru.
@Composable
fun rememberHdThumb(id: String, fallbackUrl: String = ""): ImageBitmap? {
    val maxUrl = "https://i.ytimg.com/vi/$id/maxresdefault.jpg"
    val hqUrl = "https://i.ytimg.com/vi/$id/hqdefault.jpg"
    val mqUrl = "https://i.ytimg.com/vi/$id/mqdefault.jpg"
    var bmp by remember(id, fallbackUrl) {
        mutableStateOf(
            if (id.isBlank()) null
            else thumbCache[maxUrl] ?: thumbCache[hqUrl] ?: thumbCache[mqUrl]
                ?: thumbCache[fallbackUrl]
        )
    }
    LaunchedEffect(id, fallbackUrl) {
        if (id.isBlank()) {
            bmp = null
            return@LaunchedEffect
        }
        thumbCache[maxUrl]?.let {
            bmp = it
            return@LaunchedEffect
        }
        // 1) Versi kecil dulu supaya cover cepat muncul.
        if (bmp == null) {
            val small = withContext(Dispatchers.IO) {
                fetchThumb(fallbackUrl.ifBlank { mqUrl }) ?: fetchThumb(mqUrl)
            }
            if (!isActive) return@LaunchedEffect
            if (small != null && bmp == null) bmp = small
        }
        // 2) Tingkatkan ke HD diam-diam.
        val hd = withContext(Dispatchers.IO) {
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
                    // maxres tidak ada (YouTube mengembalikan placeholder
                    // kecil): ingat supaya tidak dicoba lagi.
                    noMaxResIds.add(id)
                }
            }
            null
        }
        if (isActive && hd != null) bmp = hd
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
        val loaded = withContext(Dispatchers.IO) { fetchThumb(url) }
        // Jangan tulis hasil unduhan URL lama setelah ganti lagu.
        if (isActive && loaded != null) bmp = loaded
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
        // applicationContext: WebView 1dp ini tidak butuh Activity, dan
        // tidak menahan Activity lama saat layar dibuat ulang.
        BackgroundWebView(ctx.applicationContext).apply {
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
            // Hanya lepas referensi kalau masih WebView ini (PlayerBox
            // baru bisa saja sudah memasang WebView pengganti).
            if (MusicState.web === web) {
                MusicState.web = null
                MusicState.ready = false
            }
            // JANGAN stopDirect() di sini: dispose bisa terjadi karena
            // komposisi dibuat ulang (rotasi, ganti layar) sementara
            // stream langsung harus tetap bunyi di background.
            // Penghentian eksplisit lewat MusicState.stopAll() (logout)
            // atau tombol tutup di notifikasi.
            if (!MusicState.usingDirect) {
                runCatching { web.evaluateJavascript("gpPause()", null) }
            }
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier)
}
