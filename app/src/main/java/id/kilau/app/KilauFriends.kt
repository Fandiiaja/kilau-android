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
import androidx.compose.ui.graphics.Brush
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
import java.util.Date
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
        val d = UserDoc(
            it.getString("displayName") ?: "",
            it.getString("bio") ?: "",
            it.getString("photo") ?: "",
            it.getBoolean("verified") ?: false,
        )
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
                            it.getString("caption") ?: "",
                            it.getLong("commentCount") ?: 0L,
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
        Modifier
            .size(46.dp)
            .glassPanel(CircleShape, alpha = .90f, shadow = 5.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(BackIconP, "Kembali", Modifier.size(25.dp), tint = Gabsy.Ink)
    }
}

@Composable
private fun StatP(value: String, label: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .clip(RoundedCornerShape(19.dp))
            .background(Gabsy.Raised.copy(alpha = if (Gabsy.dark) .58f else .72f))
            .border(1.dp, Gabsy.Edge, RoundedCornerShape(19.dp))
            .padding(horizontal = 6.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, maxLines = 1)
        Text(label, fontSize = 12.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 2.dp))
    }
}

@Composable
private fun ThumbV2(p: MyPost, modifier: Modifier, onClick: () -> Unit) {
    val bmp = rememberBase64Bitmap(p.image, sample = 4)
    Box(
        modifier
            .aspectRatio(4f / 5f)
            .clip(RoundedCornerShape(19.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Gabsy.Accent.copy(alpha = .28f),
                        Gabsy.Accent2.copy(alpha = .20f),
                        Gabsy.Accent3.copy(alpha = .22f),
                    ),
                ),
            )
            .border(1.dp, Gabsy.Edge, RoundedCornerShape(19.dp))
            .clickable(onClick = onClick),
    ) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (p.likes > 0) {
            Row(
                Modifier
                    .align(Alignment.BottomStart)
                    .padding(8.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.Black.copy(alpha = .48f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(KilauIcons.HeartFilled, null, Modifier.size(13.dp), tint = Color.White)
                Text(p.likes.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
fun FollowButton(other: String, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val on = other in FollowState.ids
    var busy by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .height(46.dp)
            .clip(shape)
            .background(
                if (on) Brush.linearGradient(listOf(Gabsy.Raised, Gabsy.Raised))
                else Gabsy.AuroraDiagonal,
            )
            .border(1.dp, if (on) Gabsy.Edge else Color.Transparent, shape)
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
            when {
                busy -> "Tunggu..."
                on -> "Mengikuti"
                else -> "Ikuti"
            },
            color = if (on) Gabsy.Ink else Gabsy.OnAurora,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 13.sp,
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
            .padding(horizontal = 16.dp, vertical = 5.dp)
            .glassPanel(RoundedCornerShape(24.dp), alpha = .92f, shadow = 5.dp)
            .clickable { PeopleUi.open(uid) }
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(54.dp)
                .border(2.dp, Gabsy.Aurora, CircleShape)
                .padding(2.5.dp),
        ) {
            UserAvatar(uid, name, Modifier.fillMaxSize())
        }
        Column(Modifier.padding(start = 12.dp, end = 10.dp).weight(1f)) {
            NameWithBadge(name, d.verified, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                d.bio.ifBlank { "Lihat profil" },
                fontSize = 13.sp,
                color = Gabsy.Mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        FollowButton(uid, Modifier.width(104.dp))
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

    Column(Modifier.fillMaxSize().background(Gabsy.PageBrush).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackBtn { PeopleUi.find = false }
            Column(Modifier.padding(start = 12.dp)) {
                Text(
                    "Cari teman",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 26.sp,
                    lineHeight = 29.sp,
                    letterSpacing = (-0.6).sp,
                )
                Text("Temukan orang untuk diikuti", color = Gabsy.Mute, fontSize = 12.sp)
            }
        }
        OutlinedTextField(
            value = q,
            onValueChange = { if (it.length <= 30) q = it },
            placeholder = { Text("Cari nama") },
            leadingIcon = {
                Icon(KilauIcons.Search, contentDescription = null, tint = Gabsy.Accent)
            },
            singleLine = true,
            shape = RoundedCornerShape(21.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Gabsy.Panel.copy(alpha = .94f),
                unfocusedContainerColor = Gabsy.Panel.copy(alpha = .88f),
                focusedBorderColor = Gabsy.Accent,
                unfocusedBorderColor = Gabsy.Edge,
                focusedTextColor = Gabsy.Ink,
                unfocusedTextColor = Gabsy.Ink,
                cursorColor = Gabsy.Accent2,
            ),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Spacer(Modifier.height(10.dp))
        val list = results
        when {
            err != null -> Text(
                "Gagal mencari: $err",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier
                    .padding(horizontal = 18.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            )
            list == null -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gabsy.Accent)
            }
            list.isEmpty() -> Box(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 18.dp)
                    .glassPanel(RoundedCornerShape(30.dp), alpha = .92f, shadow = 6.dp)
                    .padding(horizontal = 28.dp, vertical = 34.dp),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(21.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Search, null, Modifier.size(29.dp), tint = Gabsy.OnAurora)
                    }
                    Text(
                        if (q.isBlank()) "Belum ada pengguna lain" else "Tidak ada yang cocok",
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 17.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    Text(
                        if (q.isBlank()) "Ajak temanmu mendaftar dulu." else "Coba nama lain atau periksa ejaannya.",
                        color = Gabsy.Mute,
                        textAlign = TextAlign.Center,
                        fontSize = 14.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
            else -> LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 140.dp)) {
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
    val verified = doc?.verified == true
    val photo = rememberBase64Bitmap(doc?.photo.orEmpty())
    val posts by rememberPostsOf(uid)
    val followers = rememberIdSet("users/$uid/followers").value.size
    val following = rememberIdSet("users/$uid/following").value.size
    val likes = posts?.sumOf { it.likes } ?: 0L
    var viewerIndex by remember(uid) { mutableStateOf<Int?>(null) }
    BackHandler(enabled = viewerIndex == null) { PeopleUi.view = null }

    Column(Modifier.fillMaxSize().background(Gabsy.PageBrush).statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 20.dp, top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackBtn { PeopleUi.view = null }
            Column(Modifier.padding(start = 12.dp).weight(1f)) {
                NameWithBadge(name, verified, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
                Text("Profil pengguna", color = Gabsy.Mute, fontSize = 12.sp)
            }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 140.dp),
        ) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .glassPanel(RoundedCornerShape(32.dp), alpha = .94f, shadow = 8.dp)
                    .border(1.dp, Gabsy.Aurora, RoundedCornerShape(32.dp))
                    .padding(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(98.dp)
                            .border(3.dp, Gabsy.Aurora, CircleShape)
                            .padding(4.dp),
                    ) {
                        if (photo != null) {
                            Image(
                                photo,
                                null,
                                Modifier.fillMaxSize().clip(CircleShape),
                                contentScale = ContentScale.Crop,
                            )
                        } else {
                            Avatar(name, Gabsy.Raised, Modifier.fillMaxSize())
                        }
                    }
                    Column(Modifier.padding(start = 16.dp).weight(1f)) {
                        NameWithBadge(
                            name,
                            verified,
                            fontSize = 22.sp,
                            fontWeight = FontWeight.ExtraBold,
                            maxLines = 2,
                        )
                        Text(
                            if (uid == me) "Profil kamu" else "Pengguna gabsy",
                            color = Gabsy.OnAurora,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.ExtraBold,
                            modifier = Modifier
                                .padding(top = 8.dp)
                                .clip(RoundedCornerShape(50))
                                .background(Gabsy.Aurora)
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                        )
                    }
                }
                Text(
                    if (bio.isBlank()) "Belum ada bio" else bio,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = if (bio.isBlank()) Gabsy.Mute else Gabsy.Ink,
                    modifier = Modifier.padding(top = 18.dp),
                )
                Row(
                    Modifier.fillMaxWidth().padding(top = 19.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    StatP(likes.toString(), "Suka", Modifier.weight(1f))
                    StatP(followers.toString(), "Pengikut", Modifier.weight(1f))
                    StatP(following.toString(), "Mengikuti", Modifier.weight(1f))
                }
                if (uid != me) ProfileActions(uid)
            }

            Row(
                Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .width(4.dp)
                        .height(27.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Gabsy.Aurora),
                )
                Column(Modifier.padding(start = 11.dp).weight(1f)) {
                    Text("Postingan", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                    Text("Momen yang dibagikan", color = Gabsy.Mute, fontSize = 12.sp)
                }
                posts?.let {
                    Text(
                        "${it.size} foto",
                        color = Gabsy.Accent,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Gabsy.Accent.copy(alpha = .13f))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            val list = posts
            when {
                list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = Gabsy.Accent)
                }
                list.isEmpty() -> Box(
                    Modifier
                        .fillMaxWidth()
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
                            Icon(KilauIcons.Home, null, Modifier.size(28.dp), tint = Gabsy.OnAurora)
                        }
                        Text(
                            "Belum ada postingan",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            modifier = Modifier.padding(top = 15.dp),
                        )
                    }
                }
                else -> list.chunked(3).forEachIndexed { rowIndex, row ->
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        row.forEachIndexed { colIndex, post ->
                            ThumbV2(post, Modifier.weight(1f)) {
                                viewerIndex = rowIndex * 3 + colIndex
                            }
                        }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }

    val openIndex = viewerIndex
    val openPosts = posts
    if (openIndex != null && openPosts != null) {
        Box(Modifier.fillMaxSize().background(Gabsy.Bg).statusBarsPadding()) {
            ProfilePostsViewer(
                username = name,
                posts = openPosts.map {
                    FeedPost(it.id, uid, name, it.caption, it.image, it.likes, it.comments, Date(it.time))
                },
                startIndex = openIndex,
                onClose = { viewerIndex = null },
            )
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
