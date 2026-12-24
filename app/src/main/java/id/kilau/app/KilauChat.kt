package id.kilau.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
        Modifier.fillMaxWidth().padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        FollowButton(uid, Modifier.weight(1f))
        OutlinedButton(
            onClick = { ChatUi.startDm(uid) },
            modifier = Modifier.weight(1f).height(46.dp),
            shape = RoundedCornerShape(16.dp),
            contentPadding = PaddingValues(0.dp),
        ) {
            Text("Pesan", fontSize = 14.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun RoomRow(r: RoomInfo) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .glassPanel(RoundedCornerShape(24.dp), alpha = .92f, shadow = 5.dp)
            .clickable { ChatUi.room = r }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(56.dp)
                .border(2.dp, Gabsy.Aurora, CircleShape)
                .padding(2.5.dp),
        ) {
            RoomAvatar(r, 51.dp)
        }
        Column(Modifier.padding(start = 13.dp, end = 8.dp).weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    roomTitle(r),
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (r.type == "group") {
                    Text(
                        "Grup",
                        color = Gabsy.OnAurora,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .padding(start = 7.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Gabsy.Aurora)
                            .padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
            Text(
                r.lastText.ifBlank { "Belum ada pesan — sapa duluan" },
                fontSize = 13.sp,
                color = Gabsy.Mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            if (r.lastText.isNotBlank()) {
                Text(timeAgoId(r.lastAt), fontSize = 11.sp, color = Gabsy.Accent, fontWeight = FontWeight.Bold)
            }
            Text(
                "›",
                color = Gabsy.Mute,
                fontSize = 24.sp,
                lineHeight = 24.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}

@Composable
fun ChatListScreen() {
    val rooms by rememberRooms()
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 18.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Chat",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    lineHeight = 33.sp,
                    letterSpacing = (-0.7).sp,
                )
                Text("Ngobrol santai, tetap dekat", color = Gabsy.Mute, fontSize = 12.sp)
            }
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(17.dp))
                    .background(Gabsy.AuroraDiagonal)
                    .clickable { ChatUi.newChat = true },
                contentAlignment = Alignment.Center,
            ) {
                Icon(KilauIcons.Add, "Chat baru", Modifier.size(25.dp), tint = Gabsy.OnAurora)
            }
        }
        val list = rooms
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gabsy.Accent)
            }
            list.isEmpty() -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 20.dp)
                    .glassPanel(RoundedCornerShape(30.dp), alpha = .92f, shadow = 6.dp)
                    .padding(horizontal = 28.dp, vertical = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Comment, null, Modifier.size(31.dp), tint = Gabsy.OnAurora)
                    }
                    Text(
                        "Belum ada chat",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 19.sp,
                        modifier = Modifier.padding(top = 17.dp),
                    )
                    Text(
                        "Mulai percakapan baru, atau buka profil temanmu lalu tekan Pesan.",
                        color = Gabsy.Mute,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(top = 7.dp),
                    )
                    Button(
                        onClick = { ChatUi.newChat = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(top = 19.dp).height(48.dp),
                    ) {
                        Text("Mulai chat baru", fontWeight = FontWeight.Bold)
                    }
                }
            }
            else -> LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 140.dp)) {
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

    Column(Modifier.fillMaxSize().background(Gabsy.PageBrush).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 14.dp, top = 14.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Chat baru",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 28.sp,
                    lineHeight = 31.sp,
                    letterSpacing = (-0.6).sp,
                )
                Text(
                    when {
                        picked.isEmpty() -> "Pilih teman untuk mulai ngobrol"
                        picked.size == 1 -> "1 orang dipilih untuk DM"
                        else -> "${picked.size} orang dipilih untuk room grup"
                    },
                    color = Gabsy.Mute,
                    fontSize = 12.sp,
                )
            }
            TextButton(onClick = { ChatUi.newChat = false }) {
                Text("Batal", fontWeight = FontWeight.Bold)
            }
        }
        if (ids.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 20.dp)
                    .glassPanel(RoundedCornerShape(30.dp), alpha = .92f, shadow = 6.dp)
                    .padding(horizontal = 28.dp, vertical = 36.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Search, null, Modifier.size(30.dp), tint = Gabsy.OnAurora)
                    }
                    Text(
                        "Belum mengikuti siapa pun",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 17.dp),
                    )
                    Text(
                        "Ikuti teman dulu, lalu mulai chat dari sini.",
                        color = Gabsy.Mute,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        modifier = Modifier.padding(top = 7.dp),
                    )
                    Button(
                        onClick = { ChatUi.newChat = false; PeopleUi.find = true },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.padding(top = 19.dp).height(48.dp),
                    ) { Text("Cari teman", fontWeight = FontWeight.Bold) }
                }
            }
            Spacer(Modifier.weight(1f))
        } else {
            Text(
                "Satu orang untuk DM, dua orang atau lebih untuk room grup.",
                fontSize = 13.sp,
                color = Gabsy.Mute,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 6.dp),
            )
            LazyColumn(
                Modifier.weight(1f),
                contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            ) {
                items(ids, key = { it }) { uid ->
                    val name = UserStore.cache[uid]?.name?.takeIf { it.isNotBlank() } ?: "pengguna"
                    val bio = UserStore.cache[uid]?.bio.orEmpty()
                    val on = uid in picked
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .clip(RoundedCornerShape(23.dp))
                            .background(
                                if (on) Gabsy.Accent.copy(alpha = if (Gabsy.dark) .20f else .11f)
                                else Gabsy.Panel.copy(alpha = .90f),
                            )
                            .border(
                                1.dp,
                                if (on) Gabsy.Aurora
                                else Brush.linearGradient(listOf(Gabsy.Edge, Gabsy.Edge)),
                                RoundedCornerShape(23.dp),
                            )
                            .clickable { picked = if (on) picked - uid else picked + uid }
                            .padding(horizontal = 13.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            Modifier
                                .size(52.dp)
                                .border(2.dp, if (on) Gabsy.Aurora else Brush.linearGradient(listOf(Gabsy.Line, Gabsy.Line)), CircleShape)
                                .padding(2.5.dp),
                        ) {
                            UserAvatar(uid, name, Modifier.fillMaxSize())
                        }
                        Column(Modifier.padding(start = 12.dp, end = 10.dp).weight(1f)) {
                            Text(
                                name,
                                fontWeight = FontWeight.Bold,
                                fontSize = 15.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                bio.ifBlank { if (on) "Dipilih" else "Ketuk untuk memilih" },
                                color = if (on && bio.isBlank()) Gabsy.Accent else Gabsy.Mute,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        Box(
                            Modifier
                                .size(29.dp)
                                .clip(CircleShape)
                                .background(
                                    if (on) Gabsy.AuroraDiagonal
                                    else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)),
                                )
                                .border(
                                    1.5.dp,
                                    if (on) Color.Transparent else Gabsy.Line,
                                    CircleShape,
                                ),
                            contentAlignment = Alignment.Center,
                        ) {
                            if (on) {
                                Text("✓", color = Gabsy.OnAurora, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                            }
                        }
                    }
                }
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
        ) {
            if (picked.size >= 2) {
                OutlinedTextField(
                    value = groupName,
                    onValueChange = { if (it.length <= 40) groupName = it },
                    label = { Text("Nama room") },
                    placeholder = { Text("Contoh: Nongkrong Sabtu") },
                    singleLine = true,
                    shape = RoundedCornerShape(18.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = Gabsy.Panel,
                        unfocusedContainerColor = Gabsy.Panel.copy(alpha = .88f),
                        focusedBorderColor = Gabsy.Accent,
                        unfocusedBorderColor = Gabsy.Edge,
                        cursorColor = Gabsy.Accent2,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
            }
            err?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                )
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
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth().height(54.dp),
            ) {
                Text(
                    when {
                        busy -> "Membuat chat..."
                        picked.size >= 2 -> "Buat room (${picked.size + 1} orang)"
                        else -> "Mulai chat"
                    },
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 15.sp,
                )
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
