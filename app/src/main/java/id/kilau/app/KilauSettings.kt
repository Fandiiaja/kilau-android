package id.kilau.app

import android.app.NotificationManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.ui.graphics.Brush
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
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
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
    Row(
        Modifier.fillMaxWidth().padding(bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(46.dp)
                .glassPanel(CircleShape, alpha = .90f, shadow = 5.dp)
                .clickable(onClick = onBack),
            contentAlignment = Alignment.Center,
        ) {
            Icon(BackIcon, "Kembali", Modifier.size(25.dp), tint = Gabsy.Ink)
        }
        Column(Modifier.padding(start = 12.dp)) {
            Text(
                title,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 26.sp,
                lineHeight = 29.sp,
                letterSpacing = (-0.6).sp,
            )
            Text("Atur akun dan pengalamanmu", color = Gabsy.Mute, fontSize = 12.sp)
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Row(
        Modifier.padding(top = 24.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(18.dp)
                .clip(RoundedCornerShape(50))
                .background(Gabsy.Aurora),
        )
        Text(
            text,
            color = Gabsy.Accent,
            fontSize = 11.sp,
            fontWeight = FontWeight.ExtraBold,
            letterSpacing = 1.2.sp,
            modifier = Modifier.padding(start = 9.dp),
        )
    }
}

@Composable
private fun SettingRow(
    title: String,
    sub: String,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 9.dp)
            .glassPanel(RoundedCornerShape(22.dp), alpha = .92f, shadow = 4.dp)
            .then(
                if (onClick != null && enabled) Modifier.clickable(onClick = onClick)
                else Modifier
            )
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = if (enabled) Gabsy.Ink else Gabsy.Mute,
            )
            if (sub.isNotBlank()) {
                Text(
                    sub,
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = Gabsy.Mute,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        if (onClick != null) {
            Text(
                "›",
                color = if (enabled) Gabsy.Accent else Gabsy.Mute,
                fontSize = 26.sp,
                lineHeight = 26.sp,
                modifier = Modifier.padding(start = 12.dp),
            )
        }
    }
}

@Composable
private fun ThemeChip(label: String, value: String, modifier: Modifier) {
    val ctx = LocalContext.current
    val on = ThemeSettings.mode == value
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier
            .height(48.dp)
            .clip(shape)
            .background(
                if (on) Gabsy.AuroraDiagonal
                else Brush.linearGradient(
                    listOf(Gabsy.Panel.copy(alpha = .90f), Gabsy.Panel.copy(alpha = .90f)),
                ),
            )
            .border(1.dp, if (on) Color.Transparent else Gabsy.Edge, shape)
            .clickable { ThemeSettings.set(ctx, value) },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (on) Gabsy.OnAurora else Gabsy.Ink,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 14.sp,
        )
    }
}

// ---------- Pengaturan ----------

@Composable
fun SettingsPage(onBack: () -> Unit, onEdit: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val email = Firebase.auth.currentUser?.email ?: ""
    var resetMsg by remember { mutableStateOf<String?>(null) }
    var resetBusy by remember { mutableStateOf(false) }
    var showLogout by remember { mutableStateOf(false) }

    // Status izin yang menentukan musik background di Android 13 / XOS:
    // notifikasi pemutar + baterai tidak dibatasi. Diperiksa berkala
    // supaya berubah sendiri setelah pengguna kembali dari pengaturan
    // sistem tanpa harus keluar-masuk halaman ini.
    fun notifEnabled(): Boolean {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        val channelOk = nm?.areNotificationsEnabled() == true
        val permOk = Build.VERSION.SDK_INT < 33 ||
            ctx.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        return channelOk && permOk
    }
    fun batteryUnrestricted(): Boolean =
        ctx.getSystemService(PowerManager::class.java)
            ?.isIgnoringBatteryOptimizations(ctx.packageName) == true
    var notifOn by remember { mutableStateOf(notifEnabled()) }
    var batteryOk by remember { mutableStateOf(batteryUnrestricted()) }
    LaunchedEffect(Unit) {
        while (true) {
            notifOn = notifEnabled()
            batteryOk = batteryUnrestricted()
            delay(2000)
        }
    }
    fun openAppDetails() {
        runCatching {
            ctx.startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${ctx.packageName}"),
                )
            )
        }
    }

    if (showLogout) {
        AlertDialog(
            onDismissRequest = { showLogout = false },
            title = { Text("Keluar dari Gabsy?") },
            text = { Text("Musik yang sedang diputar akan dihentikan dan notifikasi pemutar ditutup.") },
            confirmButton = {
                TextButton(onClick = {
                    showLogout = false
                    // Hentikan playback + foreground service dulu, baru
                    // keluar — jangan tinggalkan musik/notifikasi akun lama.
                    MusicState.stopAll()
                    Firebase.auth.signOut()
                }) { Text("Keluar", color = errorColor()) }
            },
            dismissButton = {
                TextButton(onClick = { showLogout = false }) { Text("Batal") }
            },
        )
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
    ) {
        TopBar("Pengaturan", onBack)
        SectionLabel("AKUN")
        SettingRow("Edit profil", "Nama, bio, dan foto profil", onClick = onEdit)
        SectionLabel("MUSIK DI BACKGROUND")
        SettingRow(
            "Notifikasi pemutar",
            if (notifOn) {
                "Aktif — kontrol musik tampil saat keluar app atau layar mati. " +
                    "Ketuk untuk membuka pengaturan notifikasi."
            } else {
                "Mati — izinkan notifikasi agar kontrol musik tampil dan musik " +
                    "tidak mudah dimatikan sistem saat keluar app (Android 13). " +
                    "Ketuk untuk membuka pengaturan notifikasi."
            },
        ) {
            // Pengaturan notifikasi khusus app ini; fallback ke detail app.
            val ok = runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                )
            }.isSuccess
            if (!ok) openAppDetails()
        }
        SettingRow(
            "Baterai & mulai otomatis",
            if (batteryOk) {
                "Baterai sudah tidak dibatasi. Di Infinix/XOS, pastikan juga " +
                    "Mulai otomatis (Autostart) untuk Gabsy aktif bila tersedia, " +
                    "dan kunci Gabsy di recent apps bila musik masih mati."
            } else {
                "Ketuk, cari Gabsy, lalu pilih Tidak dibatasi. Di Infinix/XOS " +
                    "aktifkan juga Mulai otomatis (Autostart) untuk Gabsy bila ada. " +
                    "Ini mencegah musik mati saat keluar app."
            },
        ) {
            // Daftar optimasi baterai sistem (tanpa meminta permission
            // khusus REQUEST_IGNORE_BATTERY_OPTIMIZATIONS); fallback detail app.
            val ok = runCatching {
                ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            }.isSuccess
            if (!ok) openAppDetails()
        }
        SectionLabel("TAMPILAN")
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ThemeChip("Sistem", "sistem", Modifier.weight(1f))
            ThemeChip("Gelap", "gelap", Modifier.weight(1f))
            ThemeChip("Terang", "terang", Modifier.weight(1f))
        }
        SectionLabel("KEAMANAN")
        SettingRow("Email", email)
        val emailVerified = Firebase.auth.currentUser?.isEmailVerified == true
        SettingRow(
            "Verifikasi email",
            if (emailVerified) {
                "Terverifikasi — tautan lupa kata sandi dikirim ke email ini"
            } else {
                "Belum terverifikasi — ketuk untuk mengirim tautan verifikasi"
            },
            enabled = !emailVerified && email.isNotBlank(),
        ) {
            scope.launch {
                runCatching {
                    Firebase.auth.currentUser?.sendEmailVerification()?.await()
                }
            }
        }
        SettingRow(
            "Ubah kata sandi",
            when {
                resetBusy -> "Mengirim tautan pengaturan ulang..."
                resetMsg != null -> resetMsg!!
                email.isBlank() -> "Email akun tidak ditemukan. Masuk ulang lalu coba lagi."
                else -> "Kirim tautan pengaturan ulang ke emailmu"
            },
            enabled = !resetBusy && email.isNotBlank(),
        ) {
            if (resetBusy || email.isBlank()) return@SettingRow
            resetBusy = true
            resetMsg = null
            scope.launch {
                try {
                    Firebase.auth.sendPasswordResetEmail(email).await()
                    resetMsg = "Tautan dikirim ke $email. Cek kotak masuk dan folder spam."
                } catch (e: Exception) {
                    resetMsg = friendlyAuthError(e)
                } finally {
                    resetBusy = false
                }
            }
        }
        SectionLabel("PEMBARUAN OTA")
        SettingRow(
            "Versi & pembaruan",
            when {
                UpdateState.downloading ->
                    "Sedang mengunduh Gabsy ${UpdateState.latest} di dalam aplikasi…"
                UpdateState.latestBuild > BuildConfig.BUILD_NUMBER ->
                    "Gabsy ${UpdateState.latest} tersedia — ketuk untuk unduh & pasang tanpa membuka browser"
                UpdateState.checking ->
                    "Gabsy ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}) — memeriksa pembaruan…"
                UpdateState.checkError != null ->
                    "Gabsy ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}) — gagal memeriksa, ketuk untuk coba lagi"
                UpdateState.latest.isNotBlank() ->
                    "Gabsy ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}) — sudah versi terbaru, ketuk untuk periksa lagi"
                else ->
                    "Gabsy ${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}) — ketuk untuk cek pembaruan"
            },
        ) {
            // Pemeriksaan manual selalu membuka lagi dialog OTA bila ada
            // versi baru, walaupun sebelumnya pengguna memilih "Nanti".
            UpdateState.dismissed = ""
            UpdateState.tick++
        }
        Spacer(Modifier.height(24.dp))
        OutlinedButton(
            onClick = { showLogout = true },
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) {
            Text("Keluar", color = errorColor(), fontWeight = FontWeight.ExtraBold)
        }
    }
}

// ---------- Edit profil ----------

@Composable
fun EditProfilePage(uid: String, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val emailName = Firebase.auth.currentUser?.email?.substringBefore("@").orEmpty()
    // Field TIDAK diisi dari cache yang mungkin belum termuat: dulu
    // membuka halaman ini sebelum profil selesai dimuat membuat bio/foto
    // kosong, dan menekan Simpan menimpa bio/foto lama dengan kosong.
    // Sekarang profil dimuat dulu (force), field diisi setelah termuat,
    // dan Simpan nonaktif sampai termuat.
    var name by remember(uid) { mutableStateOf("") }
    var bio by remember(uid) { mutableStateOf("") }
    var photo by remember(uid) { mutableStateOf("") }
    var originalNameLower by remember(uid) { mutableStateOf("") }
    var loaded by remember(uid) { mutableStateOf(false) }
    var loadError by remember(uid) { mutableStateOf<String?>(null) }
    var retryTick by remember(uid) { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val bmp = rememberBase64Bitmap(photo)

    LaunchedEffect(uid, retryTick) {
        if (uid.isEmpty()) {
            loadError = "Sesi tidak ditemukan. Masuk ulang lalu coba lagi."
            return@LaunchedEffect
        }
        loaded = false
        loadError = null
        try {
            val d = withTimeout(20_000) { UserStore.load(uid, force = true) }
            name = d.name.ifBlank { emailName }
            bio = d.bio
            photo = d.photo
            originalNameLower = d.name.lowercase()
            loaded = true
        } catch (e: Exception) {
            val cached = UserStore.cache[uid]
            if (cached != null) {
                // Ada data tersimpan: tampilkan itu (jangan kosongkan),
                // tapi beri tahu bahwa ini mungkin bukan yang terbaru.
                name = cached.name.ifBlank { emailName }
                bio = cached.bio
                photo = cached.photo
                originalNameLower = cached.name.lowercase()
                loaded = true
                msg = "Gagal memuat profil terbaru; menampilkan data tersimpan."
            } else {
                loadError = "Gagal memuat profil. Periksa koneksi lalu coba lagi."
            }
        }
    }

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

    fun save() {
        if (busy || !loaded) return
        val trimmed = name.trim()
        if (trimmed.isBlank()) {
            msg = "Nama tidak boleh kosong."
            return
        }
        busy = true
        msg = null
        scope.launch {
            try {
                withTimeout(20_000) {
                    val nameLower = trimmed.lowercase()
                    val db = Firebase.firestore
                    // Nama tidak boleh mengambil nama pengguna lain:
                    // cek dokumen users (nameLower) dan reservasi
                    // usernames milik uid lain.
                    val clash = db.collection("users")
                        .whereEqualTo("nameLower", nameLower)
                        .limit(2)
                        .get().await()
                    if (clash.documents.any { it.id != uid }) {
                        throw IllegalStateException("NAME_TAKEN")
                    }
                    val uRef = db.collection("usernames").document(nameLower)
                    val uSnap = uRef.get().await()
                    val owner = uSnap.getString("uid")
                    if (uSnap.exists() && owner != null && owner != uid) {
                        throw IllegalStateException("NAME_TAKEN")
                    }
                    if (uSnap.exists() && owner == null &&
                        uSnap.getString("status") == "pending" &&
                        nameLower != originalNameLower
                    ) {
                        throw IllegalStateException("NAME_TAKEN")
                    }
                    // Klaim nama baru secara atomik bila belum milik
                    // siapa pun. Dokumen usernames lama TIDAK dihapus
                    // (aturan Firestore tidak diketahui; menghapus bisa
                    // gagal / membuka nama lama diambil orang lain).
                    // Kalau klaim ditolak aturan server, simpan profil
                    // tetap dilanjutkan karena cek bentrok di atas lolos.
                    try {
                        db.runTransaction { t ->
                            val snap = t.get(uRef)
                            val o = snap.getString("uid")
                            if (snap.exists() && o != null && o != uid) {
                                throw IllegalStateException("NAME_TAKEN")
                            }
                            if (!snap.exists() || o == uid) {
                                t.set(uRef, mapOf("uid" to uid, "name" to trimmed), SetOptions.merge())
                            }
                            null
                        }.await()
                    } catch (e: Exception) {
                        if (hasCode(e, "NAME_TAKEN")) throw e
                    }
                    UserStore.save(uid, UserDoc(trimmed, bio.trim(), photo))
                    runCatching {
                        Firebase.auth.currentUser?.updateProfile(
                            userProfileChangeRequest { displayName = trimmed }
                        )?.await()
                    }
                }
                onBack()
            } catch (e: Exception) {
                msg = when {
                    hasCode(e, "NAME_TAKEN") ->
                        "Nama \"$trimmed\" sudah dipakai pengguna lain. Pilih nama lain."
                    e is TimeoutCancellationException ->
                        "Gagal menyimpan: koneksi terlalu lambat. Coba lagi."
                    else -> "Gagal menyimpan. Periksa koneksi lalu coba lagi."
                }
            } finally {
                busy = false
            }
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 140.dp),
    ) {
        TopBar("Edit profil", onBack)
        if (!loaded && loadError == null) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                CircularProgressIndicator(Modifier.size(22.dp), color = Gabsy.Accent, strokeWidth = 2.dp)
                Text("  Memuat profil...", color = Gabsy.Mute, fontSize = 14.sp)
            }
        }
        if (!loaded && loadError != null) {
            Text(
                loadError!!,
                color = errorColor(),
                fontSize = 14.sp,
                lineHeight = 20.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(errorColor().copy(alpha = .10f))
                    .padding(horizontal = 14.dp, vertical = 11.dp),
            )
            OutlinedButton(
                onClick = { retryTick++ },
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth().height(50.dp).padding(top = 12.dp),
            ) { Text("Coba lagi", fontWeight = FontWeight.Bold) }
            Spacer(Modifier.height(16.dp))
        }
        Column(
            Modifier
                .fillMaxWidth()
                .glassPanel(RoundedCornerShape(30.dp), alpha = .92f, shadow = 6.dp)
                .padding(vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Box(
                Modifier
                    .size(116.dp)
                    .border(3.dp, Gabsy.Aurora, CircleShape)
                    .padding(4.dp)
                    .clip(CircleShape)
                    .background(Gabsy.AuroraDiagonal)
                    .clickable(enabled = loaded && !busy) { pick() },
                contentAlignment = Alignment.Center,
            ) {
                if (bmp != null) {
                    Image(bmp, null, Modifier.fillMaxSize().clip(CircleShape), contentScale = ContentScale.Crop)
                } else {
                    Text(
                        name.take(1).uppercase().ifBlank { "?" },
                        color = Gabsy.OnAurora,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 42.sp,
                    )
                }
            }
            TextButton(onClick = { pick() }, enabled = loaded && !busy) {
                Text(if (busy) "Memproses..." else "Ganti foto")
            }
        }
        Spacer(Modifier.height(18.dp))
        OutlinedTextField(
            value = name,
            onValueChange = { if (it.length <= 30) name = it },
            label = { Text("Nama") },
            singleLine = true,
            enabled = loaded && !busy,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Gabsy.Panel.copy(alpha = .94f),
                unfocusedContainerColor = Gabsy.Panel.copy(alpha = .88f),
                focusedBorderColor = Gabsy.Accent,
                unfocusedBorderColor = Gabsy.Edge,
                cursorColor = Gabsy.Accent2,
            ),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = bio,
            onValueChange = { if (it.length <= 150) bio = it },
            label = { Text("Bio") },
            enabled = loaded && !busy,
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Gabsy.Panel.copy(alpha = .94f),
                unfocusedContainerColor = Gabsy.Panel.copy(alpha = .88f),
                focusedBorderColor = Gabsy.Accent,
                unfocusedBorderColor = Gabsy.Edge,
                cursorColor = Gabsy.Accent2,
            ),
            modifier = Modifier.fillMaxWidth().height(120.dp),
        )
        msg?.let {
            Text(
                it,
                color = errorColor(),
                fontSize = 13.sp,
                lineHeight = 19.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(15.dp))
                    .background(errorColor().copy(alpha = .10f))
                    .padding(horizontal = 13.dp, vertical = 10.dp),
            )
        }
        Spacer(Modifier.height(16.dp))
        Button(
            onClick = { save() },
            enabled = loaded && !busy && name.isNotBlank(),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) {
            Text(
                when {
                    busy -> "Tunggu..."
                    !loaded -> "Memuat profil..."
                    else -> "Simpan"
                }
            )
        }
    }
}
