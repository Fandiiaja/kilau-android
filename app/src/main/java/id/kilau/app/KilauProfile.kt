package id.kilau.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

@Composable
private fun MenuButton(onClick: () -> Unit) {
    val ink = MaterialTheme.colorScheme.onBackground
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
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f))
    }
}

@Composable
private fun SettingRow(title: String, value: String) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface.copy(alpha = .6f))
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.onSurface.copy(alpha = .1f))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileScreen() {
    val user = Firebase.auth.currentUser
    val email = user?.email ?: ""
    val name = user?.displayName?.takeIf { it.isNotBlank() }
        ?: email.substringBefore("@").ifBlank { "pengguna" }
    var menu by remember { mutableStateOf(false) }
    val soft = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f)
    val line = MaterialTheme.colorScheme.onBackground.copy(alpha = .1f)

    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                name, fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
            )
            MenuButton { menu = true }
        }
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 140.dp),
        ) {
            Box(
                Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(listOf(Color(0xFFFF9A62), Color(0xFFB0348A)))),
                contentAlignment = Alignment.Center,
            ) {
                Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 38.sp)
            }
            Spacer(Modifier.height(18.dp))
            HorizontalDivider(color = line)
            Row(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
                Stat("0", "Suka", Modifier.weight(1f))
                Stat("0", "Pengikut", Modifier.weight(1f))
                Stat("0", "Mengikuti", Modifier.weight(1f))
            }
            HorizontalDivider(color = line)
            Text(name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, modifier = Modifier.padding(top = 16.dp))
            Text("Belum ada bio", fontSize = 14.sp, color = soft, modifier = Modifier.padding(top = 2.dp))
            Box(Modifier.fillMaxWidth().padding(top = 56.dp), contentAlignment = Alignment.Center) {
                Text("Belum ada postingan", color = soft)
            }
        }
    }

    if (menu) {
        ModalBottomSheet(onDismissRequest = { menu = false }, sheetState = rememberModalBottomSheetState()) {
            Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 28.dp)) {
                Text("Pengaturan", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Spacer(Modifier.height(12.dp))
                SettingRow("Akun", email)
                SettingRow("Tampilan", "Mengikuti pengaturan HP (terang atau gelap)")
                SettingRow("Versi", "0.1.0")
                Spacer(Modifier.height(16.dp))
                OutlinedButton(
                    onClick = {
                        menu = false
                        Firebase.auth.signOut()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Keluar", color = MaterialTheme.colorScheme.error)
                }
            }
        }
    }
}
