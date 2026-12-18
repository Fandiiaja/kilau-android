package id.kilau.app

import android.graphics.Bitmap
import android.os.SystemClock
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import org.json.JSONArray
import org.json.JSONObject

// ---------- Mesin pencarian lirik ----------

private fun JSONObject.s(k: String): String = if (isNull(k)) "" else optString(k, "")

private fun httpGet2(u: String, ua: String): String {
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

private val lrcRe2 = Regex("^\\[(\\d{1,3}):(\\d{2})(?:[.:](\\d{1,3}))?]\\s*(.*)$")

private fun parseLrc2(s: String): List<LyricLine> {
    val out = ArrayList<LyricLine>()
    for (raw in s.lines()) {
        val m = lrcRe2.find(raw.trim()) ?: continue
        val g = m.groupValues
        val frac = g[3].padEnd(3, '0').take(3).toLongOrNull() ?: 0L
        val ms = g[1].toLong() * 60000L + g[2].toLong() * 1000L + frac
        out.add(LyricLine(ms, g[4].trim()))
    }
    return out.sortedBy { it.timeMs }
}

private fun norm2(s: String): String =
    s.lowercase().replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()

private fun sim2(want: String, have: String): Double {
    val tw = norm2(want).split(" ").filter { it.length > 1 }.toSet()
    if (tw.isEmpty()) return 0.0
    val h = norm2(have)
    return tw.count { h.contains(it) }.toDouble() / tw.size
}

private fun strip2(t: String): String {
    var s = t.replace(Regex("\\(.*?\\)|\\[.*?]|\\{.*?}"), " ")
    s = s.replace(
        Regex("(?i)\\b(official|music video|lyric video|lyrics|lirik|video|audio|remastered|remaster|hd|hq|mv)\\b"),
        " ",
    )
    s = s.replace(Regex("(?i)\\b(feat|ft)\\b.*"), " ")
    return s.replace(Regex("\\s+"), " ").trim()
}

fun lookupV2(t: Track, durS: Double): Triple<List<LyricLine>, String, String> {
    val base = strip2(t.title)
    val chan = strip2(t.channel.replace(Regex("(?i)\\s*-\\s*topic|vevo|official"), " "))
    var artist = ""
    var song = base
    val parts = base.split(Regex("\\s[-\u2013\u2014]\\s"), limit = 2)
    if (parts.size == 2 && parts[0].isNotBlank() && parts[1].isNotBlank()) {
        artist = parts[0].trim()
        song = parts[1].trim()
    }
    val flat = base.replace(Regex("[-\u2013\u2014|:]"), " ").replace(Regex("\\s+"), " ").trim()
    val withChan = "$flat $chan".trim()
    val ua = "Gabsy/1.0 (github.com/Fandiiaja/kilau-android)"
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    val urls = ArrayList<String>()
    if (artist.isNotEmpty()) {
        urls.add("https://lrclib.net/api/search?track_name=" + enc(song) + "&artist_name=" + enc(artist))
    }
    urls.add("https://lrclib.net/api/search?q=" + enc(flat))
    if (artist.isEmpty() && chan.isNotEmpty()) urls.add("https://lrclib.net/api/search?q=" + enc(withChan))
    urls.add("https://lrclib.net/api/search?track_name=" + enc(song))

    var best: JSONObject? = null
    var bestScore = -1.0e9
    var bestDiff = 0.0
    var bestSim = 0.0
    for (u in urls) {
        val body = httpGet2(u, ua)
        val arr = runCatching { JSONArray(body) }.getOrNull() ?: continue
        for (i in 0 until minOf(arr.length(), 12)) {
            val o = arr.getJSONObject(i)
            if (o.optBoolean("instrumental", false)) continue
            val syncRaw = o.s("syncedLyrics")
            val plainRaw = o.s("plainLyrics")
            if (syncRaw.isBlank() && plainRaw.isBlank()) continue
            val sm = sim2(flat, o.s("trackName") + " " + o.s("artistName"))
            if (sm < 0.6) continue
            val diff = if (durS > 0) Math.abs(o.optDouble("duration", 0.0) - durS) else 0.0
            val ab = if (artist.isNotEmpty() && sim2(artist, o.s("artistName")) >= 0.6) 3.0
            else if (chan.isNotEmpty() && sim2(chan, o.s("artistName")) >= 0.6) 2.0
            else 0.0
            val score = sm * 10 + ab + (if (syncRaw.isNotBlank()) 3.0 else 0.0) - minOf(diff, 60.0) / 6.0
            if (score > bestScore) {
                best = o
                bestScore = score
                bestDiff = diff
                bestSim = sm
            }
        }
        if (best != null && bestDiff <= 8.0 && bestSim >= 0.8) break
    }
    val b = best ?: return Triple(emptyList(), "", "Lirik tidak ditemukan. Dicari: $flat")
    val okTime = durS <= 0 || bestDiff <= 12.0
    val syncRaw = b.s("syncedLyrics")
    val synced = if (okTime && syncRaw.isNotBlank()) parseLrc2(syncRaw) else emptyList()
    var plain = b.s("plainLyrics")
    if (plain.isBlank() && syncRaw.isNotBlank()) plain = parseLrc2(syncRaw).joinToString("\n") { it.text }
    val note = if (!okTime && syncRaw.isNotBlank()) {
        "Durasi lirik berbeda dari video ini, jadi ditampilkan tanpa sinkronisasi."
    } else ""
    return Triple(synced, plain, note)
}

// ---------- Posisi lagu yang dihaluskan ----------

private fun smoothPos(): Long {
    val base = MusicState.posMs
    if (MusicState.pState != 1) return base
    val el = (SystemClock.uptimeMillis() - MusicState.posAt).coerceIn(0L, 1500L)
    return base + el
}

// ---------- Latar gradien dari warna sampul ----------

@Composable
fun lyricsBrush(): Brush {
    val url = MusicState.current?.thumb
    val bmp = if (url != null) rememberThumb(url) else null
    val tint = remember(bmp) {
        bmp?.let {
            runCatching {
                Color(Bitmap.createScaledBitmap(it.asAndroidBitmap(), 1, 1, true).getPixel(0, 0))
            }.getOrNull()
        } ?: Color(0xFF5B2A86)
    }
    val base = Gabsy.Bg
    val top = lerp(base, tint, if (Gabsy.dark) .55f else .35f)
    return Brush.verticalGradient(listOf(top, base))
}

// ---------- Tampilan lirik ----------

@Composable
private fun LyricRow(i: Int, l: LyricLine, idx: Int, nextMs: Long) {
    val dist = Math.abs(i - idx)
    val ink = Gabsy.Ink
    if (i == idx) {
        var p by remember(l.timeMs) { mutableFloatStateOf(0f) }
        LaunchedEffect(l.timeMs, nextMs) {
            while (true) {
                withFrameMillis { }
                val now = smoothPos() + MusicState.lyricOffsetMs
                val span = maxOf(400L, nextMs - l.timeMs)
                p = ((now - l.timeMs).toFloat() / (span * 0.9f)).coerceIn(0f, 1f)
            }
        }
        val n = (l.text.length * p).toInt()
        val txt = buildAnnotatedString {
            withStyle(SpanStyle(color = ink)) { append(l.text.take(n)) }
            withStyle(SpanStyle(color = ink.copy(alpha = .4f))) { append(l.text.drop(n)) }
        }
        Text(
            txt, fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.clickable { MusicState.seekTo(l.timeMs / 1000.0) },
        )
    } else {
        val a = (.42f - .06f * dist).coerceAtLeast(.18f)
        Text(
            l.text.ifBlank { "\u266A" },
            fontSize = 28.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold,
            color = ink.copy(alpha = a),
            modifier = Modifier
                .blur(minOf(dist * 1.6f, 6f).dp, BlurredEdgeTreatment.Unbounded)
                .clickable { MusicState.seekTo(l.timeMs / 1000.0) },
        )
    }
}

@Composable
fun LyricsTab2(modifier: Modifier) {
    val cur = MusicState.current
    val lines = LyricsState.synced
    val pos = smoothPos() + MusicState.lyricOffsetMs
    val idx = lines.indexOfLast { it.timeMs <= pos }
    val listState = rememberLazyListState()
    LaunchedEffect(idx, lines.size) {
        if (idx >= 0) listState.animateScrollToItem(maxOf(0, idx - 1))
    }
    Column(modifier) {
        if (cur != null) {
            Text(
                cur.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 2.dp),
            )
            Text(
                cur.channel, color = Gabsy.Mute, fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.padding(start = 24.dp),
            )
        }
        if (lines.isNotEmpty()) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = { MusicState.lyricOffsetMs -= 500L }) { Text("Lebih lambat", fontSize = 12.sp) }
                Text(
                    "%+.1f dtk".format(MusicState.lyricOffsetMs / 1000.0),
                    fontSize = 12.sp, color = Gabsy.Mute,
                )
                TextButton(onClick = { MusicState.lyricOffsetMs += 500L }) { Text("Lebih cepat", fontSize = 12.sp) }
            }
        }
        when {
            cur == null -> Text(
                "Pilih lagu dulu di tab Cari.", color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
            LyricsState.loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            lines.isNotEmpty() -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 180.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                itemsIndexed(lines) { i, l ->
                    LyricRow(i, l, idx, lines.getOrNull(i + 1)?.timeMs ?: (l.timeMs + 5000L))
                }
                item {
                    Text(
                        "Lirik dari LRCLIB", fontSize = 11.sp, color = Gabsy.Mute,
                        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp),
                    )
                }
            }
            LyricsState.plain.isNotBlank() -> Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 160.dp),
            ) {
                if (LyricsState.note.isNotBlank()) {
                    Text(LyricsState.note, fontSize = 12.sp, color = Gabsy.Mute, modifier = Modifier.padding(bottom = 10.dp))
                }
                Text(LyricsState.plain, fontSize = 20.sp, lineHeight = 30.sp, fontWeight = FontWeight.SemiBold)
                Text(
                    "Lirik dari LRCLIB", fontSize = 11.sp, color = Gabsy.Mute,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp),
                )
            }
            else -> Text(
                LyricsState.note.ifBlank { "Lirik tidak tersedia." },
                color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
        }
    }
}
