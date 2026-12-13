package id.kilau.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.firestore
import kotlinx.coroutines.tasks.await

// Apakah aku sudah menyukai postingan ini? (mengikuti dokumen suka secara realtime)
@Composable
fun rememberLiked(postId: String): State<Boolean> {
    val uid = Firebase.auth.currentUser?.uid ?: ""
    val st = remember(postId) { mutableStateOf(false) }
    DisposableEffect(postId, uid) {
        if (uid.isEmpty()) {
            onDispose { }
        } else {
            val reg = Firebase.firestore.collection("posts").document(postId)
                .collection("likes").document(uid)
                .addSnapshotListener { snap, _ -> st.value = snap?.exists() == true }
            onDispose { reg.remove() }
        }
    }
    return st
}

// Suka atau batal suka: dokumen suka dan jumlah suka berubah bersamaan.
suspend fun setLiked(postId: String, like: Boolean) {
    val uid = Firebase.auth.currentUser?.uid ?: return
    val db = Firebase.firestore
    val postRef = db.collection("posts").document(postId)
    val likeRef = postRef.collection("likes").document(uid)
    val batch = db.batch()
    if (like) {
        batch.set(likeRef, mapOf("at" to FieldValue.serverTimestamp()))
        batch.update(postRef, "likeCount", FieldValue.increment(1))
    } else {
        batch.delete(likeRef)
        batch.update(postRef, "likeCount", FieldValue.increment(-1))
    }
    batch.commit().await()
}
