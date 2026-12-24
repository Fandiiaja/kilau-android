package id.kilau.app

import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.focus.onFocusChanged
import kotlinx.coroutines.delay
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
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
            label,
            fontSize = 11.sp,
            color = Gabsy.Accent,
            fontWeight = FontWeight.Bold,
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Gabsy.Panel.copy(alpha = .92f))
                .border(1.dp, Gabsy.Edge, RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 5.dp),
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

    Column(Modifier.fillMaxSize().background(Gabsy.PageBrush).statusBarsPadding()) {
        Row(
            Modifier
                .fillMaxWidth()
                .navUnlessIme()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .glassPanel(RoundedCornerShape(26.dp), alpha = .94f, shadow = 7.dp)
                .padding(horizontal = 8.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Gabsy.Raised.copy(alpha = .72f))
                    .clickable { ChatUi.room = null },
                contentAlignment = Alignment.Center,
            ) {
                Icon(BackIconR, "Kembali", Modifier.size(25.dp), tint = Gabsy.Ink)
            }
            Box(
                Modifier
                    .padding(start = 4.dp)
                    .size(46.dp)
                    .border(2.dp, Gabsy.Aurora, CircleShape)
                    .padding(2.5.dp),
            ) {
                RoomAvatar(room, 41.dp)
            }
            Column(Modifier.padding(start = 11.dp).weight(1f)) {
                Text(
                    title,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 17.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 2.dp),
                ) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Gabsy.Accent3),
                    )
                    Text(
                        if (room.type == "group") "${room.members.size} anggota" else "Chat pribadi",
                        fontSize = 12.sp,
                        color = Gabsy.Mute,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
        }
        val list = msgs
        val entries = remember(list) { list?.let { buildEntries(it) } }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when {
                list == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = Gabsy.Accent)
                list.isEmpty() -> Column(
                    Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 28.dp)
                        .glassPanel(RoundedCornerShape(30.dp), alpha = .92f, shadow = 6.dp)
                        .padding(horizontal = 28.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier
                            .size(62.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Comment, null, Modifier.size(30.dp), tint = Gabsy.OnAurora)
                    }
                    Text(
                        "Belum ada pesan",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        "Sapa duluan dan mulai obrolannya.",
                        color = Gabsy.Mute,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                else -> LazyColumn(
                    state = listState,
                    reverseLayout = true,
                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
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
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            )
        }
        // Bar input: panel kaca membulat + tombol kirim gradasi.
        Row(
            Modifier
                .fillMaxWidth()
                .navUnlessIme()
                .padding(horizontal = 12.dp, vertical = 10.dp)
                .glassPanel(RoundedCornerShape(29.dp), alpha = .96f, shadow = 10.dp)
                .border(1.dp, Gabsy.Aurora, RoundedCornerShape(29.dp))
                .padding(start = 6.dp, end = 7.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.Bottom,
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { if (it.length <= 500) text = it },
                placeholder = { Text("Tulis pesan...") },
                modifier = Modifier.weight(1f).onFocusChanged { focused = it.isFocused },
                maxLines = 5,
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.Transparent,
                    unfocusedContainerColor = Color.Transparent,
                    disabledContainerColor = Color.Transparent,
                    focusedBorderColor = Color.Transparent,
                    unfocusedBorderColor = Color.Transparent,
                    focusedTextColor = Gabsy.Ink,
                    unfocusedTextColor = Gabsy.Ink,
                    cursorColor = Gabsy.Accent2,
                ),
            )
            Spacer(Modifier.width(7.dp))
            Box(
                Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(
                        if (text.isNotBlank() && !busy) Gabsy.AuroraDiagonal
                        else Brush.linearGradient(listOf(Gabsy.Raised, Gabsy.Raised)),
                    )
                    .clickable(enabled = text.isNotBlank() && !busy) { send() },
                contentAlignment = Alignment.Center,
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(19.dp),
                        color = Gabsy.OnAurora,
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        Icons.Filled.Send,
                        "Kirim",
                        Modifier.size(20.dp),
                        tint = if (text.isNotBlank()) Gabsy.OnAurora else Gabsy.Mute,
                    )
                }
            }
        }
    }
}
