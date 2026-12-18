package id.kilau.app

import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.FirebaseNetworkException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.auth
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

@Composable
fun AuthScreen() {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val scope = rememberCoroutineScope()
            var register by remember { mutableStateOf(false) }
            var email by remember { mutableStateOf("") }
            var pass by remember { mutableStateOf("") }
            var busy by remember { mutableStateOf(false) }
            var error by remember { mutableStateOf<String?>(null) }
            val soft = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f)

            Column(
                MModifier.fillMaxSize().systemBarsPadding().imePadding().padding(28.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "gabsy", fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
                    fontWeight = FontWeight.Bold, fontSize = 44.sp,
                )
                Text(
                    if (register) "Buat akun baru" else "Masuk untuk melihat feed",
                    modifier = Modifier.padding(top = 6.dp, bottom = 28.dp), color = soft,
                )
                OutlinedTextField(
                    value = email, onValueChange = { email = it; error = null },
                    label = { Text("Email") }, singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(12.dp))
                OutlinedTextField(
                    value = pass, onValueChange = { pass = it; error = null },
                    label = { Text("Kata sandi") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                error?.let {
                    Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
                }
                Spacer(Modifier.height(18.dp))
                Button(
                    onClick = {
                        busy = true
                        error = null
                        scope.launch {
                            try {
                                val a = Firebase.auth
                                if (register) a.createUserWithEmailAndPassword(email.trim(), pass).await()
                                else a.signInWithEmailAndPassword(email.trim(), pass).await()
                            } catch (e: Exception) {
                                error = friendly(e)
                            } finally {
                                busy = false
                            }
                        }
                    },
                    enabled = !busy && email.isNotBlank() && pass.length >= 6,
                    modifier = Modifier.fillMaxWidth().height(50.dp),
                ) {
                    Text(if (busy) "Tunggu..." else if (register) "Daftar" else "Masuk")
                }
                TextButton(onClick = { register = !register; error = null }) {
                    Text(if (register) "Sudah punya akun? Masuk" else "Belum punya akun? Daftar")
                }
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
