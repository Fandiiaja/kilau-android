package id.kilau.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.firestore.firestore
import java.text.SimpleDateFormat
import java.util.Locale
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

private val timeFmt2 = SimpleDateFormat("HH:mm", Locale("id", "ID"))

suspend fun deleteMessage(room: RoomInfo, m: Msg, isLatest: Boolean) {
    val db = Firebase.firestore
    val ref = db.collection("rooms").document(room.id)
    val batch = db.batch()
    batch.delete(ref.collection("messages").document(m.id))
    if (isLatest) batch.update(ref, "lastText", "Pesan dihapus")
    batch.commit().await()
}

@Composable
fun BubbleV2(room: RoomInfo, all: List<Msg>, m: Msg, mine: Boolean, group: Boolean) {
    val scope = rememberCoroutineScope()
    var confirm by remember(m.id) { mutableStateOf(false) }
    val name = displayNameOf(m.authorId, m.author)
    // list = terbaru dulu; pesan beruntun dari pengirim sama dirapatkan
    // (avatar & nama cukup ditampilkan di pesan pertama blok itu).
    val idx = all.indexOfFirst { it.id == m.id }
    val newer = all.getOrNull(idx - 1)
    val sameAsNewer = newer != null && newer.authorId == m.authorId

    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Bottom,
    ) {
        if (!mine) {
            if (sameAsNewer) {
                Spacer(Modifier.width(38.dp))
            } else {
                UserAvatar(m.authorId, name, Modifier.size(30.dp))
                Spacer(Modifier.width(8.dp))
            }
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (group && !mine && !sameAsNewer) {
                Text(
                    name, fontSize = 11.sp, color = Gabsy.Accent2, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                    modifier = Modifier.padding(start = 6.dp, bottom = 2.dp),
                )
            }
            Box(
                Modifier
                    .widthIn(max = 270.dp)
                    .clip(
                        if (mine) RoundedCornerShape(23.dp, 23.dp, 7.dp, 23.dp)
                        else RoundedCornerShape(23.dp, 23.dp, 23.dp, 7.dp)
                    )
                    .background(
                        if (mine) Brush.linearGradient(listOf(Gabsy.Accent, Gabsy.Accent2))
                        else Brush.linearGradient(
                            listOf(Gabsy.Panel.copy(alpha = .96f), Gabsy.Panel.copy(alpha = .96f)),
                        ),
                    )
                    .border(
                        1.dp,
                        if (mine) Gabsy.OnAurora.copy(alpha = .18f) else Gabsy.Edge,
                        if (mine) RoundedCornerShape(23.dp, 23.dp, 7.dp, 23.dp)
                        else RoundedCornerShape(23.dp, 23.dp, 23.dp, 7.dp),
                    )
                    .pointerInput(m.id, mine) {
                        if (mine) detectTapGestures(onLongPress = { confirm = true })
                    }
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Column {
                    Text(m.text, color = if (mine) Gabsy.OnAurora else Gabsy.Ink, fontSize = 15.sp, lineHeight = 21.sp)
                    // Jam di dalam gelembung, pojok bawah — gaya WhatsApp/Instagram.
                    Text(
                        m.time?.let { timeFmt2.format(it) } ?: "",
                        fontSize = 10.sp,
                        color = if (mine) Gabsy.OnAurora.copy(alpha = .65f) else Gabsy.Mute,
                        modifier = Modifier.align(Alignment.End).padding(top = 2.dp),
                    )
                }
            }
        }
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Hapus pesan?") },
            text = { Text("Pesan ini akan hilang untuk semua orang di chat.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    val latest = all.firstOrNull()?.id == m.id
                    scope.launch { runCatching { deleteMessage(room, m, latest) } }
                }) { Text("Hapus", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Batal") } },
        )
    }
}
