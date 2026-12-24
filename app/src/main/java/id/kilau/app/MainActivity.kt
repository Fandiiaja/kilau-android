package id.kilau.app

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeSettings.load(this)
        MusicHistory.init(applicationContext)
        MusicState.initAudio(applicationContext)
        enableEdgeToEdge()
        handleLink(intent)
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7)
        }
        // Tombol back di level akhir aplikasi: turunkan aplikasi ke
        // background, jangan finish() — WebView pemutar dan foreground
        // service tetap hidup sehingga lagu lanjut muter.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { moveTaskToBack(true) }
        })
        setContent { AuthGate() }
    }

    override fun onResume() {
        super.onResume()
        UpdateState.tick++
        MusicState.appResumed()
    }

    override fun onPause() {
        super.onPause()
        // Tidak menjeda musik saat keluar aplikasi. onAppBackground
        // memastikan foreground service jalan (termasuk saat lagu masih
        // loading) agar lagu lanjut di background dengan notifikasi +
        // kontrol media. Dulu di sini hanya pState 1/3 yang dicek,
        // jadi keluar app tepat saat lagu loading bisa membuat service
        // tidak pernah menyala dan musik mati di background.
        MusicState.onAppBackground()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(i: Intent?) {
        val d = i?.data ?: return
        if (d.scheme == "gabsy" && d.host == "post") {
            DeepLink.postId = d.pathSegments.firstOrNull()
        }
    }
}
