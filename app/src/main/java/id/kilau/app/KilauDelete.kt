package id.kilau.app

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await

suspend fun deletePost(postId: String) {
    val db = Firebase.firestore
    val ref = db.collection("posts").document(postId)
    val comments = ref.collection("comments").limit(400).get().await().documents
    if (comments.isNotEmpty()) {
        val b = db.batch()
        comments.forEach { b.delete(it.reference) }
        b.commit().await()
    }
    ref.delete().await()
}

@Composable
fun OwnerMenu(p: FeedPost) {
    val me = Firebase.auth.currentUser?.uid
    if (me != null && p.authorId == me) {
        val scope = rememberCoroutineScope()
        var open by remember(p.id) { mutableStateOf(false) }
        var busy by remember(p.id) { mutableStateOf(false) }
        Icon(
            KilauIcons.More, "Opsi postingan",
            Modifier.padding(start = 6.dp).size(28.dp).clickable { open = true },
            tint = Gabsy.Ink,
        )
        if (open) {
            AlertDialog(
                onDismissRequest = { if (!busy) open = false },
                title = { Text("Hapus postingan?") },
                text = { Text("Foto dan semua komentarnya akan dihapus permanen. Ini tidak bisa dibatalkan.") },
                confirmButton = {
                    TextButton(
                        enabled = !busy,
                        onClick = {
                            busy = true
                            scope.launch {
                                try {
                                    deletePost(p.id)
                                    if (DeepLink.postId == p.id) DeepLink.postId = null
                                } catch (e: Exception) {
                                    busy = false
                                    open = false
                                }
                            }
                        },
                    ) {
                        Text(if (busy) "Menghapus..." else "Hapus", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(enabled = !busy, onClick = { open = false }) { Text("Batal") }
                },
            )
        }
    }
}
