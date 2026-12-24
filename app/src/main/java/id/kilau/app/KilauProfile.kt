package id.kilau.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import java.util.Date
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext

// ---------- Data profil pengguna ----------

data class UserDoc(
    val name: String = "",
    val bio: String = "",
    val photo: String = "",
    val verified: Boolean = false,
)

object UserStore {
    val cache = mutableStateMapOf<String, UserDoc>()

    suspend fun load(uid: String, force: Boolean = false): UserDoc {
        if (!force) cache[uid]?.let { return it }
        val snap = Firebase.firestore.collection("users").document(uid).get().await()
        val d = UserDoc(
            snap.getString("displayName") ?: "",
            snap.getString("bio") ?: "",
            snap.getString("photo") ?: "",
            snap.getBoolean("verified") ?: false,
        )
        cache[uid] = d
        return d
    }

    suspend fun save(uid: String, d: UserDoc) {
        Firebase.firestore.collection("users").document(uid)
            .set(
                mapOf("displayName" to d.name, "bio" to d.bio, "photo" to d.photo, "nameLower" to d.name.lowercase()),
                SetOptions.merge(),
            )
            .await()
        cache[uid] = d.copy(verified = cache[uid]?.verified ?: false)
    }
}

fun displayNameOf(uid: String, fallback: String): String =
    UserStore.cache[uid]?.name?.takeIf { it.isNotBlank() } ?: fallback

@Composable
fun rememberBase64Bitmap(data: String, sample: Int = 1): ImageBitmap? {
    // remember(data, sample): bitmap langsung reset saat data berubah.
    // produceState lama mempertahankan bitmap sebelumnya selama decode
    // berjalan, jadi foto/postingan orang lain bisa tampil sesaat.
    var bmp by remember(data, sample) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(data, sample) {
        bmp = null
        if (data.isEmpty()) return@LaunchedEffect
        val decoded = withContext(Dispatchers.Default) {
            runCatching {
                val b = Base64.decode(data, Base64.NO_WRAP)
                val o = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)?.asImageBitmap()
            }.getOrNull()
        }
        if (isActive) bmp = decoded
    }
    return bmp
}

@Composable
fun UserAvatar(uid: String, name: String, modifier: Modifier = Modifier) {
    LaunchedEffect(uid) {
        if (uid.isNotEmpty() && UserStore.cache[uid] == null) runCatching { UserStore.load(uid) }
    }
    val bmp = rememberBase64Bitmap(UserStore.cache[uid]?.photo.orEmpty())
    if (bmp != null) {
        Image(bmp, null, modifier.clip(CircleShape), contentScale = ContentScale.Crop)
    } else {
        Avatar(name, Gabsy.Raised, modifier)
    }
}

// Potong tengah jadi persegi 256x256 lalu jadikan teks base64.
fun processAvatar(ctx: android.content.Context, uri: Uri): String? = runCatching {
    val src = ImageDecoder.createSource(ctx.contentResolver, uri)
    val bmp = ImageDecoder.decodeBitmap(src) { decoder, info, _ ->
        decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE)
        val w = info.size.width
        val h = info.size.height
        val f = 256f / minOf(w, h)
        val sw = maxOf(256, Math.round(w * f))
        val sh = maxOf(256, Math.round(h * f))
        decoder.setTargetSize(sw, sh)
        val l = (sw - 256) / 2
        val t = (sh - 256) / 2
        decoder.setCrop(Rect(l, t, l + 256, t + 256))
    }
    val out = ByteArrayOutputStream()
    bmp.compress(Bitmap.CompressFormat.JPEG, 80, out)
    Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
}.getOrNull()

// ---------- Postingan milik sendiri ----------

class MyPost(
    val id: String,
    val image: String,
    val likes: Long,
    val time: Long,
    val caption: String = "",
    val comments: Long = 0L,
)

// Mengembalikan (daftar postingan, gagalMemuat). Error listener tidak
// lagi disamarkan jadi daftar kosong ("Belum ada postingan"), supaya
// pengguna tahu bedanya jaringan/izin bermasalah vs memang belum posting.
@Composable
private fun rememberMyPosts(uid: String): Pair<State<List<MyPost>?>, State<Boolean>> {
    val st = remember(uid) { mutableStateOf<List<MyPost>?>(null) }
    val err = remember(uid) { mutableStateOf(false) }
    DisposableEffect(uid) {
        val reg = Firebase.firestore.collection("posts").whereEqualTo("authorId", uid)
            .addSnapshotListener { snap, e ->
                if (e == null && snap != null) {
                    err.value = false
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
                } else if (e != null) {
                    err.value = true
                    if (st.value == null) st.value = emptyList()
                }
            }
        onDispose { reg.remove() }
    }
    return st to err
}

// ---------- Potongan kecil ----------

@Composable
private fun MenuButton(onClick: () -> Unit) {
    val ink = Gabsy.Ink
    Box(
        Modifier
            .size(46.dp)
            .glassPanel(CircleShape, alpha = .90f, shadow = 5.dp)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Pengaturan" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(24.dp)) {
            for (i in 0..2) {
                val y = size.height * (0.25f + 0.25f * i)
                drawLine(
                    ink, Offset(size.width * .12f, y), Offset(size.width * .88f, y),
                    strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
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
private fun Thumb(p: MyPost, modifier: Modifier, onClick: () -> Unit) {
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
fun NameWithBadge(
    name: String,
    verified: Boolean,
    modifier: Modifier = Modifier,
    fontSize: TextUnit = 16.sp,
    fontWeight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = Int.MAX_VALUE,
) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            name,
            fontWeight = fontWeight,
            fontSize = fontSize,
            maxLines = maxLines,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        if (verified) {
            Icon(
                Icons.Filled.CheckCircle,
                contentDescription = "Terverifikasi",
                tint = Gabsy.Accent3,
                modifier = Modifier.padding(start = 4.dp).size(16.dp),
            )
        }
    }
}

// ---------- Halaman profil ----------

@Composable
fun ProfileScreen() {
    val user = Firebase.auth.currentUser
    val uid = user?.uid ?: ""
    var page by remember { mutableStateOf("profil") }
    var editFrom by remember { mutableStateOf("profil") }
    LaunchedEffect(uid) {
        if (uid.isNotEmpty()) runCatching { UserStore.load(uid) }
    }
    when (page) {
        "pengaturan" -> {
            BackHandler { page = "profil" }
            SettingsPage(
                onBack = { page = "profil" },
                onEdit = { editFrom = "pengaturan"; page = "edit" },
            )
        }
        "edit" -> {
            BackHandler { page = editFrom }
            EditProfilePage(uid, onBack = { page = editFrom })
        }
        else -> ProfileMain(
            uid, user?.email ?: "",
            onSettings = { page = "pengaturan" },
            onEdit = { editFrom = "profil"; page = "edit" },
        )
    }
}

@Composable
private fun ProfileMain(uid: String, email: String, onSettings: () -> Unit, onEdit: () -> Unit) {
    val doc = UserStore.cache[uid]
    // Bedakan "masih memuat" dan "gagal memuat" dari profil kosong:
    // dulu error diam-diam berubah jadi nama dari email + "Belum ada bio".
    var loadError by remember(uid) { mutableStateOf(false) }
    var retryTick by remember(uid) { mutableIntStateOf(0) }
    LaunchedEffect(uid, retryTick) {
        if (uid.isEmpty()) return@LaunchedEffect
        try {
            UserStore.load(uid, force = retryTick > 0)
            loadError = false
        } catch (e: Exception) {
            if (UserStore.cache[uid] == null) loadError = true
        }
    }
    val name = doc?.name?.takeIf { it.isNotBlank() }
        ?: if (doc == null && !loadError) "Memuat profil..."
        else email.substringBefore("@").ifBlank { "pengguna" }
    val bio = doc?.bio.orEmpty()
    val verified = doc?.verified == true
    val photo = rememberBase64Bitmap(doc?.photo.orEmpty())
    val (postsState, postsErrorState) = rememberMyPosts(uid)
    val posts by postsState
    val postsError by postsErrorState
    val totalLikes = posts?.sumOf { it.likes } ?: 0L
    var viewerIndex by remember(uid) { mutableStateOf<Int?>(null) }

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    "Profil",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 30.sp,
                    lineHeight = 33.sp,
                    letterSpacing = (-0.7).sp,
                )
                Text("Ruang personalmu di gabsy", color = Gabsy.Mute, fontSize = 12.sp)
            }
            MenuButton(onSettings)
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
                            "Profil kamu",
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
                    when {
                        bio.isNotBlank() -> bio
                        doc == null && !loadError -> "Memuat bio..."
                        loadError && doc == null -> "Bio tidak bisa dimuat."
                        else -> "Belum ada bio. Ceritakan sedikit tentang dirimu."
                    },
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = if (bio.isNotBlank()) Gabsy.Ink else Gabsy.Mute,
                    modifier = Modifier.padding(top = 18.dp),
                )
                if (loadError && doc == null) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Gagal memuat profil. Periksa koneksi lalu coba lagi.",
                            fontSize = 13.sp,
                            color = MaterialTheme.colorScheme.error,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { loadError = false; retryTick++ }) { Text("Coba lagi") }
                    }
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 19.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Stat(totalLikes.toString(), "Suka", Modifier.weight(1f))
                    Stat(rememberIdSet("users/$uid/followers").value.size.toString(), "Pengikut", Modifier.weight(1f))
                    Stat(FollowState.ids.size.toString(), "Mengikuti", Modifier.weight(1f))
                }
                Row(
                    Modifier.fillMaxWidth().padding(top = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .weight(1.25f)
                            .height(50.dp)
                            .clip(RoundedCornerShape(17.dp))
                            .background(Gabsy.AuroraDiagonal)
                            .clickable(onClick = onEdit),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("Edit profil", color = Gabsy.OnAurora, fontWeight = FontWeight.ExtraBold, fontSize = 14.sp)
                    }
                    OutlinedButton(
                        onClick = onSettings,
                        shape = RoundedCornerShape(17.dp),
                        modifier = Modifier.weight(1f).height(50.dp),
                    ) {
                        Text("Pengaturan", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    }
                }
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
                    Text("Momen yang kamu bagikan", color = Gabsy.Mute, fontSize = 12.sp)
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
                list == null -> Box(
                    Modifier.fillMaxWidth().padding(32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(color = Gabsy.Accent)
                }
                list.isEmpty() && postsError -> Box(
                    Modifier
                        .fillMaxWidth()
                        .glassPanel(RoundedCornerShape(28.dp), alpha = .92f, shadow = 6.dp)
                        .padding(horizontal = 26.dp, vertical = 32.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Gagal memuat postingan. Periksa koneksi, lalu buka lagi halaman ini.",
                        color = MaterialTheme.colorScheme.error,
                        fontSize = 14.sp,
                        lineHeight = 21.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    )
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
                            Icon(KilauIcons.Add, null, Modifier.size(28.dp), tint = Gabsy.OnAurora)
                        }
                        Text(
                            "Belum ada postingan",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 17.sp,
                            modifier = Modifier.padding(top = 15.dp),
                        )
                        Text(
                            "Foto pertamamu akan tampil di sini.",
                            color = Gabsy.Mute,
                            fontSize = 13.sp,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
                else -> {
                    if (postsError) {
                        Text(
                            "Postingan terbaru gagal dimuat; menampilkan yang tersimpan.",
                            color = Gabsy.Mute,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 10.dp),
                        )
                    }
                    list.chunked(3).forEachIndexed { rowIndex, row ->
                        Row(
                            Modifier.fillMaxWidth().padding(bottom = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            row.forEachIndexed { colIndex, post ->
                                Thumb(post, Modifier.weight(1f)) {
                                    viewerIndex = rowIndex * 3 + colIndex
                                }
                            }
                            repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
            }
        }
    }
    // Penampil postingan ala Instagram di atas halaman profil.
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
