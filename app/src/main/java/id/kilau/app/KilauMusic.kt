package id.kilau.app

import android.annotation.SuppressLint
import android.graphics.BitmapFactory
import android.text.Html
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Track(val id: String, val title: String, val channel: String, val thumb: String)

private const val API = "https://www.googleapis.com/youtube/v3/"

private fun httpGet(u: String): String {
    val c = URL(u).openConnection() as HttpURLConnection
    try {
        c.connectTimeout = 8000
        c.readTimeout = 8000
        c.setRequestProperty("User-Agent", "gabsy-app")
        val stream = if (c.responseCode in 200..299) c.inputStream else c.errorStream
        return stream?.bufferedReader()?.use { it.readText() } ?: ""
    } finally {
        c.disconnect()
    }
}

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

object MusicState {
    var results by mutableStateOf<List<Track>>(emptyList())
    var heading by mutableStateOf("Populer sekarang")
    var queue by mutableStateOf<List<Track>>(emptyList())
    var qIndex by mutableIntStateOf(-1)
    var current by mutableStateOf<Track?>(null)
    var loading by mutableStateOf(false)
    var msg by mutableStateOf<String?>(null)
    @Volatile var web: WebView? = null
    @Volatile var ready = false
    @Volatile var pending: String? = null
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
    fun onReady() = MusicState.onReady()

    @JavascriptInterface
    fun onState(s: Double) {
        if (s.toInt() == 0) MusicState.next()
    }

    @JavascriptInterface
    fun onError(c: Double) = MusicState.onError()
}

private val thumbCache = HashMap<String, ImageBitmap>()

@Composable
private fun rememberThumb(url: String): ImageBitmap? {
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
private fun PlayerBox(modifier: Modifier) {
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
            loadUrl(SITE + "player.html")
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

@Composable
private fun TrackRow(t: Track, selected: Boolean, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Gabsy.Ink.copy(alpha = .08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(Gabsy.Panel)) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                t.title, fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(t.channel, fontSize = 12.sp, color = Gabsy.Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
fun MusicScreen() {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        if (MusicState.results.isEmpty()) MusicState.popular()
    }
    fun submit() {
        val t = q.trim()
        if (t.isEmpty()) {
            scope.launch { MusicState.popular() }
            return
        }
        val id = videoIdOf(t)
        scope.launch { if (id != null) MusicState.playLink(id) else MusicState.search(t) }
    }
    val cur = MusicState.current

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Musik", fontWeight = FontWeight.ExtraBold, fontSize = 26.sp,
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 8.dp),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q,
                onValueChange = { q = it },
                placeholder = { Text("Cari lagu atau tempel tautan") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit() }),
                modifier = Modifier.weight(1f),
            )
            TextButton(onClick = { submit() }) { Text("Cari") }
        }
        PlayerBox(
            Modifier
                .padding(horizontal = 20.dp, vertical = 12.dp)
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(16.dp)),
        )
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    cur?.title ?: "Pilih lagu untuk diputar",
                    fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis,
                )
                if (cur != null) {
                    Text(cur.channel, fontSize = 12.sp, color = Gabsy.Mute, maxLines = 1)
                }
            }
            TextButton(onClick = { MusicState.prev() }, enabled = MusicState.qIndex > 0) {
                Text("‹", fontSize = 28.sp)
            }
            TextButton(
                onClick = { MusicState.next() },
                enabled = MusicState.qIndex in 0 until MusicState.queue.size - 1,
            ) { Text("›", fontSize = 28.sp) }
        }
        HorizontalDivider(color = Gabsy.Line, modifier = Modifier.padding(top = 8.dp))
        Text(
            MusicState.heading, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Gabsy.Mute,
            modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
        )
        MusicState.msg?.let {
            Text(
                it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
        }
        if (MusicState.loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(contentPadding = PaddingValues(bottom = 140.dp)) {
                itemsIndexed(MusicState.results, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, cur?.id == t.id) { MusicState.play(MusicState.results, i) }
                }
                item {
                    Text(
                        "Diputar lewat YouTube", fontSize = 11.sp, color = Gabsy.Mute,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
        }
    }
}
