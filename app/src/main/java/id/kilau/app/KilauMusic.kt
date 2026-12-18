package id.kilau.app

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.text.Html
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

data class Track(val id: String, val title: String, val channel: String, val thumb: String)

class LyricLine(val timeMs: Long, val text: String)

private const val API = "https://www.googleapis.com/youtube/v3/"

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

private fun parseVideos(json: String): List<Track> {
    val j = JSONObject(json)
    if (j.has("error")) error(j.getJSONObject("error").optString("message", "Gagal"))
    val items = j.optJSONArray("items") ?: return emptyList()
    val out = ArrayList<Track>()
    for (i in 0 until items.length()) {
        val o = items.getJSONObject(i)
        val sn = o.optJSONObject("snippet") ?: continue
        val st = o.optJSONObject("status")
        if (st != null && !st.optBoolean("embeddable", true)) continue
        val idv = o.opt("id")
        val id = if (idv is JSONObject) idv.optString("videoId") else o.optString("id")
        if (id.isBlank()) continue
        out.add(
            Track(
                id, clean(sn.optString("title")), clean(sn.optString("channelTitle")),
                "https://i.ytimg.com/vi/$id/mqdefault.jpg",
            ),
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
    private val cache = HashMap<String, List<Track>>()

    private fun js(code: String) {
        val w = web ?: return
        w.post { w.evaluateJavascript(code, null) }
    }

    fun load(id: String) {
        val s = safeId(id)
        if (ready) js("gpLoad('$s')") else pending = s
    }

    fun play(list: List<Track>, i: Int) {
        if (i !in list.indices) return
        queue = list
        qIndex = i
        current = list[i]
        posMs = 0L
        durS = 0.0
        LyricsState.reset()
        load(list[i].id)
    }

    fun next() {
        val n = qIndex + 1
        if (n < queue.size) play(queue, n)
    }

    fun prev() {
        val p = qIndex - 1
        if (p >= 0) play(queue, p)
    }

    fun seekTo(sec: Double) {
        js("gpSeek($sec)")
    }

    fun togglePlay() {
        js(if (pState == 1) "gpPause()" else "gpPlay()")
    }

    fun onReady() {
        ready = true
        val p = pending
        pending = null
        if (p != null) js("gpLoad('$p')") else current?.let { js("gpCue('${safeId(it.id)}')") }
    }

    fun onError() {
        msg = "Video ini tidak bisa diputar di aplikasi. Lanjut ke lagu berikutnya."
        next()
    }

    fun appPaused() {
        val w = web ?: return
        js("gpPause()")
        w.post { w.onPause() }
    }

    fun appResumed() {
        val w = web ?: return
        w.post { w.onResume() }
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
            msg = if (m.contains("quota", ignoreCase = true)) {
                "Kuota pencarian harian habis. Coba lagi besok, atau tempel tautan YouTube langsung."
            } else {
                "Gagal memuat: $m"
            }
        } finally {
            loading = false
        }
    }

    suspend fun popular() {
        heading = "Populer sekarang"
        fetch {
            val base = API + "videos?part=snippet,status&chart=mostPopular&regionCode=ID&maxResults=25&key=" + BuildConfig.YT_KEY
            runCatching { parseVideos(httpGet("$base&videoCategoryId=10")) }.getOrNull()
                ?.takeIf { it.isNotEmpty() }
                ?: parseVideos(httpGet(base))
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
            val u = API + "search?part=snippet&type=video&videoEmbeddable=true&videoCategoryId=10&maxResults=20&q=" +
                URLEncoder.encode(q, "UTF-8") + "&key=" + BuildConfig.YT_KEY
            parseVideos(httpGet(u)).also { cache[key] = it }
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
            play(results, 0)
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
        MusicState.onReady()
    }

    @JavascriptInterface
    fun onState(s: Double) {
        MusicState.pState = s.toInt()
        if (s.toInt() == 0) MusicState.next()
    }

    @JavascriptInterface
    fun onTime(t: Double, d: Double, s: Double) {
        MusicState.posMs = (t * 1000).toLong()
        MusicState.posAt = System.currentTimeMillis()
        MusicState.durS = d
        MusicState.pState = s.toInt()
    }

    @JavascriptInterface
    fun onError(c: Double) {
        MusicState.onError()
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
function gpSeek(s){if(ready){pl.seekTo(s,true);}}
setInterval(function(){if(ready&&pl&&pl.getCurrentTime){cb('onTime',[pl.getCurrentTime()||0,pl.getDuration()||0,pl.getPlayerState()]);}},500);
</script>
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()

private val thumbCache = HashMap<String, ImageBitmap>()

@Composable
fun rememberThumb(url: String): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(thumbCache[url], url) {
        if (value == null) {
            value = withContext(Dispatchers.IO) {
                runCatching {
                    URL(url).openStream().use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                }.getOrNull()
            }?.also { thumbCache[url] = it }
        }
    }
    return bmp
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlayerBox(modifier: Modifier) {
    val ctx = LocalContext.current
    val web = remember {
        WebView(ctx).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            setBackgroundColor(android.graphics.Color.BLACK)
            webChromeClient = WebChromeClient()
            webViewClient = WebViewClient()
            addJavascriptInterface(PlayerBridge(), "Android")
            loadDataWithBaseURL("https://id.kilau.app", PLAYER_HTML, "text/html", "UTF-8", null)
        }
    }
    DisposableEffect(web) {
        MusicState.ready = false
        MusicState.web = web
        onDispose {
            MusicState.web = null
            MusicState.ready = false
            runCatching { web.evaluateJavascript("gpPause()", null) }
            (web.parent as? ViewGroup)?.removeView(web)
            web.destroy()
        }
    }
    AndroidView(factory = { web }, modifier = modifier)
}
