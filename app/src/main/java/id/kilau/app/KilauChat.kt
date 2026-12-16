package id.kilau.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.firestore
import java.util.Date
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

class RoomInfo(
    val id: String, val type: String, val name: String,
    val members: List<String>, val lastText: String, val lastAt: Date?,
)

object ChatUi {
    var room by mutableStateOf<RoomInfo?>(null)
    var newChat by mutableStateOf(false)
    var pendingDm by mutableStateOf<String?>(null)
    fun startDm(uid: String) {
        pendingDm = uid
    }
}

private fun roomOf(d: DocumentSnapshot) = RoomInfo(
    d.id,
    d.getString("type") ?: "dm",
    d.getString("name") ?: "",
    (d.get("members") as? List<*>)?.filterIsInstance<String>() ?: emptyList(),
    d.getString("lastText") ?: "",
    d.getTimestamp("lastAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
)

suspend fun openDmRoom(other: String): RoomInfo {
    val me = Firebase.auth.currentUser?.uid ?: error("Belum masuk")
    val ids = listOf(me, other).sorted()
    val ref = Firebase.firestore.collection("rooms").document(ids.joinToString("_"))
    val s = ref.get().await()
    if (s.exists()) return roomOf(s)
    ref.set(
        mapOf(
            "name" to "", "type" to "dm", "members" to ids, "createdBy" to me,
            "lastText" to "", "lastAt" to FieldValue.serverTimestamp(),
        ),
    ).await()
    return RoomInfo(ref.id, "dm", "", ids, "", null)
}

suspend fun createGroup(name: String, others: List<String>): RoomInfo {
    val me = Firebase.auth.currentUser?.uid ?: error("Belum masuk")
    val members = (listOf(me) + others).distinct()
    val ref = Firebase.firestore.collection("rooms").document()
    ref.set(
        mapOf(
            "name" to name, "type" to "group", "members" to members, "createdBy" to me,
            "lastText" to "", "lastAt" to FieldValue.serverTimestamp(),
        ),
    ).await()
    return RoomInfo(ref.id, "group", name, members, "", null)
}

@Composable
private fun rememberRooms(): State<List<RoomInfo>?> {
    val me = Firebase.auth.currentUser?.uid ?: ""
    val st = remember(me) { mutableStateOf<List<RoomInfo>?>(null) }
    DisposableEffect(me) {
        if (me.isEmpty()) {
            onDispose { }
        } else {
            val reg = Firebase.firestore.collection("rooms").whereArrayContains("members", me)
                .addSnapshotListener { s, e ->
                    if (s != null) {
                        st.value = s.documents.map { roomOf(it) }.sortedByDescending { it.lastAt?.time ?: 0L }
                    } else if (e != null && st.value == null) {
                        st.value = emptyList()
                    }
                }
            onDispose { reg.remove() }
        }
    }
    return st
}

@Composable
fun roomTitle(r: RoomInfo): String {
    val me = Firebase.auth.currentUser?.uid
    val other = if (r.type == "dm") r.members.firstOrNull { it != me } else null
    LaunchedEffect(other) {
        if (other != null && UserStore.cache[other] == null) runCatching { UserStore.load(other) }
    }
    return if (r.type == "group") r.name.ifBlank { "Room grup" }
    else if (other == null) "Chat"
    else displayNameOf(other, "pengguna")
}

@Composable
fun RoomAvatar(r: RoomInfo, size: Dp) {
    val me = Firebase.auth.currentUser?.uid
    val other = if (r.type == "dm") r.members.firstOrNull { it != me } else null
    val title = roomTitle(r)
    if (other != null) UserAvatar(other, title, Modifier.size(size))
    else Avatar(title, Gabsy.Raised, Modifier.size(size))
}

@Composable
fun ProfileActions(uid: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FollowButton(uid, Modifier.weight(1f))
        OutlinedButton(
            onClick = { ChatUi.startDm(uid) },
            modifier = Modifier.weight(1f).height(36.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text("Pesan", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun RoomRow(r: RoomInfo) {
    Row(
        Modifier.fillMaxWidth().clickable { ChatUi.room = r }.padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RoomAvatar(r, 50.dp)
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Text(roomTitle(r), fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                r.lastText.ifBlank { "Belum ada pesan" }, fontSize = 13.sp, color = Gabsy.Mute,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        if (r.lastText.isNotBlank()) Text(timeAgoId(r.lastAt), fontSize = 12.sp, color = Gabsy.Mute)
    }
}

@Composable
fun ChatListScreen() {
    val rooms by rememberRooms()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Chat", fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, modifier = Modifier.weight(1f))
            Box(
                Modifier.size(44.dp).clip(CircleShape).clickable { ChatUi.newChat = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(KilauIcons.Add, "Chat baru", Modifier.size(26.dp), tint = Gabsy.Ink)
            }
        }
        val list = rooms
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> Text(
                "Belum ada chat.\nTekan + untuk mulai, atau buka profil temanmu lalu tekan Pesan.",
                color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 140.dp)) {
                items(list, key = { it.id }) { RoomRow(it) }
            }
        }
    }
}

@Composable
fun NewChatScreen() {
    val scope = rememberCoroutineScope()
    val ids = FollowState.ids.toList()
    var picked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var groupName by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var err by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(ids) {
        ids.forEach { if (UserStore.cache[it] == null) runCatching { UserStore.load(it) } }
    }
    BackHandler { ChatUi.newChat = false }

    Column(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Chat baru", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.weight(1f))
            TextButton(onClick = { ChatUi.newChat = false }) { Text("Batal") }
        }
        if (ids.isEmpty()) {
            Column(Modifier.fillMaxWidth().padding(40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    "Kamu belum mengikuti siapa pun.\nIkuti teman dulu, lalu mulai chat.",
                    color = Gabsy.Mute, textAlign = TextAlign.Center,
                )
                Button(
                    onClick = { ChatUi.newChat = false; PeopleUi.find = true },
                    modifier = Modifier.padding(top = 16.dp),
                ) { Text("Cari teman") }
            }
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                "Pilih satu orang untuk DM, atau dua orang atau lebih untuk room grup.",
                fontSize = 13.sp, color = Gabsy.Mute,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            LazyColumn(Modifier.weight(1f)) {
                items(ids, key = { it }) { uid ->
                    val name = UserStore.cache[uid]?.name?.takeIf { it.isNotBlank() } ?: "pengguna"
                    val on = uid in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable { picked = if (on) picked - uid else picked + uid }
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        UserAvatar(uid, name, Modifier.size(44.dp))
                        Text(
                            name, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp).weight(1f),
                        )
                        Checkbox(checked = on, onCheckedChange = { picked = if (on) picked - uid else picked + uid })
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp)) {
            if (picked.size >= 2) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { if (it.length <= 40) groupName = it },
                    label = { Text("Nama room") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(8.dp))
            }
            err?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(bottom = 6.dp))
            }
            Button(
                onClick = {
                    busy = true
                    err = null
                    scope.launch {
                        try {
                            val r = if (picked.size == 1) openDmRoom(picked.first())
                            else createGroup(groupName.trim(), picked.toList())
                            ChatUi.newChat = false
                            ChatUi.room = r
                        } catch (e: Exception) {
                            err = "Gagal: ${e.message}"
                        } finally {
                            busy = false
                        }
                    }
                },
                enabled = !busy && picked.isNotEmpty() && (picked.size == 1 || groupName.isNotBlank()),
                modifier = Modifier.fillMaxWidth().height(50.dp),
            ) {
                Text(if (picked.size >= 2) "Buat room (${picked.size + 1} orang)" else "Mulai chat")
            }
        }
    }
}

@Composable
fun ChatHost() {
    val pend = ChatUi.pendingDm
    LaunchedEffect(pend) {
        if (pend != null) {
            try {
                ChatUi.room = openDmRoom(pend)
            } catch (e: Exception) {
            }
            ChatUi.pendingDm = null
        }
    }
    val r = ChatUi.room
    when {
        r != null -> ChatRoomScreen(r)
        ChatUi.newChat -> NewChatScreen()
    }
}
