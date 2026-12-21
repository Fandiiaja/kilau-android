package id.kilau.app

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.gms.tasks.Tasks
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
import com.google.firebase.auth.userProfileChangeRequest
import com.google.firebase.firestore.Firebase
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

@Composable
fun AuthGate() {
    val auth = remember { Firebase.auth }
    var user by remember { mutableStateOf(auth.currentUser) }
    DisposableEffect(auth) {
        val listener = FirebaseAuth.AuthStateListener { user = it.currentUser }
        auth.addAuthStateListener(listener)
        onDispose { auth.removeAuthStateListener(listener) }
    }
    if (user == null) AuthScreen() else KilauApp()
}

private fun friendly(e: Exception): String = when {
    e is FirebaseNetworkException -> "Tidak ada koneksi internet."
    e is FirebaseAuthException -> when (e.errorCode) {
        "ERROR_INVALID_EMAIL" -> "Format email tidak valid."
        "ERROR_WEAK_PASSWORD" -> "Kata sandi terlalu lemah, minimal 6 karakter."
        "ERROR_EMAIL_ALREADY_IN_USE" -> "Email ini sudah terdaftar. Coba masuk."
        "ERROR_INVALID_CREDENTIAL", "ERROR_WRONG_PASSWORD", "ERROR_USER_NOT_FOUND" ->
            "Email atau kata sandi salah."
        "ERROR_OPERATION_NOT_ALLOWED" -> "Login Email/Password belum diaktifkan di Firebase."
        else -> "Gagal (${e.errorCode})."
    }
    else -> "Gagal: ${e.message}"
}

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
            var error by remember { mutableStateOf<String?>(null) }

            Column(
                Modifier
                    .fillMaxSize()
                    .systemBarsPadding()
                    .imePadding()
                    .padding(horizontal = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Spacer(Modifier.weight(1f))

                // Logo
                Box(
                    Modifier
                        .size(72.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(Brush.linearGradient(listOf(Color(0xFFFF9A62), Color(0xFFFF5E5B)))),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("G", color = Color.White, fontWeight = FontWeight.Black, fontSize = 38.sp)
                }
                Text(
                    "gabsy",
                    fontWeight = FontWeight.ExtraBold, fontSize = 34.sp,
                    modifier = Modifier.padding(top = 16.dp),
                )
                Text(
                    if (register) "Buat akun untuk lanjut" else "Masuk untuk lihat feed temanmu",
                    color = Gabsy.Mute, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 4.dp, bottom = 30.dp),
                )

                if (register) {
                    OutlinedTextField(
                        value = uname, onValueChange = { uname = it; error = null },
                        label = { Text("Username") }, singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        supportingText = { Text(USERNAME_RULE, fontSize = 11.sp) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(Modifier.height(12.dp))
                }
                OutlinedTextField(
                    value = email, onValueChange = { email = it; error = null },
                    label = { Text("Email") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it; error = null },
                    label = { Text("Kata sandi") }, singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    visualTransformation = if (showPass) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPass = !showPass }) {
                            Icon(
                                if (showPass) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                                contentDescription = if (showPass) "Sembunyikan sandi" else "Lihat sandi",
                            )
                        }
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(
                        it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                }

                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                val a = Firebase.auth
                                val mail = email.trim()
                                if (register) {
                                    val unameLower = uname.lowercase()
                                    when {
                                        !unameOk(uname) -> error = USERNAME_RULE
                                        !emailRe.matches(mail) -> error =
                                            "Format email tidak valid — contoh: nama@contoh.com"
                                        else -> {
                                            val db = Firebase.firestore
                                            val uRef = db.collection("usernames").document(unameLower)
                                            // 1) Reserve username SECARA ATOMIK sebelum akun dibuat:
                                            //    dokumen usernames/{username} tidak boleh ada, dan
                                            //    tidak boleh bentrok dengan nama user lama.
                                            try {
                                                db.runTransaction { t ->
                                                    val snap = Tasks.await(t.get(uRef))
                                                    if (snap.exists()) throw IllegalStateException("USERNAME_TAKEN")
                                                    val clash = Tasks.await(
                                                        t.get(
                                                            db.collection("users")
                                                                .whereEqualTo("nameLower", unameLower)
                                                                .limit(1)
                                                        )
                                                    )
                                                    if (!clash.isEmpty) throw IllegalStateException("USERNAME_TAKEN")
                                                    t.set(uRef, mapOf("status" to "pending"))
                                                    null
                                                }.await()
                                            } catch (e: Exception) {
                                                error = "Username \"${uname}\" sudah dipakai. Pilih yang lain."
                                                return@launch
                                            }
                                            // 2) Username aman: buat akun + pasang displayName.
                                            a.createUserWithEmailAndPassword(mail, pass).await()
                                            a.currentUser?.updateProfile(
                                                userProfileChangeRequest { displayName = uname }
                                            )?.await()
                                            val uid = a.currentUser?.uid ?: ""
                                            // 3) Lengkapi reserve (tandai uid) + buat profil user.
                                            db.runTransaction { t ->
                                                val snap = Tasks.await(t.get(uRef))
                                                if (!snap.exists() || snap.getString("uid") != null) {
                                                    throw IllegalStateException("USERNAME_STOLEN")
                                                }
                                                t.set(uRef, mapOf("uid" to uid, "name" to uname))
                                                t.set(
                                                    db.collection("users").document(uid),
                                                    mapOf(
                                                        "displayName" to uname,
                                                        "bio" to "",
                                                        "photo" to "",
                                                        "nameLower" to unameLower,
                                                    ),
                                                )
                                                null
                                            }.await()
                                        }
                                    }
                                } else {
                                    if (!emailRe.matches(mail)) error =
                                        "Format email tidak valid — contoh: nama@contoh.com"
                                    else a.signInWithEmailAndPassword(mail, pass).await()
                                }
                            } catch (e: Exception) {
                                error = friendly(e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && email.isNotBlank() && pass.length >= 6 &&
                        (!register || unameOk(uname)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(22.dp),
                            color = Color.White, strokeWidth = 2.dp,
                        )
                    } else {
                        Text(
                            if (register) "Buat akun" else "Masuk",
                            fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                TextButton(onClick = { register = !register; error = null }, modifier = Modifier.padding(top = 8.dp)) {
                    Text(if (register) "Sudah punya akun? Masuk" else "Belum punya akun? Daftar")
                }

                Spacer(Modifier.weight(1.2f))
                Text(
                    "Gabsy • musik & teman dalam satu tempat",
                    color = Gabsy.Mute.copy(alpha = .7f), fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 18.dp),
                )
            }
        }
    }
}

@Composable
fun ProfileTab() {
    val user = Firebase.auth.currentUser
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Avatar(user?.email ?: "?", Color(0xFFFF9A62), Modifier.size(84.dp))
        Text(
            user?.email ?: "", fontWeight = FontWeight.Bold, fontSize = 16.sp,
            modifier = Modifier.padding(top = 14.dp),
        )
        OutlinedButton(onClick = { Firebase.auth.signOut() }, modifier = Modifier.padding(top = 20.dp)) {
            Text("Keluar")
        }
    }
}
