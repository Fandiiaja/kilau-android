package id.kilau.app

import android.text.format.DateUtils
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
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
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

object CommentUi {
    var post by mutableStateOf<FeedPost?>(null)
}

class Comment(
    val id: String, val authorId: String, val author: String,
    val text: String, val parentId: String, val time: Date?,
)

@Composable
private fun rememberComments(postId: String): State<List<Comment>?> {
    val st = remember(postId) { mutableStateOf<List<Comment>?>(null) }
    DisposableEffect(postId) {
        val reg = Firebase.firestore.collection("posts").document(postId).collection("comments")
            .orderBy("createdAt", Query.Direction.ASCENDING).limit(300)
            .addSnapshotListener { snap, e ->
                if (e == null && snap != null) {
                    st.value = snap.documents.map {
                        Comment(
                            it.id,
                            it.getString("authorId") ?: "",
                            it.getString("authorName") ?: "pengguna",
                            it.getString("text") ?: "",
                            it.getString("parentId") ?: "",
                            it.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
                        )
                    }
                } else if (e != null && st.value == null) {
                    st.value = emptyList()
                }
            }
        onDispose { reg.remove() }
    }
    return st
}

suspend fun deleteComment(postId: String, c: Comment) {
    val db = Firebase.firestore
    val postRef = db.collection("posts").document(postId)
    val col = postRef.collection("comments")
    val replies = if (c.parentId.isEmpty()) {
        col.whereEqualTo("parentId", c.id).get().await().documents
    } else {
        emptyList()
    }
    val batch = db.batch()
    replies.forEach { batch.delete(it.reference) }
    batch.delete(col.document(c.id))
    batch.update(postRef, "commentCount", FieldValue.increment(-(1L + replies.size)))
    batch.commit().await()
}

@Composable
private fun CommentRow(c: Comment, reply: Boolean, onReply: () -> Unit) {
    val scope = rememberCoroutineScope()
    val me = Firebase.auth.currentUser?.uid
    val post = CommentUi.post
    val canDelete = me != null && (c.authorId == me || post?.authorId == me)
    var confirm by remember(c.id) { mutableStateOf(false) }
    val name = displayNameOf(c.authorId, c.author)
    val mentionColor = if (Gabsy.dark) Color(0xFF7DB2FF) else Color(0xFF1B5FD6)
    val body = buildAnnotatedString {
        val m = Regex("^@\\S+").find(c.text)
        if (m != null) {
            withStyle(SpanStyle(color = mentionColor, fontWeight = FontWeight.SemiBold)) { append(m.value) }
            append(c.text.removePrefix(m.value))
        } else {
            append(c.text)
        }
    }
    Row(Modifier.fillMaxWidth().padding(start = if (reply) 46.dp else 0.dp, top = 14.dp)) {
        UserAvatar(c.authorId, name, Modifier.size(if (reply) 26.dp else 34.dp))
        Column(Modifier.padding(start = 10.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text(
                    timeAgoId(c.time), fontSize = 12.sp, color = Gabsy.Mute,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
            Text(body, fontSize = 15.sp, modifier = Modifier.padding(top = 2.dp))
            Row(Modifier.padding(top = 6.dp)) {
                Text(
                    "Balas", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Gabsy.Mute,
                    modifier = Modifier.clickable { onReply() },
                )
                if (canDelete) {
                    Text(
                        "Hapus", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = Gabsy.Mute,
                        modifier = Modifier.padding(start = 16.dp).clickable { confirm = true },
                    )
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Hapus komentar?") },
            text = {
                Text(
                    if (c.parentId.isEmpty()) "Balasan di bawah komentar ini ikut terhapus."
                    else "Komentar ini akan dihapus.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val pid = post?.id ?: ""
                    scope.launch { runCatching { deleteComment(pid, c) } }
                }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}

@Composable
fun CommentSheetHost() {
    val post = CommentUi.post
    if (post != null) CommentSheet(post)
}

modifier = Modifier.clickable {
                            if (text.trim() == "@$replyName") setText("")
                            replyPa@Composable
private fun CommentSheet(post: FeedPost) {
    val scope = rememberCoroutineScope()
    val prog = remember(post.id) { Animatable(0f) }
    val comments by rememberComments(post.id)
    val listState = rememberLazyListState()
    var field by remember(post.id) {
        mutableStateOf(androidx.compose.ui.text.input.TextFieldValue(""))
    }
    val text = field.text
    var replyParent by remember(post.id) { mutableStateOf("") }
    var replyName by remember(post.id) { mutableStateOf("") }
    var busy by remember(post.id) { mutableStateOf(false) }
    var jump by remember(post.id) { mutableStateOf<String?>(null) }
    var sentAt by remember(post.id) { mutableStateOf(0) }
    var err by remember(post.id) { mutableStateOf<String?>(null) }

    val list = comments
    val tops = list?.filter { it.parentId.isEmpty() }
        ?.sortedByDescending { it.time?.time ?: Long.MAX_VALUE }.orEmpty()
    val replies = list?.filter { it.parentId.isNotEmpty() }?.groupBy { it.parentId }.orEmpty()

    fun setText(v: String) {
        field = androidx.compose.ui.text.input.TextFieldValue(
            v, androidx.compose.ui.text.TextRange(v.length),
        )
    }
    fun close() {
        scope.launch {
            prog.animateTo(0f, tween(200))
            CommentUi.post = null
        }
    }
    LaunchedEffect(post.id) { prog.animateTo(1f, tween(320)) }
    LaunchedEffect(list?.size) {
        val j = jump
        if (j != null && (list?.size ?: 0) > sentAt) {
            jump = null
            val idx = if (j.isEmpty()) 0 else tops.indexOfFirst { it.id == j }.coerceAtLeast(0)
            listState.animateScrollToItem(idx)
        }
    }
    BackHandler { close() }

    val onReply: (String, String) -> Unit = { pid, nm ->
        replyParent = pid
        replyName = nm
        setText("@$nm ")
    }
    fun send() {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        if (replyName.isNotEmpty() && t == "@$replyName") return
        busy = true
        err = null
        sentAt = list?.size ?: 0
        jump = replyParent
        scope.launch {
            try {
                withTimeout(20_000) { addComment(post.id, t, replyParent) }
                setText("")
                replyParent = ""
                replyName = ""
            } catch (e: Exception) {
                err = "Gagal mengirim: ${e.message}"
                jump = null
            } finally {
                busy = false
            }
        }
    }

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
                .fillMaxHeight(.78f)
                .graphicsLayer { translationY = (1f - prog.value) * size.height }
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(Gabsy.Panel)
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(width = 40.dp, height = 4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Gabsy.Mute.copy(alpha = .5f)),
                )
            }
            Text(
                "Komentar", fontWeight = FontWeight.Bold, fontSize = 16.sp,
                modifier = Modifier.align(Alignment.CenterHorizontally).padding(vertical = 12.dp),
            )
            HorizontalDivider(color = Gabsy.Line)
            Box(Modifier.weight(1f).fillMaxWidth()) {
                when {
                    list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                    tops.isEmpty() -> Text(
                        "Belum ada komentar.\nMulai percakapan.",
                        color = Gabsy.Mute, textAlign = TextAlign.Center,
                        modifier = Modifier.align(Alignment.Center),
                    )
                    else -> LazyColumn(
                        state = listState,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    ) {
                        items(tops, key = { it.id }) { c ->
                            CommentRow(c, false) { onReply(c.id, displayNameOf(c.authorId, c.author)) }
                            replies[c.id].orEmpty().forEach { r ->
                                CommentRow(r, true) { onReply(c.id, displayNameOf(r.authorId, r.author)) }
                            }
                        }
                    }
                }
            }
            if (replyParent.isNotEmpty()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Gabsy.Raised.copy(alpha = .5f))
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Membalas @$replyName", fontSize = 13.sp, color = Gabsy.Mute, modifier = Modifier.weight(1f))
                    Text(
                        "Batal", fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.clickable {
                            if (text.trim() == "@$replyName") setText("")
                            replyParent = ""
                            replyName = ""
                        },
                    )
                }
            }
            err?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
            }
            Row(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = field,
                    onValueChange = { if (it.text.length <= 300) field = it },
                    placeholder = { Text("Tulis komentar...") },
                    modifier = Modifier.weight(1f),
                    maxLines = 3,
                    shape = RoundedCornerShape(22.dp),
                )
                TextButton(onClick = { send() }, enabled = text.isNotBlank() && !busy) {
                    Text(if (busy) "..." else "Kirim")
                }
            }
        }
    }
}

suspend fun addComment(postId: String, text: String, parentId: String) {
    val user = Firebase.auth.currentUser ?: error("Belum masuk")
    val name = UserStore.cache[user.uid]?.name?.takeIf { it.isNotBlank() }
        ?: user.email?.substringBefore("@") ?: "pengguna"
    val db = Firebase.firestore
    val postRef = db.collection("posts").document(postId)
    val batch = db.batch()
    batch.set(
        postRef.collection("comments").document(),
        mapOf(
            "authorId" to user.uid,
            "authorName" to name,
            "text" to text,
            "parentId" to parentId,
            "createdAt" to FieldValue.serverTimestamp(),
        ),
    )
    batch.update(postRef, "commentCount", FieldValue.increment(1))
    batch.commit().await()
}
