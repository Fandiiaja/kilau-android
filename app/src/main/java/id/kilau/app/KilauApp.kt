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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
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

    // Identitas visual "Kilau Aurora": latar tinta keunguan, panel kaca,
    // dan aksen violet -> pink -> cyan. Warna dasar tetap tenang supaya
    // foto, cover lagu, dan teks yang jadi pusat perhatian.
    val Bg: Color get() = if (dark) Color(0xFF070711) else Color(0xFFF7F5FF)
    val Panel: Color get() = if (dark) Color(0xFF151522) else Color(0xFFFFFFFF)
    val Raised: Color get() = if (dark) Color(0xFF24243A) else Color(0xFFECE8FF)
    val Line: Color get() = if (dark) Color(0xFF2B2B42) else Color(0xFFE2DCF5)
    val Edge: Color get() = if (dark) Color.White.copy(alpha = .10f) else Color(0xFF7C3AED).copy(alpha = .12f)
    val Ink: Color get() = if (dark) Color(0xFFF7F5FF) else Color(0xFF171321)
    val Mute: Color get() = if (dark) Color(0xFFA7A3B8) else Color(0xFF6F6882)
    val Accent: Color get() = if (dark) Color(0xFF8B5CF6) else Color(0xFF7C3AED)
    val Accent2: Color get() = if (dark) Color(0xFFEC4899) else Color(0xFFDB2777)
    val Accent3: Color get() = if (dark) Color(0xFF22D3EE) else Color(0xFF0891B2)
    val Like = Color(0xFFFF3B5C)

    val Aurora: Brush
        get() = Brush.horizontalGradient(listOf(Accent, Accent2, Accent3))
    val AuroraDiagonal: Brush
        get() = Brush.linearGradient(listOf(Accent, Accent2, Accent3))
    val PageBrush: Brush
        get() = Brush.verticalGradient(
            if (dark) listOf(Color(0xFF100D24), Bg, Color(0xFF090914))
            else listOf(Color(0xFFEEE9FF), Bg, Color(0xFFFFF7FB)),
        )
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
        primary = Gabsy.Accent, onPrimary = Color.White,
        primaryContainer = Gabsy.Raised, onPrimaryContainer = Gabsy.Ink,
        secondary = Gabsy.Accent2, onSecondary = Color.White,
        secondaryContainer = Gabsy.Raised, onSecondaryContainer = Gabsy.Ink,
        tertiary = Gabsy.Accent3, onTertiary = Color.White,
        tertiaryContainer = Gabsy.Raised, onTertiaryContainer = Gabsy.Ink,
        background = Gabsy.Bg, onBackground = Gabsy.Ink,
        surface = Gabsy.Panel, onSurface = Gabsy.Ink,
        surfaceVariant = Gabsy.Raised, onSurfaceVariant = Gabsy.Mute,
        surfaceContainerLowest = Gabsy.Bg, surfaceContainerLow = Gabsy.Panel,
        surfaceContainer = Gabsy.Panel, surfaceContainerHigh = Gabsy.Raised,
        surfaceContainerHighest = Gabsy.Raised,
        outline = Gabsy.Mute, outlineVariant = Gabsy.Line,
        error = if (dark) Color(0xFFFF6B6B) else Color(0xFFD32F2F),
    )
    val typography = Typography(
        headlineLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 32.sp,
            lineHeight = 38.sp,
            letterSpacing = (-0.8).sp,
        ),
        headlineMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 26.sp,
            lineHeight = 32.sp,
            letterSpacing = (-0.5).sp,
        ),
        titleLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.Bold,
            fontSize = 20.sp,
            lineHeight = 26.sp,
        ),
        titleMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 16.sp,
            lineHeight = 22.sp,
        ),
        bodyLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 16.sp,
            lineHeight = 24.sp,
        ),
        bodyMedium = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
        labelLarge = TextStyle(
            fontFamily = FontFamily.SansSerif,
            fontWeight = FontWeight.SemiBold,
            fontSize = 14.sp,
            lineHeight = 20.sp,
        ),
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = typography,
        shapes = Shapes(
            extraSmall = RoundedCornerShape(10.dp),
            small = RoundedCornerShape(14.dp),
            medium = RoundedCornerShape(20.dp),
            large = RoundedCornerShape(26.dp),
            extraLarge = RoundedCornerShape(32.dp),
        ),
        content = content,
    )
}

// Latar halaman bersama: gradasi sangat lembut + dua pendaran aurora di
// sudut atas. Dekorasi ini statis dan tidak memakai blur, jadi tetap
// ringan di HP kelas menengah.
@Composable
fun AuroraBackground(content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(Gabsy.PageBrush)) {
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .offset(x = 90.dp, y = (-110).dp)
                .size(260.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Gabsy.Accent.copy(alpha = if (Gabsy.dark) .30f else .18f), Color.Transparent),
                    ),
                ),
        )
        Box(
            Modifier
                .align(Alignment.TopStart)
                .offset(x = (-110).dp, y = 120.dp)
                .size(240.dp)
                .clip(CircleShape)
                .background(
                    Brush.radialGradient(
                        listOf(Gabsy.Accent2.copy(alpha = if (Gabsy.dark) .18f else .12f), Color.Transparent),
                    ),
                ),
        )
        content()
    }
}

// Panel kaca bersama untuk kartu, bar, dan keadaan kosong di semua tab.
fun Modifier.glassPanel(
    shape: Shape = RoundedCornerShape(24.dp),
    alpha: Float = .92f,
    shadow: androidx.compose.ui.unit.Dp = 8.dp,
): Modifier = this
    .shadow(
        shadow,
        shape,
        clip = false,
        ambientColor = Color.Black.copy(alpha = if (Gabsy.dark) .55f else .16f),
        spotColor = Gabsy.Accent.copy(alpha = if (Gabsy.dark) .28f else .16f),
    )
    .clip(shape)
    .background(Gabsy.Panel.copy(alpha = alpha))
    .border(1.dp, Gabsy.Edge, shape)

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

@Composable
fun KilauApp() {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var tab by remember { mutableIntStateOf(0) }
             Box(Modifier.fillMaxSize().imePadding()) {
                // Pemutar YouTube (WebView 1dp) di-host DI ATAS semua tab:
                // pindah tab tidak lagi membongkar WebView-nya, jadi musik
                // tetap jalan saat pengguna ke Feed/Chat/Profil.
                PlayerBox(Modifier.size(1.dp))
                AuroraBackground {
                    when (tab) {
                        0 -> HomeScreen()
                        1 -> MusicScreen(onExit = { tab = 0 })
                        2 -> CreateFlow(onPosted = { tab = 0 }, onClose = { tab = 0 })
                        3 -> ChatListScreen()
                        else -> ProfileScreen()
                    }
                }
                             PeopleHost(); PostViewerHost()
                AnimatedVisibility(
                    visible = !imeShown() && !MusicState.nowPlayingOpen && tab != 1,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    enter = slideInVertically { it } + fadeIn(),
                    exit = slideOutVertically { it } + fadeOut(),
                ) {
                    NavBar(tab, { tab = it; PeopleUi.closeAll() })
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

private fun Modifier.panel(shape: Shape): Modifier = glassPanel(shape, alpha = .94f, shadow = 18.dp)

@Composable
fun NavBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 14.dp)
            .padding(bottom = 12.dp)
            .panel(RoundedCornerShape(30.dp))
            .padding(horizontal = 6.dp, vertical = 7.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        for (i in 0..4) {
            val on = i == selected
            Column(
                Modifier
                    .weight(1f)
                    .height(58.dp)
                    .clip(RoundedCornerShape(22.dp))
                    .background(
                        when {
                            i == 2 -> Color.Transparent
                            on -> Gabsy.Accent.copy(alpha = if (Gabsy.dark) .22f else .13f)
                            else -> Color.Transparent
                        },
                    )
                    .clickable { onSelect(i) }
                    .padding(vertical = 5.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                when (i) {
                    2 -> Box(
                        Modifier
                            .size(width = 44.dp, height = 32.dp)
                            .clip(RoundedCornerShape(13.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(KilauIcons.Add, tabNames[i], Modifier.size(22.dp), tint = Color.White)
                    }
                    4 -> Box(
                        Modifier
                            .size(30.dp)
                            .border(
                                if (on) 2.dp else 1.dp,
                                if (on) Gabsy.Aurora else SolidColor(Gabsy.Line),
                                CircleShape,
                            )
                            .padding(2.dp),
                    ) {
                        UserAvatar(
                            Firebase.auth.currentUser?.uid ?: "",
                            Firebase.auth.currentUser?.email ?: "?",
                            Modifier.fillMaxSize(),
                        )
                    }
                    else -> Icon(
                        tabIcons[i], tabNames[i], Modifier.size(25.dp),
                        tint = if (on) Gabsy.Accent else Gabsy.Mute,
                    )
                }
                Text(
                    tabNames[i],
                    fontSize = 9.sp,
                    lineHeight = 11.sp,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Medium,
                    color = if (on) Gabsy.Ink else Gabsy.Mute,
                    maxLines = 1,
                    modifier = Modifier.padding(top = 2.dp),
                )
            }
        }
    }
}

// ---------- Beranda ----------

@Composable
fun HomeScreen() {
    val listState = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        Header()
        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(bottom = 132.dp),
        ) {
            item(key = "stories") { StoriesStrip() }
            item(key = "feed-title") {
                Row(
                    Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .width(4.dp)
                            .height(30.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Gabsy.Aurora),
                    )
                    Column(Modifier.padding(start = 11.dp)) {
                        Text("Untuk kamu", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                        Text("Postingan terbaru dari temanmu", color = Gabsy.Mute, fontSize = 12.sp)
                    }
                }
            }
            item(key = "feed") { FeedSection() }
        }
    }
}

@Composable
private fun HeaderIconButton(
    icon: ImageVector,
    description: String,
    badge: Boolean = false,
    onClick: () -> Unit = {},
) {
    Box(
        Modifier
            .size(44.dp)
            .glassPanel(CircleShape, alpha = .88f, shadow = 5.dp)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, description, Modifier.size(23.dp), tint = Gabsy.Ink)
        if (badge) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 9.dp, end = 10.dp)
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(Gabsy.Accent2)
                    .border(1.5.dp, Gabsy.Panel, CircleShape),
            )
        }
    }
}

@Composable
fun Header() {
    Row(
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 18.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(42.dp)
                .clip(RoundedCornerShape(15.dp))
                .background(Gabsy.AuroraDiagonal),
            contentAlignment = Alignment.Center,
        ) {
            Text("g", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp)
        }
        Column(Modifier.padding(start = 11.dp).weight(1f)) {
            Text(
                "gabsy",
                fontWeight = FontWeight.ExtraBold,
                fontSize = 25.sp,
                lineHeight = 27.sp,
                letterSpacing = (-1).sp,
            )
            Text("kilau hari ini", color = Gabsy.Mute, fontSize = 11.sp, lineHeight = 13.sp)
        }
        HeaderIconButton(KilauIcons.Search, "Cari teman") { PeopleUi.find = true }
        Spacer(Modifier.width(9.dp))
        HeaderIconButton(KilauIcons.Heart, "Notifikasi", badge = true)
    }
}

@Composable
fun Avatar(name: String, color: Color, modifier: Modifier = Modifier) {
    // Avatar tanpa foto memakai pasangan warna aurora yang stabil dari
    // nama, jadi setiap orang mudah dikenali tanpa terasa acak tiap render.
    val palettes = listOf(
        listOf(Color(0xFF8B5CF6), Color(0xFFEC4899)),
        listOf(Color(0xFFEC4899), Color(0xFFF59E0B)),
        listOf(Color(0xFF06B6D4), Color(0xFF8B5CF6)),
        listOf(Color(0xFF10B981), Color(0xFF06B6D4)),
        listOf(Color(0xFFF97316), Color(0xFFEC4899)),
        listOf(Color(0xFF6366F1), Color(0xFF06B6D4)),
    )
    val colors = palettes[(name.hashCode().mod(palettes.size) + palettes.size) % palettes.size]
    Box(
        modifier
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(color.copy(alpha = .35f)) + colors)),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            name.trim().take(1).uppercase().ifBlank { "?" },
            color = Color.White,
            fontWeight = FontWeight.ExtraBold,
        )
    }
}

@Composable
fun StoriesStrip() {
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        items(sampleStories) { s ->
            val ring: Brush = if (s.seen) {
                SolidColor(Gabsy.Line)
            } else {
                Brush.sweepGradient(
                    listOf(Gabsy.Accent3, Gabsy.Accent, Gabsy.Accent2, Color(0xFFF59E0B), Gabsy.Accent3),
                )
            }
            Column(Modifier.width(64.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(contentAlignment = Alignment.BottomEnd) {
                    Box(
                        Modifier
                            .size(62.dp)
                            .border(2.5.dp, ring, CircleShape)
                            .padding(4.dp),
                    ) {
                        Avatar(s.name, Gabsy.Raised, Modifier.fillMaxSize())
                    }
                    if (s.name == "Cerita kamu") {
                        Box(
                            Modifier
                                .size(21.dp)
                                .clip(CircleShape)
                                .background(Gabsy.AuroraDiagonal)
                                .border(2.dp, Gabsy.Bg, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(KilauIcons.Add, null, Modifier.size(13.dp), tint = Color.White)
                        }
                    }
                }
                Text(
                    s.name,
                    fontSize = 10.sp,
                    color = if (s.seen) Gabsy.Mute else Gabsy.Ink,
                    fontWeight = if (s.seen) FontWeight.Normal else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 5.dp),
                )
            }
        }
    }
}
