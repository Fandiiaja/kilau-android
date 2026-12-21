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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Send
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
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout

class Msg(val id: String, val authorId: String, val author: String, val text: String, val time: Date?)

private val timeFmt = SimpleDateFormat("HH:mm", Locale("id", "ID"))
private val dayFmt = SimpleDateFormat("d MMMM yyyy", Locale("id", "ID"))

private val BackIconR: ImageVector = ImageVector.Builder("backR", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        addPathNodes("M15 5L8 12L15 19"),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

// ---------- Pemisah tanggal (Hari ini / Kemarin / tanggal) ----------

private sealed interface ChatEntry
private data class MsgE(val m: Msg) : ChatEntry
private data class DayE(val label: String) : ChatEntry

private fun dayKey(d: Date?): String = d?.let { SimpleDateFormat("yyyyMMdd", Locale.US).format(it) } ?: "-"

private fun dayLabel(d: Date?): String {
    if (d == null) return ""
    val c = Calendar.getInstance().apply { time = d }
    val now = Calendar.getInstance()
    return when {
        now.get(Calendar.DAY_OF_YEAR) == c.get(Calendar.DAY_OF_YEAR) &&
            now.get(Calendar.YEAR) == c.get(Calendar.YEAR) -> "Hari ini"
        now.get(Calendar.DAY_OF_YEAR) - c.get(Calendar.DAY_OF_YEAR) == 1 &&
            now.get(Calendar.YEAR) == c.get(Calendar.YEAR) -> "Kemarin"
        else -> dayFmt.format(d)
    }
}

// list = terbaru dulu. Sisipkan chip tanggal setiap hari berganti.
private fun buildEntries(list: List<Msg>): List<ChatEntry> {
    val out = ArrayList<ChatEntry>(list.size + 4)
    for (i in list.indices) {
        out.add(MsgE(list[i]))
        val next = list.getOrNull(i + 1)
        val label = when {
            next == null -> dayLabel(list[i].time)
            dayKey(next.time) != dayKey(list[i].time) -> dayLabel(next.time)
            else -> null
        }
        if (label != null && label.isNotBlank()) out.add(DayE(label))
    }
    return out
}

@Composable
private fun DayChip(label: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            label, fontSize = 11.sp, color = Gabsy.Mute,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Gabsy.Panel)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        )
    }
}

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
            Box(Modifier.size(40.dp).clip(CircleShape)) {
                RoomAvatar(room, 40.dp)
            }
            Column(Modifier.padding(start = 10.dp)) {
                Text(title, fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (room.type == "group") {
                    Text("${room.members.size} anggota", fontSize = 12.sp, color = Gabsy.Mute)
                }
            }
        }
        HorizontalDivider(color = Gabsy.Line)
        val list = msgs
        val entries = remember(list) { list?.let { buildEntries(it) } }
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
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    itemsIndexed(entries.orEmpty(), key = { i, e ->
                        if (e is MsgE) e.m.id else "day-$i"
                    }) { _, e ->
                        when (e) {
                            is DayE -> DayChip(e.label)
                            is MsgE -> BubbleV2(room, list, e.m, e.m.authorId == me, room.type == "group")
                        }
                    }
                }
            }
        }
        err?.let {
            Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
        }
        // Bar input: field bulat + tombol kirim lingkaran.
        Row(
            Modifier.fillMaxWidth().navUnlessIme().padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 500) text = it },
                placeholder = { Text("Pesan...") },
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
            )
            Spacer(Modifier.width(8.dp))
            FilledIconButton(
                onClick = { send() },
                enabled = text.isNotBlank() && !busy,
                modifier = Modifier.size(46.dp),
                shape = CircleShape,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        color = Gabsy.Bg, strokeWidth = 2.dp,
                    )
                } else {
                    Icon(Icons.Filled.Send, "Kirim", Modifier.size(19.dp))
                }
            }
        }
    }
}
