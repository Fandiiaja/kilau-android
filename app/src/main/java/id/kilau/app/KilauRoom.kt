package id.kilau.app

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.firestore
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class Msg(val id: String, val authorId: String, val author: String, val text: String, val time: Date?)

private val timeFmt = SimpleDateFormat("HH:mm", Locale("id", "ID"))

private val BackIconR: ImageVector = ImageVector.Builder("backR", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        addPathNodes("M15 5L8 12L15 19"),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

@Composable
private fun rememberMessages(roomId: String): State<List<Msg>?> {
    val st = remember(roomId) { mutableStateOf<List<Msg>?>(null) }
    DisposableEffect(roomId) {
        val reg = Firebase.firestore.collection("rooms").document(roomId).collection("messages")
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(100)
            .addSnapshotListener { s, e ->
                if (s != null) {
                    st.value = s.documents.map {
                        Msg(
                            it.id,
                            it.getString("authorId") ?: "",
                            it.getString("authorName") ?: "pengguna",
                            it.getString("text") ?: "",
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

suspend fun sendMessage(room: RoomInfo, text: String) {
    val u = Firebase.auth.currentUser ?: error("Belum masuk")
    val name = UserStore.cache[u.uid]?.name?.takeIf { it.isNotBlank() }
        ?: u.email?.substringBefore("@") ?: "pengguna"
    val db = Firebase.firestore
    val ref = db.collection("rooms").document(room.id)
    val batch = db.batch()
    batch.set(
        ref.collection("messages").document(),
        mapOf(
            "authorId" to u.uid, "authorName" to name, "text" to text,
            "createdAt" to FieldValue.serverTimestamp(),
        ),
    )
    batch.update(ref, mapOf("lastText" to text.take(80), "lastAt" to FieldValue.serverTimestamp()))
    batch.commit().await()
}

@Composable
private fun Bubble(m: Msg, mine: Boolean, group: Boolean) {
    Column(Modifier.fillMaxWidth(), horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
        if (group && !mine) {
            Text(
                displayNameOf(m.authorId, m.author), fontSize = 11.sp, color = Gabsy.Mute,
                modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
            )
        }
        Box(
            Modifier
                .widthIn(max = 280.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (mine) Gabsy.Ink else Gabsy.Panel)
                .padding(horizontal = 14.dp, vertical = 9.dp),
        ) {
            Text(m.text, color = if (mine) Gabsy.Bg else Gabsy.Ink, fontSize = 15.sp)
        }
        Text(
            m.time?.let { timeFmt.format(it) } ?: "", fontSize = 10.sp, color = Gabsy.Mute,
            modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 2.dp),
        )
    }
}

@Composable
fun ChatRoomScreen(room: RoomInfo) {
    val scope = rememberCoroutineScope()
    val msgs by rememberMessages(room.id)
    val listState = rememberLazyListState()
    var text by remember(room.id) { mutableStateOf("") }
    var busy by remember(room.id) { mutableStateOf(false) }
    var err by remember(room.id) { mutableStateOf<String?>(null) }
    var focused by remember { mutableStateOf(false) }
    val me = Firebase.auth.currentUser?.uid ?: ""
    val title = roomTitle(room)
    val newest = msgs?.firstOrNull()
    BackHandler { ChatUi.room = null }

    LaunchedEffect(newest?.id) {
        if (newest != null && (newest.authorId == me || listState.firstVisibleItemIndex <= 1)) {
            listState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(focused) {
        if (focused) {
            delay(350)
            listState.animateScrollToItem(0)
        }
    }

    fun send() {
        val t = text.trim()
        if (t.isEmpty() || busy) return
        busy = true
        err = null
        scope.launch {
            try {
                withTimeout(15_000) { sendMessage(room, t) }
                text = ""
            } catch (e: Exception) {
                err = "Gagal mengirim: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().navUnlessIme().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable { ChatUi.room = null },
                contentAlignment = Alignment.Center,
            ) {
                Icon(BackIconR, "Kembali", Modifier.size(26.dp), tint = Gabsy.Ink)
            }
            RoomAvatar(room, 38.dp)
            Column(Modifier.padding(start = 10.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (room.type == "group") {
                    Text("${room.members.size} anggota", fontSize = 12.sp, color = Gabsy.Mute)
                }
            }
        }
        HorizontalDivider(color = Gabsy.Line)
        val list = msgs
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center))
                list.isEmpty() -> Text(
                    "Belum ada pesan.\nSapa duluan.",
                    color = Gabsy.Mute, textAlign = TextAlign.Center,
                    modifier = Modifier.align(Alignment.Center),
                )
                else -> LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(list, key = { it.id }) { m ->
                        BubbleV2(room, list, m, m.authorId == me, room.type == "group")
                    }
                }
            }
        }
        err?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        Row(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 500) text = it },
                placeholder = { Text("Tulis pesan...") },
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                maxLines = 4,
                shape = RoundedCornerShape(22.dp),
            )
            TextButton(onClick = { send() }, enabled = text.isNotBlank() && !busy) { Text("Kirim") }
        }
    }
}
