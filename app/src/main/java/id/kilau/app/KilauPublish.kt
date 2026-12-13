package id.kilau.app

import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

@Composable
fun ComposeStage(uri: Uri, onRetake: () -> Unit, onPosted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var b64 by remember(uri) { mutableStateOf<String?>(null) }
    var preview by remember(uri) { mutableStateOf<ImageBitmap?>(null) }
    var caption by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }

    BackHandler { onRetake() }

    LaunchedEffect(uri) {
        busy = true
        val res = withContext(Dispatchers.Default) { processImage(ctx, uri) }
        if (res == null) {
            msg = "Foto tidak bisa diproses. Coba lagi."
        } else {
            b64 = res
            preview = withContext(Dispatchers.Default) {
                val bytes = Base64.decode(res, Base64.NO_WRAP)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }
        }
        busy = false
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 140.dp),
    ) {
        Text("Postingan baru", fontWeight = FontWeight.Bold, fontSize = 22.sp)
        Spacer(Modifier.height(16.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(4f / 5f)
                .clip(RoundedCornerShape(18.dp))
                .background(Gabsy.Panel),
            contentAlignment = Alignment.Center,
        ) {
            val p = preview
            if (p != null) {
                Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text("Memproses foto...", color = Gabsy.Mute)
            }
        }
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = caption,
            onValueChange = { if (it.length <= 300) caption = it },
            label = { Text("Keterangan") },
            modifier = Modifier.fillMaxWidth().height(120.dp),
        )
        msg?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                val img = b64 ?: return@Button
                busy = true
                msg = null
                scope.launch {
                    try {
                        withTimeout(30_000) { publishPost(img, caption.trim()) }
                        onPosted()
                    } catch (e: Exception) {
                        msg = "Gagal membagikan: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && b64 != null,
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) {
            Text(if (busy) "Tunggu..." else "Bagikan")
        }
        TextButton(onClick = onRetake, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text("Ulangi foto")
        }
    }
}
