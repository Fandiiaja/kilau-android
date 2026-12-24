package id.kilau.app

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

object UpdateState {
    var tick by mutableIntStateOf(0)
    var latest by mutableStateOf("")
    // Nomor build rilis terbaru (dari baris "build=" di catatan rilis).
    // -1 kalau catatan rilis tidak memuatnya (rilis lama).
    var latestBuild by mutableIntStateOf(-1)
    var notes by mutableStateOf("")
    var url by mutableStateOf("")
    var dismissed by mutableStateOf("")
}

// Membandingkan versi seperti 5.0.1 dan 5.0.10 per bagian angka.
fun compareVersions(a: String, b: String): Int {
    val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
    val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val x = pa.getOrElse(i) { 0 }
        val y = pb.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

private const val RELEASE_API =
    "https://api.github.com/repos/Fandiiaja/kilau-android/releases/tags/debug-terbaru"

private suspend fun fetchLatest() {
    withContext(Dispatchers.IO) {
        val c = URL(RELEASE_API).openConnection() as HttpURLConnection
        try {
            c.connectTimeout = 8000
            c.readTimeout = 8000
            c.setRequestProperty("Accept", "application/vnd.github+json")
            c.setRequestProperty("User-Agent", "gabsy-app")
            if (c.responseCode == 200) {
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val body = j.optString("body")
                // Catatan rilis menulis "build=<run_number>" dan
                // "version=0.2.<run_number>". Baca dua-duanya: dulu app
                // hanya membaca version= padahal workflow hanya menulis
                // build=, jadi prompt update tidak pernah muncul dan
                // perbaikan tidak pernah sampai ke HP.
                val buildNo = Regex("(?m)^build=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull()
                val ver = Regex("version=([0-9]+(?:\\.[0-9]+)*)").find(body)?.groupValues?.get(1)
                    ?: buildNo?.let { "0.2.$it" } ?: ""
                val assets = j.optJSONArray("assets")
                val apk = if (assets != null && assets.length() > 0) {
                    assets.getJSONObject(0).optString("browser_download_url")
                } else ""
                UpdateState.notes = body.lines()
                    .filterNot { it.startsWith("version=") || it.startsWith("build=") }
                    .joinToString("\n").trim()
                UpdateState.url = apk
                UpdateState.latest = ver
                UpdateState.latestBuild = buildNo ?: -1
            }
        } finally {
            c.disconnect()
        }
    }
}

@Composable
fun UpdateHost() {
    LaunchedEffect(UpdateState.tick) { runCatching { fetchLatest() } }
    val ctx = LocalContext.current
    val current = BuildConfig.VERSION_NAME
    // Utamakan perbandingan nomor build (pasti naik tiap rilis);
    // perbandingan versi teks hanya cadangan untuk rilis lama yang
    // catatan rilisnya tidak memuat baris build=.
    val newer = if (UpdateState.latestBuild >= 0) {
        UpdateState.latestBuild > BuildConfig.BUILD_NUMBER
    } else {
        UpdateState.latest.isNotEmpty() && compareVersions(UpdateState.latest, current) > 0
    }
    val show = newer &&
        UpdateState.latest.isNotEmpty() &&
        UpdateState.latest != UpdateState.dismissed
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = show,
            enter = scaleIn(initialScale = 0.9f) + fadeIn(),
            exit = scaleOut(targetScale = 0.9f) + fadeOut(),
        ) {
            Column(
                Modifier
                    .padding(horizontal = 24.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Gabsy.Panel)
                    .border(1.dp, Gabsy.Edge, shape)
                    .padding(16.dp),
            ) {
                Text("Pembaruan tersedia", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Versi baru Gabsy ${UpdateState.latest} siap diunduh. Kamu memakai Gabsy $current.",
                    fontSize = 13.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 4.dp),
                )
                if (UpdateState.notes.isNotBlank()) {
                    Text(
                        UpdateState.notes, fontSize = 13.sp, maxLines = 4,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(UpdateState.url)))
                        },
                        enabled = UpdateState.url.isNotEmpty(),
                    ) { Text("Perbarui") }
                    TextButton(onClick = { UpdateState.dismissed = UpdateState.latest }) { Text("Nanti") }
                }
            }
        }
    }
}
