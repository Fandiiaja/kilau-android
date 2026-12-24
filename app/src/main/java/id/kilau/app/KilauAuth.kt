package id.kilau.app

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.tasks.await

@Composable
fun AuthGate() {
    val auth = remember { Firebase.auth }
    var user by remember { mutableStateOf(auth.currentUser) }
    // Status terverifikasi hasil reload() tidak memicu AuthStateListener,
    // dan objek FirebaseUser-nya sama sehingga state tidak berubah.
    // Bendera ini yang memindahkan layar setelah periksa berhasil.
    var verifiedOverride by remember { mutableStateOf(false) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener {
            if (it.currentUser?.uid != user?.uid) verifiedOverride = false
            user = it.currentUser
        }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    val current = user
    // Lewati verifikasi hanya untuk sesi ini: pengguna tidak terkunci
    // di luar aplikasi bila email verifikasi terlambat/tidak sampai,
    // dan layar verifikasi tampil lagi pada pembukaan aplikasi berikutnya.
    var skipVerify by remember(current?.uid) { mutableStateOf(false) }
    KilauTheme {
        Box(Modifier.fillMaxSize()) {
            when {
                current == null -> AuthScreen()
                // Akun baru wajib verifikasi email: memastikan email yang
                // didaftarkan benar-benar milik pengguna, jadi tautan lupa
                // kata sandi nanti sampai ke kotak masuk yang benar.
                !current.isEmailVerified && !verifiedOverride && !skipVerify -> VerifyEmailScreen(
                    email = current.email.orEmpty(),
                    onVerified = { verifiedOverride = true },
                    onSkip = { skipVerify = true },
                )
                else -> KilauApp()
            }
            // Dialog OTA harus tetap bisa muncul di layar login/verifikasi,
            // bukan hanya setelah masuk aplikasi. Kalau tidak, pengguna yang
            // terkunci di verifikasi tidak bisa menerima perbaikan lewat OTA.
            UpdateHost()
        }
    }
}

@Composable
private fun authFieldColors() = OutlinedTextFieldDefaults.colors(
    focusedContainerColor = Gabsy.Panel.copy(alpha = .96f),
    unfocusedContainerColor = Gabsy.Panel.copy(alpha = .82f),
    focusedBorderColor = Gabsy.Ink,
    unfocusedBorderColor = Gabsy.Edge,
    cursorColor = Gabsy.Ink,
    focusedLabelColor = Gabsy.Ink,
    unfocusedLabelColor = Gabsy.Mute,
    focusedLeadingIconColor = Gabsy.Ink,
    unfocusedLeadingIconColor = Gabsy.Mute,
)

// Layar verifikasi email: tautan dikirim Firebase saat akun dibuat.
// Pengguna klik tautan di email, kembali ke aplikasi, lalu ketuk
// "Sudah verifikasi, periksa lagi" (status dimuat ulang dari server).
@Composable
fun VerifyEmailScreen(email: String, onVerified: () -> Unit, onSkip: () -> Unit) {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = Gabsy.Bg) {
            val scope = rememberCoroutineScope()
            val ctx = LocalContext.current
            var busy by remember { mutableStateOf(false) }
            var resendBusy by remember { mutableStateOf(false) }
            var cooldown by remember { mutableStateOf(0) }
            var error by remember { mutableStateOf<String?>(null) }
            var info by remember { mutableStateOf<String?>(null) }

            LaunchedEffect(cooldown) {
                if (cooldown > 0) {
                    delay(1000)
                    cooldown--
                }
            }

            fun checkVerified() {
                if (busy) return
                busy = true
                error = null
                info = null
                scope.launch {
                    try {
                        val current = Firebase.auth.currentUser
                        current?.reload()?.await()
                        if (Firebase.auth.currentUser?.isEmailVerified == true) {
                            onVerified()
                        } else {
                            info = "Email belum terverifikasi. Buka tautan verifikasi " +
                                "di kotak masuk (cek juga folder spam), lalu periksa lagi."
                        }
                    } catch (e: Exception) {
                        error = friendlyAuthError(e)
                    } finally {
                        busy = false
                    }
                }
            }

            fun resend() {
                if (resendBusy || cooldown > 0) return
                resendBusy = true
                error = null
                info = null
                scope.launch {
                    try {
                        Firebase.auth.currentUser?.sendEmailVerification()?.await()
                        info = "Email verifikasi dikirim ulang ke $email. " +
                            "Cek kotak masuk dan folder spam."
                        cooldown = 60
                    } catch (e: Exception) {
                        error = friendlyAuthError(e)
                        if (e is FirebaseAuthException &&
                            e.errorCode == "ERROR_TOO_MANY_REQUESTS"
                        ) {
                            cooldown = 60
                        }
                    } finally {
                        resendBusy = false
                    }
                }
            }

            // Kirim otomatis sekali saat layar verifikasi dibuka, termasuk
            // untuk akun lama yang dibuat sebelum fitur verifikasi ada.
            // Dicatat per email supaya tidak spam tiap layar dibuka ulang.
            LaunchedEffect(email) {
                val prefs = ctx.getSharedPreferences("kilau_verify", android.content.Context.MODE_PRIVATE)
                val key = "sent_" + email.lowercase()
                val last = prefs.getLong(key, 0L)
                val now = System.currentTimeMillis()
                if (email.isNotBlank() && now - last > 60_000L) {
                    prefs.edit().putLong(key, now).apply()
                    resend()
                } else if (email.isNotBlank()) {
                    val remain = ((60_000L - (now - last)) / 1000L).toInt().coerceAtLeast(0)
                    if (remain > 0) cooldown = remain
                }
            }

            BoxWithConstraints(
                Modifier.fillMaxSize().background(Gabsy.PageBrush).systemBarsPadding().imePadding(),
            ) {
                val viewportH = maxHeight
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = viewportH - 44.dp)
                            .glassPanel(RoundedCornerShape(34.dp), alpha = .94f, shadow = 10.dp)
                            .padding(horizontal = 26.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Box(
                            Modifier
                                .size(76.dp)
                                .clip(CircleShape)
                                .background(Gabsy.AuroraDiagonal),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.Filled.Email,
                                contentDescription = null,
                                tint = Gabsy.OnAurora,
                                modifier = Modifier.size(34.dp),
                            )
                        }
                        Text(
                            "Verifikasi email kamu",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 25.sp,
                            lineHeight = 30.sp,
                            modifier = Modifier.padding(top = 20.dp),
                        )
                        Text(
                            "Kami mengirim tautan verifikasi ke",
                            color = Gabsy.Mute,
                            fontSize = 14.sp,
                            modifier = Modifier.padding(top = 10.dp),
                        )
                        Text(
                            email.ifBlank { "email akunmu" },
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 15.sp,
                            modifier = Modifier.padding(top = 3.dp),
                        )
                        Text(
                            "Buka email dari noreply@kilau-fc08f.firebaseapp.com, ketuk tautan " +
                                "verifikasinya, lalu kembali ke sini. Kalau tidak terlihat, cek " +
                                "folder Spam/Promosi dan cari kata \"verifikasi\".",
                            color = Gabsy.Mute,
                            fontSize = 13.sp,
                            lineHeight = 20.sp,
                            modifier = Modifier.padding(top = 12.dp),
                        )

                        error?.let {
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                            )
                        }
                        info?.let {
                            Text(
                                it,
                                color = Gabsy.Ink,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 16.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(Gabsy.Raised.copy(alpha = .72f))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                            )
                        }

                        Spacer(Modifier.height(22.dp))
                        Button(
                            onClick = { checkVerified() },
                            enabled = !busy && !resendBusy,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Gabsy.Bg,
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Text(
                                    "Sudah verifikasi, periksa lagi",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { resend() },
                            enabled = !busy && !resendBusy && cooldown == 0,
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().height(52.dp).padding(top = 10.dp),
                        ) {
                            Text(
                                when {
                                    resendBusy -> "Mengirim ulang..."
                                    cooldown > 0 -> "Kirim ulang dalam $cooldown detik"
                                    else -> "Kirim ulang email verifikasi"
                                },
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        TextButton(
                            onClick = onSkip,
                            enabled = !busy && !resendBusy,
                            modifier = Modifier.padding(top = 10.dp),
                        ) {
                            Text(
                                "Masuk dulu, verifikasi nanti",
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Text(
                            "Kamu akan diingatkan lagi lain kali. Verifikasi tetap " +
                                "disarankan supaya lupa kata sandi aman.",
                            color = Gabsy.Mute,
                            fontSize = 11.sp,
                            lineHeight = 16.sp,
                            modifier = Modifier.padding(horizontal = 8.dp),
                        )
                        TextButton(
                            onClick = {
                                MusicState.stopAll()
                                Firebase.auth.signOut()
                            },
                            enabled = !busy && !resendBusy,
                            modifier = Modifier.padding(top = 4.dp),
                        ) {
                            Text("Keluar / pakai akun lain")
                        }
                    }
                }
            }
        }
    }
}

// Pesan error ramah bahasa Indonesia untuk auth + Firestore.
// Dipakai halaman login dan pengaturan (ubah kata sandi), supaya
// pesan mentah bahasa Inggris dari Firebase tidak tampil ke pengguna.
fun friendlyAuthError(e: Exception): String = when {
    e is FirebaseNetworkException ->
        "Tidak ada koneksi internet. Periksa jaringan lalu coba lagi."
    e is FirebaseAuthException -> when (e.errorCode) {
        "ERROR_INVALID_EMAIL" -> "Format email tidak valid."
        "ERROR_WEAK_PASSWORD" -> "Kata sandi terlalu lemah, minimal 6 karakter."
        "ERROR_EMAIL_ALREADY_IN_USE" -> "Email ini sudah terdaftar. Coba masuk."
        "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND" ->
            "Email atau kata sandi salah."
        "ERROR_OPERATION_NOT_ALLOWED" -> "Login Email/Password belum diaktifkan di Firebase."
        "ERROR_TOO_MANY_REQUESTS" -> "Terlalu banyak percobaan. Tunggu sebentar lalu coba lagi."
        "ERROR_USER_DISABLED" -> "Akun ini dinonaktifkan. Hubungi pengelola aplikasi."
        "ERROR_NETWORK_REQUEST_FAILED" ->
            "Tidak ada koneksi internet. Periksa jaringan lalu coba lagi."
        else -> "Gagal (${e.errorCode}). Coba lagi sebentar lagi."
    }
    e is FirebaseFirestoreException -> when (e.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED ->
            "Akses ditolak server. Coba lagi sebentar lagi."
        FirebaseFirestoreException.Code.UNAVAILABLE,
        FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
            "Server sedang tidak terjangkau. Periksa koneksi lalu coba lagi."
        FirebaseFirestoreException.Code.ALREADY_EXISTS ->
            "Data sudah ada. Muat ulang lalu coba lagi."
        else -> "Gagal menghubungi server. Coba lagi sebentar lagi."
    }
    hasCode(e, "USERNAME_TAKEN") -> "Username sudah dipakai. Pilih yang lain."
    hasCode(e, "USERNAME_STOLEN") -> "Username baru saja diambil pengguna lain."
    else -> "Terjadi kesalahan. Coba lagi sebentar lagi."
}

// Exception dari transaction Firestore bisa membungkus penyebab aslinya;
// cari kode penanda (USERNAME_TAKEN dll) di seluruh rantai cause.
fun hasCode(e: Throwable, code: String): Boolean =
    generateSequence(e) { it.cause }.any { it.message?.contains(code) == true }

// Aturan username gaya Instagram: 2-30 karakter, huruf/angka/titik/underscore.
// Angka tidak wajib — boleh cuma huruf. Titik tidak boleh di awal/akhir/ganda.
private const val USERNAME_RULE =
    "2-30 karakter: huruf, angka, titik, atau _ — angka tidak wajib."
private fun unameOk(s: String): Boolean =
    s.length in 2..30 &&
        s.all { it.isLetterOrDigit() || it == '.' || it == '_' } &&
        !s.startsWith(".") && !s.endsWith(".") && !s.contains("..")
private val emailRe = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+$")

@Composable
fun AuthScreen() {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = Gabsy.Bg) {
            val scope = rememberCoroutineScope()
            var register by remember { mutableStateOf(false) }
            var uname by remember { mutableStateOf("") }
            var email by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            var showPass by remember { mutableStateOf(false) }
            var busy by remember { mutableStateOf(false) }
            var resetBusy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            var info by remember { mutableStateOf<String?>(null) }

            fun submit() {
                if (busy || resetBusy) return
                val mail = email.trim()
                val name = uname.trim()
                when {
                    register && !unameOk(name) -> { error = USERNAME_RULE; return }
                    !emailRe.matches(mail) -> {
                        error = "Format email tidak valid — contoh: nama@contoh.com"; return
                    }
                    pass.length < 6 -> { error = "Kata sandi minimal 6 karakter."; return }
                }
                busy = true
                error = null
                info = null
                scope.launch {
                    var reservedRef: DocumentReference? = null
                    var accountCreated = false
                    try {
                        val a = Firebase.auth
                        if (register) {
                            val unameLower = name.lowercase()
                            val db = Firebase.firestore
                            val uRef = db.collection("usernames").document(unameLower)
                            // 1) Reserve username SECARA ATOMIK sebelum akun dibuat:
                            //    dokumen usernames/{username} tidak boleh ada, dan
                            //    tidak boleh bentrok dengan nama user lama.
                            val clash = db.collection("users")
                                .whereEqualTo("nameLower", unameLower)
                                .limit(1)
                                .get().await()
                            if (!clash.isEmpty) {
                                error = "Username \"$name\" sudah dipakai. Pilih yang lain."
                                return@launch
                            }
                            try {
                                db.runTransaction { t ->
                                    val snap = t.get(uRef)
                                    if (snap.exists()) throw IllegalStateException("USERNAME_TAKEN")
                                    t.set(uRef, mapOf("status" to "pending"))
                                    null
                                }.await()
                            } catch (e: Exception) {
                                // Bedakan username benar-benar terpakai vs
                                // gagal jaringan/izin — dulu semuanya
                                // dilaporkan "sudah dipakai".
                                error = if (hasCode(e, "USERNAME_TAKEN")) {
                                    "Username \"$name\" sudah dipakai. Pilih yang lain."
                                } else {
                                    friendlyAuthError(e)
                                }
                                return@launch
                            }
                            reservedRef = uRef
                            // 2) Buat akun + lengkapi profil dalam
                            //    NonCancellable: begitu akun jadi, AuthGate
                            //    langsung mengganti layar ini dengan KilauApp
                            //    dan scope layar ini bisa ter-cancel di tengah
                            //    jalan — dulu profil bisa setengah jadi
                            //    (displayName/dokumen users belum tertulis).
                            withContext(NonCancellable) {
                                a.createUserWithEmailAndPassword(mail, pass).await()
                                accountCreated = true
                                // Tautan verifikasi dikirim otomatis oleh
                                // layar verifikasi yang tampil setelah ini,
                                // supaya tidak terkirim dobel.
                                val uid = a.currentUser?.uid.orEmpty()
                                runCatching {
                                    a.currentUser?.updateProfile(
                                        userProfileChangeRequest { displayName = name }
                                    )?.await()
                                }
                                try {
                                    // 3) Lengkapi reserve (tandai uid) + buat profil.
                                    db.runTransaction { t ->
                                        val snap = t.get(uRef)
                                        if (!snap.exists() || snap.getString("uid") != null) {
                                            throw IllegalStateException("USERNAME_STOLEN")
                                        }
                                        t.set(uRef, mapOf("uid" to uid, "name" to name))
                                        t.set(
                                            db.collection("users").document(uid),
                                            mapOf(
                                                "displayName" to name,
                                                "bio" to "",
                                                "photo" to "",
                                                "nameLower" to unameLower,
                                            ),
                                        )
                                        null
                                    }.await()
                                } catch (e: Exception) {
                                    // Jangan tinggalkan profil setengah jadi:
                                    // buat dokumen users langsung. Dokumen
                                    // usernames tidak ditimpa kalau ternyata
                                    // sudah milik orang lain.
                                    if (uid.isNotEmpty()) {
                                        runCatching {
                                            db.collection("users").document(uid).set(
                                                mapOf(
                                                    "displayName" to name,
                                                    "bio" to "",
                                                    "photo" to "",
                                                    "nameLower" to unameLower,
                                                ),
                                                SetOptions.merge(),
                                            ).await()
                                        }
                                    }
                                }
                            }
                        } else {
                            a.signInWithEmailAndPassword(mail, pass).await()
                        }
                    } catch (e: Exception) {
                        // Akun gagal dibuat setelah username ter-reserve:
                        // bersihkan reservasi "pending" supaya username
                        // tidak terkunci selamanya dan bisa dipakai lagi.
                        val ref = reservedRef
                        if (ref != null && !accountCreated) {
                            withContext(NonCancellable) {
                                runCatching {
                                    Firebase.firestore.runTransaction { t ->
                                        val snap = t.get(ref)
                                        if (snap.exists() &&
                                            snap.getString("status") == "pending" &&
                                            snap.getString("uid") == null
                                        ) {
                                            t.delete(ref)
                                        }
                                        null
                                    }.await()
                                }
                            }
                        }
                        error = friendlyAuthError(e)
                    } finally {
                        busy = false
                    }
                }
            }

            fun forgotPassword() {
                if (busy || resetBusy) return
                val mail = email.trim()
                if (!emailRe.matches(mail)) {
                    error = "Isi email yang valid dulu, lalu ketuk Lupa kata sandi."
                    info = null
                    return
                }
                resetBusy = true
                error = null
                info = null
                scope.launch {
                    try {
                        Firebase.auth.sendPasswordResetEmail(mail).await()
                        info = "Tautan atur ulang kata sandi dikirim ke $mail. " +
                            "Cek kotak masuk dan folder spam."
                    } catch (e: Exception) {
                        // Jangan bocorkan apakah email terdaftar atau tidak.
                        if (e is FirebaseAuthException && e.errorCode == "ERROR_USER_NOT_FOUND") {
                            info = "Kalau email itu terdaftar, tautan atur ulang kata sandi " +
                                "akan dikirim. Cek kotak masuk dan folder spam."
                        } else {
                            error = friendlyAuthError(e)
                        }
                    } finally {
                        resetBusy = false
                    }
                }
            }

            // Kolom bisa di-scroll: di layar kecil / keyboard terbuka,
            // tombol Masuk dan tautan daftar tidak lagi kepotong.
            // heightIn(min = tinggi layar) menjaga isi tetap di tengah
            // saat muat, dan bisa digeser saat tidak muat.
            BoxWithConstraints(
                Modifier.fillMaxSize().background(Gabsy.PageBrush).systemBarsPadding().imePadding(),
            ) {
                val viewportH = maxHeight
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 22.dp, vertical = 22.dp),
                ) {
                    Column(
                        Modifier.fillMaxWidth().heightIn(min = viewportH - 44.dp).glassPanel(RoundedCornerShape(34.dp), alpha = .92f, shadow = 10.dp).padding(horizontal = 26.dp, vertical = 30.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        // Logo
                        Box(
                            Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(22.dp))
                                .background(Gabsy.AuroraDiagonal),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("g", color = Gabsy.OnAurora, fontWeight = FontWeight.Black, fontSize = 38.sp)
                        }
                        Text(
                            "gabsy",
                            fontWeight = FontWeight.ExtraBold, fontSize = 34.sp, letterSpacing = (-1).sp,
                            modifier = Modifier.padding(top = 14.dp),
                        )
                        Text(
                            if (register) {
                                "Buat akun, verifikasi email, lalu mulai"
                            } else {
                                "Selamat datang kembali"
                            },
                            color = Gabsy.Mute, fontSize = 14.sp,
                            modifier = Modifier.padding(top = 4.dp, bottom = 24.dp),
                        )

                        // Toggle Masuk / Daftar berbentuk pill glass.
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(50))
                                .background(Gabsy.Raised.copy(alpha = .66f))
                                .border(1.dp, Gabsy.Edge, RoundedCornerShape(50))
                                .padding(4.dp),
                        ) {
                            listOf(false to "Masuk", true to "Daftar").forEach { (isRegister, label) ->
                                val selected = register == isRegister
                                Box(
                                    Modifier
                                        .weight(1f)
                                        .height(44.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            if (selected) Gabsy.AuroraDiagonal
                                            else Brush.linearGradient(
                                                listOf(
                                                    androidx.compose.ui.graphics.Color.Transparent,
                                                    androidx.compose.ui.graphics.Color.Transparent,
                                                ),
                                            ),
                                        ),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    TextButton(
                                        onClick = {
                                            register = isRegister
                                            error = null
                                            info = null
                                        },
                                        enabled = !busy && !resetBusy,
                                        modifier = Modifier.fillMaxWidth().height(44.dp),
                                    ) {
                                        Text(
                                            label,
                                            color = if (selected) Gabsy.OnAurora else Gabsy.Mute,
                                            fontWeight = FontWeight.ExtraBold,
                                            fontSize = 14.sp,
                                        )
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(20.dp))

                        if (register) {
                            OutlinedTextField(
                                value = uname, onValueChange = { uname = it; error = null },
                                label = { Text("Username") }, singleLine = true,
                                leadingIcon = {
                                    Icon(Icons.Filled.Person, contentDescription = null, modifier = Modifier.size(20.dp))
                                },
                                colors = authFieldColors(),
                                shape = RoundedCornerShape(18.dp),
                                supportingText = { Text(USERNAME_RULE, fontSize = 11.sp) },
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Ascii,
                                    imeAction = ImeAction.Next,
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(12.dp))
                        }
                        OutlinedTextField(
                            value = email, onValueChange = { email = it; error = null },
                            label = { Text("Email") }, singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Filled.Email, contentDescription = null, modifier = Modifier.size(20.dp))
                            },
                            colors = authFieldColors(),
                            shape = RoundedCornerShape(18.dp),
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next,
                            ),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Spacer(Modifier.height(12.dp))
                        OutlinedTextField(
                            value = pass, onValueChange = { pass = it; error = null },
                            label = { Text("Kata sandi") }, singleLine = true,
                            leadingIcon = {
                                Icon(Icons.Filled.Lock, contentDescription = null, modifier = Modifier.size(20.dp))
                            },
                            colors = authFieldColors(),
                            shape = RoundedCornerShape(18.dp),
                            visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                            trailingIcon = {
                                IconButton(onClick = { showPass = !showPass }) {
                                    Icon(
                                        if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                        contentDescription = if (showPass) "Sembunyikan sandi" else "Lihat sandi",
                                    )
                                }
                            },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done,
                            ),
                            keyboardActions = KeyboardActions(onDone = { submit() }),
                            modifier = Modifier.fillMaxWidth(),
                        )
                        if (register) {
                            Text(
                                "Setelah daftar, tautan verifikasi dikirim ke emailmu. " +
                                    "Email terverifikasi membuat lupa kata sandi bisa dipakai dengan aman.",
                                color = Gabsy.Mute,
                                fontSize = 12.sp,
                                lineHeight = 18.sp,
                                modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
                            )
                        }
                        if (!register) {
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                            ) {
                                TextButton(
                                    onClick = { forgotPassword() },
                                    enabled = !busy && !resetBusy,
                                ) {
                                    Text(if (resetBusy) "Mengirim tautan..." else "Lupa kata sandi?")
                                }
                            }
                        }
                        error?.let {
                            Text(
                                it,
                                color = MaterialTheme.colorScheme.error,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                            )
                        }
                        info?.let {
                            Text(
                                it,
                                color = Gabsy.Accent,
                                fontSize = 13.sp,
                                lineHeight = 19.sp,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 10.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(Gabsy.Accent.copy(alpha = .11f))
                                    .padding(horizontal = 13.dp, vertical = 10.dp),
                            )
                        }

                        Spacer(Modifier.height(20.dp))
                        Button(
                            onClick = { submit() },
                            enabled = !busy && !resetBusy && email.isNotBlank() && pass.length >= 6 &&
                                (!register || unameOk(uname.trim())),
                            shape = RoundedCornerShape(18.dp),
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                        ) {
                            if (busy) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(22.dp),
                                    color = Gabsy.Bg, strokeWidth = 2.dp,
                                )
                            } else {
                                Text(
                                    if (register) "Buat akun & kirim verifikasi" else "Masuk",
                                    fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                        Spacer(Modifier.height(28.dp))
                        Text(
                            "Gabsy • musik & teman dalam satu tempat",
                            color = Gabsy.Mute.copy(alpha = .7f), fontSize = 12.sp,
                            modifier = Modifier.padding(bottom = 18.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun ProfileTab() {
    val user = Firebase.auth.currentUser
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(user?.email ?: "?", Gabsy.Accent, Modifier.size(84.dp))
        Text(
            user?.email ?: "", fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.padding(top = 14.dp),
        )
        OutlinedButton(
            onClick = { MusicState.stopAll(); Firebase.auth.signOut() },
            modifier = Modifier.padding(top = 20.dp),
        ) {
            Text("Keluar")
        }
    }
}
