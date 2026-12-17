package id.kilau.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ThemeSettings.load(this)
        enableEdgeToEdge()
        handleLink(intent)
        setContent { AuthGate() }
    }

    override fun onResume() {
        super.onResume()
        UpdateState.tick++
        MusicState.appResumed()
    }

    override fun onPause() {
        super.onPause()
        MusicState.appPaused()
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
