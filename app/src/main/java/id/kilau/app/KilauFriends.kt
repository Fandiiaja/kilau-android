package id.kilau.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.layout.ContentScale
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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

// ---------- Status layar & daftar yang diikuti ----------

object PeopleUi {
    var find by mutableStateOf(false)
    var view by mutableStateOf<String?>(null)
    fun open(uid: String) { view = uid }
    fun closeAll() { find = false; view = null }
}

object FollowState {
    var ids by mutableStateOf<Set<String>>(emptySet())
}

// ---------- Firestore ----------

// Pastikan profilku punya dokumen dan kolom nameLower, supaya bisa ditemukan lewat pencarian.
suspend fun ensureProfile() {
    val u = Firebase.auth.currentUser ?: return
    val ref = Firebase.firestore.collection("users").document(u.uid)
    val s = ref.get().await()
    val name = s.getString("displayName")?.takeIf { it.isNotBlank() }
        ?: u.email?.substringBefore("@")?.takeIf { it.isNotBlank() } ?: "pengguna"
    val bio = s.getString("bio") ?: ""
    val photo = s.getString("photo") ?: ""
    if (!s.exists() || s.getString("nameLower") != name.lowercase()) {
        ref.set(
            mapOf("displayName" to name, "bio" to bio, "photo" to photo, "nameLower" to name.lowercase()),
        ).await()
        UserStore.cache[u.uid] = UserDoc(name, bio, photo)
    }
}

suspend fun setFollow(other: String, follow: Boolean) {
    val me = Firebase.auth.currentUser?.uid ?: return
    if (me == other) return
    val db = Firebase.firestore
    val a = db.collection("users").document(me).collection("following").document(other)
    val b = db.collection("users").document(other).collection("followers").document(me)
    val batch = db.batch()
    if (follow) {
        batch.set(a, mapOf("at" to FieldValue.serverTimestamp()))
        batch.set(b, mapOf("at" to FieldValue.serverTimestamp()))
    } else {
        batch.delete(a)
        batch.delete(b)
    }
    batch.commit().await()
}

suspend fun searchUsers(q: String): List<Pair<String, UserDoc>> {
    val me = Firebase.auth.currentUser?.uid
    var ref: Query = Firebase.firestore.collection("users").orderBy("nameLower")
    if (q.isNotEmpty()) ref = ref.startAt(q).endAt(q + "\uf8ff")
    val docs = ref.limit(40).get().await().documents.filter { it.id != me }
    return docs.map {
        val d = UserDoc(it.getString("displayName") ?: "", it.getString("bio") ?: "", it.getString("photo") ?: "")
        UserStore.cache[it.id] = d
        it.id to d
    }
}

@Composable
fun rememberIdSet(path: String): State<Set<String>> {
    val st = remember(path) { mutableStateOf<Set<String>>(emptySet()) }
    DisposableEffect(path) {
        val reg = Firebase.firestore.collection(path)
            .addSnapshotListener { s, _ -> if (s != null) st.value = s.documents.map { it.id }.toSet() }
        onDispose { reg.remove() }
    }
    return st
}

@Composable
private fun rememberPostsOf(uid: String): State<List<MyPost>?> {
    val st = remember(uid) { mutableStateOf<List<MyPost>?>(null) }
    DisposableEffect(uid) {
        val reg = Firebase.firestore.collection("posts").whereEqualTo("authorId", uid)
            .addSnapshotListener { snap, e ->
                if (e == null && snap != null) {
                    st.value = snap.documents.map {
                        MyPost(
                            it.id,
                            it.getString("image") ?: "",
                            it.getLong("likeCount") ?: 0L,
                            it.getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                                ?.toDate()?.time ?: 0L,
                        )
                    }.sortedByDescending { it.time }
                } else if (e != null && st.value == null) {
                    st.value = emptyList()
                }
            }
        onDispose { reg.remove() }
    }
    return st
}

// ---------- Potongan tampilan ----------

private val BackIconP: ImageVector = ImageVector.Builder("back2", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        addPathNodes("M15 5L8 12L15 19"),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

@Composable
private fun BackBtn(onClick: () -> Unit) {
    Box(
        Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(BackIconP, "Kembali", Modifier.size(26.dp), tint = Gabsy.Ink)
    }
}

@Composable
private fun StatP(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(label, fontSize = 13.sp, color = Gabsy.Mute)
    }
}

@Composable
private fun ThumbV2(p: MyPost, modifier: Modifier) {
    val bmp = rememberBase64Bitmap(p.image, sample = 4)
    Box(modifier.aspectRatio(4f / 5f).background(Gabsy.Panel)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

@Composable
fun FollowButton(other: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val on = other in FollowState.ids
    var busy by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .height(36.dp)
            .clip(shape)
            .background(if (on) Color.Transparent else Gabsy.Ink)
            .border(1.dp, if (on) Gabsy.Line else Gabsy.Ink, shape)
            .clickable(enabled = !busy) {
                busy = true
                scope.launch {
                    runCatching { setFollow(other, !on) }
                    busy = false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            if (on) "Mengikuti" else "Ikuti",
            color = if (on) Gabsy.Ink else Gabsy.Bg,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

@Composable
private fun PersonRow(uid: String, d: UserDoc) {
    val name = d.name.ifBlank { "pengguna" }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { PeopleUi.open(uid) }
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        UserAvatar(uid, name, Modifier.size(46.dp))
        Column(Modifier.padding(horizontal = 12.dp).weight(1f)) {
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (d.bio.isNotBlank()) {
                Text(d.bio, fontSize = 13.sp, color = Gabsy.Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        FollowButton(uid)
    }
}

// ---------- Cari teman ----------

@Composable
fun FindScreen() {
    var q by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Pair<String, UserDoc>>?>(null) }
    var err by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(q) {
        delay(250)
        try {
            results = searchUsers(q.trim().lowercase())
            err = null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            err = e.message
            results = emptyList()
        }
    }
    BackHandler { PeopleUi.find = false }

    Column(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackBtn { PeopleUi.find = false }
            Text("Cari teman", fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 6.dp))
        }
        OutlinedTextField(
            value = q,
            onValueChange = { if (it.length <= 30) q = it },
            placeholder = { Text("Cari nama") },
            singleLine = true,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        )
        Spacer(Modifier.height(8.dp))
        val list = results
        when {
            err != null -> Text(
                "Gagal mencari: $err", color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(20.dp),
            )
            list == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            list.isEmpty() -> Text(
                if (q.isBlank()) "Belum ada pengguna lain.\nAjak temanmu mendaftar dulu." else "Tidak ada yang cocok.",
                color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = 140.dp)) {
                items(list, key = { it.first }) { PersonRow(it.first, it.second) }
            }
        }
    }
}

// ---------- Profil orang lain ----------

@Composable
fun OtherProfile(uid: String) {
    val me = Firebase.auth.currentUser?.uid ?: ""
    var doc by remember(uid) { mutableStateOf(UserStore.cache[uid]) }
    LaunchedEffect(uid) { runCatching { doc = UserStore.load(uid, force = true) } }
    val name = doc?.name?.takeIf { it.isNotBlank() } ?: "pengguna"
    val bio = doc?.bio.orEmpty()
    val photo = rememberBase64Bitmap(doc?.photo.orEmpty())
    val posts by rememberPostsOf(uid)
    val followers = rememberIdSet("users/$uid/followers").value.size
    val following = rememberIdSet("users/$uid/following").value.size
    val likes = posts?.sumOf { it.likes } ?: 0L
    BackHandler { PeopleUi.view = null }

    Column(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackBtn { PeopleUi.view = null }
            Text(
                name, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 140.dp),
        ) {
            if (photo != null) {
                Image(photo, null, Modifier.size(96.dp).clip(CircleShape), contentScale = ContentScale.Crop)
            } else {
                Box(
                    Modifier.size(96.dp).clip(CircleShape).background(Gabsy.Raised),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(name.take(1).uppercase(), fontWeight = FontWeight.Bold, fontSize = 38.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = Gabsy.Line)
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                StatP(likes.toString(), "Suka", Modifier.weight(1f))
                StatP(followers.toString(), "Pengikut", Modifier.weight(1f))
                StatP(following.toString(), "Mengikuti", Modifier.weight(1f))
            }
            HorizontalDivider(color = Gabsy.Line)
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp))
            Text(
                if (bio.isBlank()) "Belum ada bio" else bio,
                fontSize = 14.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 2.dp),
            )
            if (uid != me) FollowButton(uid, Modifier.fillMaxWidth().padding(top = 14.dp))
            Spacer(Modifier.height(20.dp))
            val list = posts
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator()
                }
                list.isEmpty() -> Box(Modifier.fillMaxWidth().padding(top = 28.dp), contentAlignment = Alignment.Center) {
                    Text("Belum ada postingan", color = Gabsy.Mute)
                }
                else -> list.chunked(3).forEach { row ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 2.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        row.forEach { ThumbV2(it, Modifier.weight(1f)) }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// ---------- Penghubung ke aplikasi ----------

@Composable
fun PeopleHost() {
    val me = Firebase.auth.currentUser?.uid ?: ""
    LaunchedEffect(me) { runCatching { ensureProfile() } }
    DisposableEffect(me) {
        if (me.isEmpty()) {
            onDispose { }
        } else {
            val reg = Firebase.firestore.collection("users").document(me).collection("following")
                .addSnapshotListener { s, _ -> if (s != null) FollowState.ids = s.documents.map { it.id }.toSet() }
            onDispose { reg.remove() }
        }
    }
    val v = PeopleUi.view
    when {
        v != null -> OtherProfile(v)
        PeopleUi.find -> FindScreen()
    }
}
