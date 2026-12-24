package id.kilau.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.text.format.DateUtils
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import java.io.ByteArrayOutputStream
import java.util.Date
import kotlin.math.absoluteValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

// ---------- Model & Firestore ----------

data class FeedPost(
    val id: String, val authorId: String, val author: String, val caption: String,
    val image: String, val likes: Long, val comments: Long, val createdAt: Date?,
)

private fun DocumentSnapshot.toFeedPost() = FeedPost(
    id = id,
    authorId = getString("authorId") ?: "",
    author = getString("authorName") ?: "pengguna",
    caption = getString("caption") ?: "",
    image = getString("image") ?: "",
    likes = getLong("likeCount") ?: 0L,
    comments = getLong("commentCount") ?: 0L,
    createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
)

class FeedState(val posts: List<FeedPost>?, val error: String?)

@Composable
fun rememberFeed(): State<FeedState> {
    val state = remember { mutableStateOf(FeedState(null, null)) }
    DisposableEffect(Unit) {
        val reg = Firebase.firestore.collection("posts")
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(10)
            .addSnapshotListener { snap, e ->
                state.value = if (e != null) {
                    FeedState(state.value.posts, e.message ?: "Gagal memuat")
                } else {
                    FeedState(snap?.documents?.map { it.toFeedPost() } ?: emptyList(), null)
                }
            }
        onDispose { reg.remove() }
    }
    return state
}

private const val OUT_W = 800
private const val OUT_H = 1000

// Potong tengah foto jadi 4:5, kecilkan, lalu jadikan teks base64.
fun processImage(ctx: Context, uri: Uri): String? = runCatching {
    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
    val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
        val w = info.size.width
        val h = info.size.height
        val f = maxOf(OUT_W.toFloat() / w, OUT_H.toFloat() / h)
        val sw = maxOf(OUT_W, Math.round(w * f))
        val sh = maxOf(OUT_H, Math.round(h * f))
        decoder.setTargetSize(sw, sh)
        val l = (sw - OUT_W) / 2
        val t = (sh - OUT_H) / 2
        decoder.setCrop(Rect(l, t, l + OUT_W, t + OUT_H))
    }
    val out = ByteArrayOutputStream()
    var q = 80
    do {
        out.reset()
        bmp.compress(Bitmap.CompressFormat.JPEG, q, out)
        q -= 10
    } while (out.size() * 4 / 3 > 850_000 && q >= 30)
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}.getOrNull()

suspend fun publishPost(image: String, caption: String) {
    val user = Firebase.auth.currentUser ?: error("Belum masuk")
    val name = user.displayName?.takeIf { it.isNotBlank() }
        ?: user.email?.substringBefore("@") ?: "pengguna"
    Firebase.firestore.collection("posts").add(
        mapOf(
            "authorId" to user.uid,
            "authorName" to name,
            "caption" to caption,
            "image" to image,
            "likeCount" to 0,
            "commentCount" to 0,
            "createdAt" to FieldValue.serverTimestamp(),
        ),
    ).await()
}

// ---------- Feed ----------

@Composable
private fun FeedMessage(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 18.dp)
            .glassPanel(RoundedCornerShape(28.dp), alpha = .92f, shadow = 6.dp)
            .padding(horizontal = 26.dp, vertical = 34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Gabsy.AuroraDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KilauIcons.Home, null, Modifier.size(28.dp), tint = Color.White)
            }
            Text(
                text,
                textAlign = TextAlign.Center,
                color = Gabsy.Mute,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@Composable
fun FeedSection() {
    val feed by rememberFeed()
    val posts = feed.posts
    Column(Modifier.fillMaxWidth()) {
        when {
            feed.error != null -> FeedMessage("Gagal memuat feed: ${feed.error}")
            posts == null -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            posts.isEmpty() -> FeedMessage("Belum ada postingan. Tekan tombol + di bar bawah untuk membuat yang pertama.")
            else -> posts.forEach { PostCardV2(it) }
        }
    }
}

private fun ago(d: Date?): String =
    if (d == null) "baru saja"
    else DateUtils.getRelativeTimeSpanString(d.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS).toString()

@Composable
private fun FeedImage(image: String, burst: Boolean, onDoubleTap: () -> Unit) {
    val bmp by produceState<ImageBitmap?>(null, image) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val b = Base64.decode(image, Base64.NO_WRAP)
                BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = .06f))
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { onDoubleTap() }) },
    ) {
        bmp?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        AnimatedVisibility(
            visible = burst,
            modifier = Modifier.align(Alignment.Center),
            enter = scaleIn(initialScale = .4f) + fadeIn(),
            exit = fadeOut(),
        ) {
            Icon(KilauIcons.HeartFilled, null, Modifier.size(96.dp), tint = Color.White)
        }
    }
}

@Composable
private fun FeedPostCard(p: FeedPost) {
    var liked by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var burst by remember { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    val ink = MaterialTheme.colorScheme.onBackground
    val soft = ink.copy(alpha = .6f)
    val tint = remember(p.author) { Color.hsv((p.author.hashCode().absoluteValue % 360).toFloat(), .55f, .85f) }

    LaunchedEffect(liked) {
        if (liked) {
            pop.animateTo(1.3f, tween(120))
            pop.animateTo(1f, tween(160))
        }
    }
    LaunchedEffect(burst) {
        if (burst) {
            delay(700)
            burst = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = ink.copy(alpha = .1f))
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(p.author, tint, Modifier.size(34.dp))
            Text(p.author, fontWeight = FontWeight.Bold, fontSize = 14.sp, modifier = Modifier.padding(start = 10.dp))
        }
        FeedImage(p.image, burst) {
            liked = true
            burst = true
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                if (liked) KilauIcons.HeartFilled else KilauIcons.Heart, "Suka",
                Modifier
                    .size(26.dp)
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .clickable { liked = !liked },
                tint = if (liked) Color(0xFFFF2D55) else ink,
            )
            Icon(KilauIcons.Comment, "Komentar", Modifier.size(26.dp))
            Icon(KilauIcons.Share, "Bagikan", Modifier.size(26.dp))
            Spacer(Modifier.weight(1f))
            Icon(
                if (saved) KilauIcons.BookmarkFilled else KilauIcons.Bookmark, "Simpan",
                Modifier.size(26.dp).clickable { saved = !saved },
            )
        }
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text("${p.likes + if (liked) 1 else 0} suka", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (p.caption.isNotBlank()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p.author) }
                        append(" " + p.caption)
                    },
                    fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
            Text(ago(p.createdAt), fontSize = 12.sp, color = soft, modifier = Modifier.padding(top = 4.dp, bottom = 10.dp))
        }
    }
}

// ---------- Halaman Buat ----------

@Composable
fun CreateScreen(onPosted: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var b64 by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<ImageBitmap?>(null) }
    var caption by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val soft = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busy = true
            msg = null
            scope.launch {
                val res = withContext(Dispatchers.Default) { processImage(ctx, uri) }
                if (res == null) {
                    msg = "Foto tidak bisa diproses. Coba foto lain."
                } else {
                    b64 = res
                    preview = withContext(Dispatchers.Default) {
                        val bytes = Base64.decode(res, Base64.NO_WRAP)
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
                    }
                }
                busy = false
            }
        }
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
                .background(soft.copy(alpha = .12f))
                .clickable(enabled = !busy) {
                    picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
            contentAlignment = Alignment.Center,
        ) {
            val p = preview
            if (p != null) {
                Image(p, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            } else {
                Text(if (busy) "Memproses foto..." else "Ketuk untuk memilih foto", color = soft)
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
                        b64 = null
                        preview = null
                        caption = ""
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
    }
}
