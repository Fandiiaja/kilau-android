package id.kilau.app

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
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
    var latest by mutableIntStateOf(0)
    var notes by mutableStateOf("")
    var url by mutableStateOf("")
    var dismissed by mutableIntStateOf(0)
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
                val no = Regex("build=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                val assets = j.optJSONArray("assets")
                val apk = if (assets != null && assets.length() > 0) {
                    assets.getJSONObject(0).optString("browser_download_url")
                } else ""
                UpdateState.notes = body.lines().filterNot { it.startsWith("build=") }.joinToString("\n").trim()
                UpdateState.url = apk
                UpdateState.latest = no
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
    val show = UpdateState.latest > BuildConfig.BUILD_NUMBER && UpdateState.latest != UpdateState.dismissed
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        AnimatedVisibility(
            visible = show,
            enter = slideInVertically { -it } + fadeIn(),
            exit = slideOutVertically { -it } + fadeOut(),
        ) {
            Column(
                Modifier
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 8.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(Gabsy.Panel)
                    .border(1.dp, Gabsy.Edge, shape)
                    .padding(16.dp),
            ) {
                Text("Pembaruan tersedia", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Text(
                    "Versi baru (build ${UpdateState.latest}) siap diunduh. Kamu memakai build ${BuildConfig.BUILD_NUMBER}.",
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
