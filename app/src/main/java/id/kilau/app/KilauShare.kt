package id.kilau.app

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

const val SITE = "https://fandiiaja.github.io/kilau-android/"

fun postLink(id: String): String = SITE + "?p=" + id

object ShareUi {
    var post by mutableStateOf<FeedPost?>(null)
}

object DeepLink {
    var postId by mutableStateOf<String?>(null)
}

private fun toPost(d: DocumentSnapshot) = FeedPost(
    id = d.id,
    authorId = d.getString("authorId") ?: "",
    author = d.getString("authorName") ?: "pengguna",
    caption = d.getString("caption") ?: "",
    image = d.getString("image") ?: "",
    likes = d.getLong("likeCount") ?: 0L,
    comments = d.getLong("commentCount") ?: 0L,
    createdAt = d.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
)

@Composable
private fun ActionRow(title: String, sub: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 14.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
        Text(sub, fontSize = 13.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 2.dp))
    }
    HorizontalDivider(color = Gabsy.Line)
}

@Composable
fun ShareHost() {
    val p = ShareUi.post
    if (p != null) ShareSheet(p)
}

@Composable
fun PostViewerHost() {
    val id = DeepLink.postId
    if (id != null) PostViewer(id)
}

@Composable
private fun ShareSheet(post: FeedPost) {
    val ctx = LocalContext.current
    val clip = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val prog = remember(post.id) { Animatable(0f) }
    var done by remember(post.id) { mutableStateOf<String?>(null) }
    val link = postLink(post.id)
    val name = displayNameOf(post.authorId, post.author)

    fun close() {
        scope.launch {
            prog.animateTo(0f, tween(180))
            ShareUi.post = null
        }
    }
    LaunchedEffect(post.id) { prog.animateTo(1f, tween(280)) }
    BackHandler { close() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = .55f * prog.value))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { close() },
        )
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .graphicsLayer { translationY = (1f - prog.value) * size.height }
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Gabsy.Panel)
                .pointerInput(Unit) { detectTapGestures { } }
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 18.dp),
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Gabsy.Mute.copy(alpha = .5f)),
                )
            }
            Text("Bagikan postingan", fontWeight = FontWeight.Bold, fontSize = 17.sp, modifier = Modifier.padding(top = 14.dp))
            Text(
                "$name: " + post.caption.ifBlank { "(tanpa keterangan)" },
                fontSize = 13.sp, color = Gabsy.Mute, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            HorizontalDivider(color = Gabsy.Line)
            ActionRow("Salin tautan", "Tempel di chat atau media sosial") {
                clip.setText(AnnotatedString(link))
                done = "Tautan disalin"
                scope.launch {
                    delay(900)
                    close()
                }
            }
            ActionRow("Bagikan lewat aplikasi lain", "WhatsApp, Telegram, dan lainnya") {
                val i = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, "Lihat postingan $name di Gabsy: $link")
                }
                ctx.startActivity(Intent.createChooser(i, "Bagikan lewat"))
                close()
            }
            done?.let {
                Text(it, color = Gabsy.Mute, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            }
        }
    }
}

@Composable
private fun PostViewer(id: String) {
    var post by remember(id) { mutableStateOf<FeedPost?>(null) }
    var missing by remember(id) { mutableStateOf(false) }
    LaunchedEffect(id) {
        try {
            val d = Firebase.firestore.collection("posts").document(id).get().await()
            if (d.exists()) post = toPost(d) else missing = true
        } catch (e: Exception) {
            missing = true
        }
    }
    BackHandler { DeepLink.postId = null }

    Column(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Postingan", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { DeepLink.postId = null }) { Text("Tutup") }
        }
        Column(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 140.dp),
        ) {
            val p = post
            when {
                p != null -> PostCardV2(p)
                missing -> Text(
                    "Postingan tidak ditemukan atau sudah dihapus.",
                    color = Gabsy.Mute, modifier = Modifier.padding(32.dp),
                )
                else -> Box(Modifier.fillMaxWidth().padding(48.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
            }
        }
    }
}
