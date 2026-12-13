package id.kilau.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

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
private fun errorColor(): Color = MaterialTheme.colorScheme.error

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

// ---------- Pengaturan ----------

@Composable
fun SettingsPage(onBack: () -> Unit, onEdit: () -> Unit) {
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
            Text("Keluar", color = errorColor())
        }
    }
}

// ---------- Edit profil ----------

@Composable
fun EditProfilePage(uid: String, onBack: () -> Unit) {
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
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = bio,
            onValueChange = { if (it.length <= 150) bio = it },
            label = { Text("Bio") },
            modifier = Modifier.fillMaxWidth().height(120.dp),
        )
        msg?.let {
            Text(it, color = errorColor(), fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = {
                busy = true
                msg = null
                scope.launch {
                    try {
                        withTimeout(20_000) { UserStore.save(uid, UserDoc(name.trim(), bio.trim(), photo)) }
                        onBack()
                    } catch (e: Exception) {
                        msg = "Gagal menyimpan: ${e.message}"
                    } finally {
                        busy = false
                    }
                }
            },
            enabled = !busy && name.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(50.dp),
        ) {
            Text(if (busy) "Tunggu..." else "Simpan")
        }
    }
}
