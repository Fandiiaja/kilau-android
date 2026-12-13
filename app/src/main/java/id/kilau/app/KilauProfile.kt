package id.kilau.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import android.net.Uri
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.firestore
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

// ---------- Data profil pengguna ----------

data class UserDoc(val name: String = "", val bio: String = "", val photo: String = "")

object UserStore {
    val cache = mutableStateMapOf<String, UserDoc>()

    suspend fun load(uid: String, force: Boolean = false): UserDoc {
        if (!force) cache[uid]?.let { return it }
        val snap = Firebase.firestore.collection("users").document(uid).get().await()
        val d = UserDoc(
            snap.getString("displayName") ?: "",
            snap.getString("bio") ?: "",
            snap.getString("photo") ?: "",
        )
        cache[uid] = d
        return d
    }

    suspend fun save(uid: String, d: UserDoc) {
        Firebase.firestore.collection("users").document(uid)
            .set(mapOf("displayName" to d.name, "bio" to d.bio, "photo" to d.photo))
            .await()
        cache[uid] = d
    }
}

@Composable
fun displayNameOf(uid: String, fallback: String): String =
    UserStore.cache[uid]?.name?.takeIf { it.isNotBlank() } ?: fallback

@Composable
fun rememberBase64Bitmap(data: String, sample: Int = 1): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, data, sample) {
        value = if (data.isEmpty()) null else withContext(Dispatchers.Default) {
            runCatching {
                val b = Base64.decode(data, Base64.NO_WRAP)
                val o = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeByteArray(b, 0, b.size, o)?.asImageBitmap()
            }.getOrNull()
        }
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

class MyPost(val id: String, val image: String, val likes: Long, val time: Long)

@Composable
private fun rememberMyPosts(uid: String): State<List<MyPost>?> {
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

// ---------- Ikon & potongan kecil ----------

private val BackIcon: ImageVector = ImageVector.Builder("back", 24.dp, 24.dp, 24f, 24f).apply {
    addPath(
        addPathNodes("M15 5L8 12L15 19"),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(44.dp).clip(CircleShape).clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(BackIcon, "Kembali", Modifier.size(26.dp), tint = Gabsy.Ink)
        }
        Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp, modifier = Modifier.padding(start = 6.dp))
    }
}

@Composable
private fun MenuButton(onClick: () -> Unit) {
    val ink = Gabsy.Ink
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick)
            .semantics { contentDescription = "Pengaturan" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(26.dp)) {
            for (i in 0..2) {
                val y = size.height * (0.25f + 0.25f * i)
                drawLine(
                    ink, Offset(size.width * .1f, y), Offset(size.width * .9f, y),
                    strokeWidth = 2.4.dp.toPx(), cap = StrokeCap.Round,
                )
            }
        }
    }
}

@Composable
private fun Stat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(label, fontSize = 13.sp, color = Gabsy.Mute)
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text, color = Gabsy.Mute, fontSize = 12.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 22.dp, bottom = 2.dp),
    )
}

@Composable
private fun SettingRow(title: String, sub: String, onClick: (() -> Unit)? = null) {
    Column(
        Modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(vertical = 14.dp),
    ) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        if (sub.isNotBlank()) {
            Text(sub, fontSize = 13.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 2.dp))
        }
    }
    HorizontalDivider(color = Gabsy.Line)
}

@Composable
private fun ThemeChip(label: String, value: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val on = ThemeSettings.mode == value
    val shape = RoundedCornerShape(12.dp)
    Box(
        modifier
            .height(44.dp)
            .clip(shape)
            .background(if (on) Gabsy.Ink else Color.Transparent)
            .border(1.dp, if (on) Gabsy.Ink else Gabsy.Line, shape)
            .clickable { ThemeSettings.set(ctx, value) },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (on) Gabsy.Bg else Gabsy.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
}

@Composable
private fun Thumb(p: MyPost, modifier: Modifier) {
    val bmp = rememberBase64Bitmap(p.image, sample = 4)
    Box(modifier.aspectRatio(4f / 5f).background(Gabsy.Panel)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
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
    val name = doc?.name?.takeIf { it.isNotBlank() } ?: email.substringBefore("@").ifBlank { "pengguna" }
    val bio = doc?.bio.orEmpty()
    val photo = rememberBase64Bitmap(doc?.photo.orEmpty())
    val posts by rememberMyPosts(uid)
    val totalLikes = posts?.sumOf { it.likes } ?: 0L

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(name, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1, modifier = Modifier.weight(1f))
            MenuButton(onSettings)
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 140.dp),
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
                Stat(totalLikes.toString(), "Suka", Modifier.weight(1f))
                Stat("0", "Pengikut", Modifier.weight(1f))
                Stat("0", "Mengikuti", Modifier.weight(1f))
            }
            HorizontalDivider(color = Gabsy.Line)
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp))
            Text(
                if (bio.isBlank()) "Belum ada bio" else bio,
                fontSize = 14.sp, color = Gabsy.Mute, modifier = Modifier.padding(top = 2.dp),
            )
            OutlinedButton(onClick = onEdit, modifier = Modifier.fillMaxWidth().padding(top = 14.dp)) {
                Text("Edit profil")
            }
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
                        row.forEach { Thumb(it, Modifier.weight(1f)) }
                        repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
            }
        }
    }
}

// ---------- Pengaturan ----------

@Composable
private fun SettingsPage(onBack: () -> Unit, onEdit: () -> Unit) {
    val scope = rememberCoroutineScope()
    val email = Firebase.auth.currentUser?.email ?: ""
    var resetMsg by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp),
    ) {
        TopBar("Pengaturan", onBack)
        SectionLabel("AKUN")
        SettingRow("Edit profil", "Nama, bio, dan foto profil", onEdit)
        SectionLabel("TAMPILAN")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeChip("Sistem", "sistem", Modifier.weight(1f))
            ThemeChip("Gelap", "gelap", Modifier.weight(1f))
            ThemeChip("Terang", "terang", Modifier.weight(1f))
        }
        SectionLabel("KEAMANAN")
        SettingRow("Email", email)
        SettingRow("Ubah kata sandi", resetMsg ?: "Kirim tautan pengaturan ulang ke emailmu") {
            scope.launch {
                resetMsg = try {
                    Firebase.auth.sendPasswordResetEmail(email).await()
                    "Tautan dikirim ke $email. Cek kotak masuk dan folder spam."
                } catch (e: Exception) {
                    "Gagal: ${e.message}"
                }
            }
        }
        SectionLabel("TENTANG")
        SettingRow("Versi", "0.1.0")
        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = { Firebase.auth.signOut() }, modifier = Modifier.fillMaxWidth()) {
            Text("Keluar", color = MaterialTheme_error())
        }
    }
}

@Composable
private fun MaterialTheme_error(): Color = androidx.compose.material3.MaterialTheme.colorScheme.error

// ---------- Edit profil ----------

@Composable
private fun EditProfilePage(uid: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val cur = UserStore.cache[uid]
    val emailName = Firebase.auth.currentUser?.email?.substringBefore("@").orEmpty()
    var name by remember { mutableStateOf(cur?.name?.takeIf { it.isNotBlank() } ?: emailName) }
    var bio by remember { mutableStateOf(cur?.bio.orEmpty()) }
    var photo by remember { mutableStateOf(cur?.photo.orEmpty()) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val bmp = rememberBase64Bitmap(photo)

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            busy = true
            msg = null
            scope.launch {
                val res = withContext(Dispatchers.Default) { processAvatar(ctx, uri) }
                if (res == null) msg = "Foto tidak bisa diproses. Coba foto lain." else photo = res
                busy = false
            }
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 140.dp),
    ) {
        TopBar("Edit profil", onBack)
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier.size(110.dp).clip(CircleShape).background(Gabsy.Raised).clickable(enabled = !busy) { pick() },
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                } else {
                    Text(name.take(1).uppercase(), fontWeight = FontWeight.Bold, fontSize = 42.sp)
                }
            }
            TextButton(onClick = { pick() }, enabled = !busy) { Text(if (busy) "Memproses..." else "Ganti foto") }
        }
        Spacer(Modifier.height(8.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 30) name = it },
            label = { Text("Nama") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
       
