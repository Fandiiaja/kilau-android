package id.kilau.app

import androidx.compose.foundation.layout.imePadding
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.Firebase
import com.google.firebase.auth.auth

// ---------- Pengaturan tema (tersimpan di HP) ----------

object ThemeSettings {
    var mode by mutableStateOf("gelap")
        private set

    fun load(ctx: Context) {
        mode = ctx.getSharedPreferences("gabsy", Context.MODE_PRIVATE).getString("tema", "gelap") ?: "gelap"
    }

    fun set(ctx: Context, m: String) {
        mode = m
        ctx.getSharedPreferences("gabsy", Context.MODE_PRIVATE).edit().putString("tema", m).apply()
    }
}

// ---------- Warna (mengikuti tema) ----------

object Gabsy {
    var dark by mutableStateOf(true)
    val Bg: Color get() = if (dark) Color(0xFF0A0A0B) else Color(0xFFFAFAFA)
    val Panel: Color get() = if (dark) Color(0xFF161618) else Color(0xFFFFFFFF)
    val Raised: Color get() = if (dark) Color(0xFF2A2A2E) else Color(0xFFE9E9EE)
    val Line: Color get() = if (dark) Color(0xFF26262A) else Color(0xFFE3E3E8)
    val Edge: Color get() = if (dark) Color.White.copy(alpha = .10f) else Color.Black.copy(alpha = .08f)
    val Ink: Color get() = if (dark) Color(0xFFF5F5F7) else Color(0xFF111113)
    val Mute: Color get() = if (dark) Color(0xFF8E8E93) else Color(0xFF6C6C72)
    val Like = Color(0xFFFF3B5C)
}

@Composable
fun KilauTheme(content: @Composable () -> Unit) {
    val dark = when (ThemeSettings.mode) {
        "terang" -> false
        "sistem" -> isSystemInDarkTheme()
        else -> true
    }
    Gabsy.dark = dark
    val activity = LocalContext.current as? ComponentActivity
    SideEffect {
        val style = if (dark) {
            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        } else {
            SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        }
        activity?.enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
    }
    val scheme = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = Gabsy.Ink, onPrimary = Gabsy.Bg,
        secondary = Gabsy.Ink, onSecondary = Gabsy.Bg,
        background = Gabsy.Bg, onBackground = Gabsy.Ink,
        surface = Gabsy.Bg, onSurface = Gabsy.Ink,
        surfaceVariant = Gabsy.Panel, onSurfaceVariant = Gabsy.Mute,
        surfaceContainerLowest = Gabsy.Bg, surfaceContainerLow = Gabsy.Panel,
        surfaceContainer = Gabsy.Panel, surfaceContainerHigh = Gabsy.Panel,
        surfaceContainerHighest = Gabsy.Panel,
        outline = Gabsy.Mute, outlineVariant = Gabsy.Line,
        error = if (dark) Color(0xFFFF6B6B) else Color(0xFFD32F2F),
    )
    MaterialTheme(colorScheme = scheme, content = content)
}

// ---------- Ikon musik ----------

private val MusicIcon: ImageVector = ImageVector.Builder("music", 24.dp, 24.dp, 24f, 24f).apply {
    for (d in listOf(
        "M9 18V5l12-2v13",
        "M9 18a3 3 0 1 1-6 0a3 3 0 0 1 6 0z",
        "M21 16a3 3 0 1 1-6 0a3 3 0 0 1 6 0z",
    )) {
        addPath(
            addPathNodes(d),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 1.8f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
}.build()

// ---------- Data contoh stories ----------

data class Story(val name: String, val seen: Boolean = false)

val sampleStories = listOf(
    Story("Cerita kamu"), Story("rara.eats"), Story("bimo_trip"), Story("nadia"),
    Story("kopi.sore", true), Story("dimas", true), Story("tia.ar", true),
)

// ---------- Aplikasi utama ----------

private val tabNames = listOf("Beranda", "Musik", "Buat", "Chat", "Profil")
private val tabIcons = listOf(KilauIcons.Home, MusicIcon, KilauIcons.Add, KilauIcons.Comment)

// Tab aktif aplikasi — global supaya halaman (mis. Musik) bisa
// menutup dirinya sendiri dan kembali ke beranda.
object AppNav {
    var tab by mutableIntStateOf(0)
}

@Composable
fun KilauApp() {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
             Box(Modifier.fillMaxSize().imePadding()) {
                // Pemutar WebView hidup di luar tab supaya lagu tetap muter
                // saat pindah tab maupun saat aplikasi berjalan di background.
                PlayerBox(Modifier.size(1.dp))
                when (AppNav.tab) {
                    0 -> HomeScreen()
                    1 -> MusicScreen()
                    2 -> CreateFlow(onPosted = { AppNav.tab = 0 }, onClose = { AppNav.tab = 0 })
                    3 -> ChatListScreen()
                    else -> ProfileScreen()
                }
                             PeopleHost(); PostViewerHost()
                AnimatedVisibility(
                    visible = !imeShown() && !MusicState.nowPlayingOpen && AppNav.tab != 1,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    NavBar(AppNav.tab, { AppNav.tab = it; PeopleUi.closeAll() })
                }
CommentSheetHost(); ShareHost(); ChatHost(); UpdateHost()
            }
        }
    }
}

@Composable
private fun ComingSoon(title: String, text: String, icon: ImageVector) {
    Column(
        Modifier.fillMaxSize().padding(40.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, null, Modifier.size(44.dp), tint = Gabsy.Mute)
        Text(title, fontWeight = FontWeight.Bold, fontSize = 22.sp, modifier = Modifier.padding(top = 16.dp))
        Text(text, color = Gabsy.Mute, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
    }
}

// ---------- Panel & bar bawah ----------

private fun Modifier.panel(shape: Shape): Modifier {
    val shade = Color.Black.copy(alpha = if (Gabsy.dark) 1f else .3f)
    return this
        .shadow(20.dp, shape, clip = false, ambientColor = shade, spotColor = shade)
        .clip(shape)
        .background(Gabsy.Panel.copy(alpha = .94f))
        .border(1.dp, Gabsy.Edge, shape)
}

@Composable
fun NavBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp)
            .panel(RoundedCornerShape(50))
            .padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (i in 0..4) {
            val on = i == selected
            Box(
                Modifier
                    .size(width = 56.dp, height = 50.dp)
                    .clip(CircleShape)
                    .background(if (on && i != 2) Gabsy.Ink.copy(alpha = .12f) else Color.Transparent)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                when (i) {
                    2 -> Box(
                        Modifier.size(width = 46.dp, height = 36.dp).clip(RoundedCornerShape(12.dp)).background(Gabsy.Ink),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Add, tabNames[i], Modifier.size(22.dp), tint = Gabsy.Bg)
                    }
                    4 -> Box(
                        Modifier
                            .size(30.dp)
                            .border(if (on) 2.dp else 1.dp, if (on) Gabsy.Ink else Gabsy.Mute, CircleShape)
                            .padding(2.dp),
                    ) {
                        UserAvatar(
                            Firebase.auth.currentUser?.uid ?: "",
                            Firebase.auth.currentUser?.email ?: "?",
                            Modifier.fillMaxSize(),
                        )
                    }
                    else -> Icon(
                        tabIcons[i], tabNames[i], Modifier.size(26.dp),
                        tint = if (on) Gabsy.Ink else Gabsy.Mute,
                    )
                }
            }
        }
    }
}

// ---------- Beranda ----------

@Composable
fun HomeScreen() {
    val listState = rememberLazyListState()
    val hidden = remember { mutableStateOf(false) }
    val atTop by remember {
        derivedStateOf { listState.firstVisibleItemIndex == 0 && listState.firstVisibleItemScrollOffset < 8 }
    }
    val connection = remember {
        object : NestedScrollConnection {
            var acc = 0f
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                acc = if (dy * acc < 0f) dy else acc + dy
                if (acc < -40f) hidden.value = true else if (acc > 25f) hidden.value = false
                return Offset.Zero
            }
        }
    }
    Box(Modifier.fillMaxSize().nestedScroll(connection)) {
        Column(Modifier.fillMaxSize()) {
            Header()
            LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(bottom = 220.dp),
            ) {
                item { FeedSection() }
            }
        }
        AnimatedVisibility(
            visible = atTop || !hidden.value,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 92.dp),
            enter = slideInVertically(tween(650, easing = FastOutSlowInEasing)) { it } + fadeIn(tween(400)),
            exit = slideOutVertically(tween(500)) { it } + fadeOut(tween(300)),
        ) {
            StoriesStrip()
        }
    }
}

@Composable
fun Header() {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("gabsy", fontWeight = FontWeight.ExtraBold, fontSize = 26.sp, letterSpacing = (-1).sp)
        Spacer(Modifier.weight(1f))
        Icon(
            KilauIcons.Search, "Cari teman",
            Modifier.clickable { PeopleUi.find = true }.padding(8.dp).size(26.dp),
        )
        Spacer(Modifier.width(10.dp))
        Icon(KilauIcons.Heart, "Notifikasi", Modifier.size(26.dp))
    }
}
@Composable
fun Avatar(name: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Gabsy.Ink, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun StoriesStrip() {
    LazyRow(
        Modifier.padding(horizontal = 14.dp).panel(RoundedCornerShape(28.dp)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(sampleStories) { s ->
            val ring: Brush = if (s.seen) {
                SolidColor(Gabsy.Line)
            } else {
                Brush.sweepGradient(listOf(Gabsy.Ink, Gabsy.Mute, Gabsy.Ink))
            }
            Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).border(2.dp, ring, CircleShape).padding(5.dp)) {
                    Avatar(s.name, Gabsy.Raised, Modifier.fillMaxSize())
                }
                Text(
                    s.name, fontSize = 10.sp, color = Gabsy.Mute, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}
