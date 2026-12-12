
package id.kilau.app

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.NumberFormat
import java.util.Locale
import kotlinx.coroutines.delay

// ---------- Data contoh ----------

data class Story(val name: String, val color: Color, val seen: Boolean = false)

data class Post(
    val user: String, val color: Color, val place: String, val time: String,
    val likes: Int, val caption: String, val comments: Int, val art: List<Color>,
)

val sampleStories = listOf(
    Story("Cerita kamu", Color(0xFF8E8E99)),
    Story("rara.eats", Color(0xFFFF7A59)),
    Story("bimo_trip", Color(0xFF3B82F6)),
    Story("nadia", Color(0xFFA855F7)),
    Story("kopi.sore", Color(0xFFB45309), seen = true),
    Story("dimas", Color(0xFF10B981), seen = true),
    Story("tia.ar", Color(0xFFEC4899), seen = true),
)

val samplePosts = listOf(
    Post("rara.eats", Color(0xFFFF7A59), "Senopati, Jakarta", "2 jam", 1284,
        "Soto betawi paling juara di jam makan siang. Kuahnya susu, bukan santan.", 48,
        listOf(Color(0xFFFFB347), Color(0xFFE8441F))),
    Post("bimo_trip", Color(0xFF3B82F6), "Labuan Bajo", "5 jam", 3902,
        "Bangun jam 4 pagi buat ini. Worth it.", 211,
        listOf(Color(0xFF1E3A8A), Color(0xFFF472B6), Color(0xFFFDBA74))),
    Post("kopi.sore", Color(0xFFB45309), "Kemang", "kemarin", 576,
        "Flat white, hujan, dan buku yang belum selesai dibaca.", 19,
        listOf(Color(0xFF3B2A20), Color(0xFF8A5A3C))),
)

private fun fmt(n: Int): String = NumberFormat.getInstance(Locale("id", "ID")).format(n)

// ---------- Tema & aplikasi ----------

@Composable
fun KilauTheme(content: @Composable () -> Unit) {
    val scheme = if (isSystemInDarkTheme()) {
        darkColorScheme(
            background = Color(0xFF0C0C10), surface = Color(0xFF0C0C10),
            onBackground = Color(0xFFF3F3F6), onSurface = Color(0xFFF3F3F6),
        )
    } else {
        lightColorScheme(
            background = Color(0xFFFAFAFA), surface = Color(0xFFFAFAFA),
            onBackground = Color(0xFF16161A), onSurface = Color(0xFF16161A),
        )
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

private val tabIcons = listOf(KilauIcons.Home, KilauIcons.Search, KilauIcons.Add, KilauIcons.Reels)
private val tabNames = listOf("Beranda", "Cari", "Buat", "Reels", "Profil")

@Composable
fun KilauApp() {
    KilauTheme {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            var tab by remember { mutableIntStateOf(0) }
                        Box(Modifier.fillMaxSize()) {
                if (tab == 0) {
                    HomeScreen()
                } else {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        when (tab) {
                            2 -> CreateScreen(onPosted = { tab = 0 })
                            4 -> ProfileScreen()
                            else -> Text(tabNames[tab], fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                GlassBar(tab, { tab = it }, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

// ---------- Efek kaca ----------

@Composable
private fun Modifier.glass(shape: Shape): Modifier {
    val dark = isSystemInDarkTheme()
    val base = if (dark) Color(0xFF22222C) else Color.White
    return this
        .shadow(
            18.dp, shape, clip = false,
            ambientColor = Color.Black.copy(alpha = .25f),
            spotColor = Color.Black.copy(alpha = .25f),
        )
        .clip(shape)
        .background(Brush.verticalGradient(listOf(base.copy(alpha = .72f), base.copy(alpha = .48f))))
        .border(
            1.dp,
            Brush.verticalGradient(
                listOf(Color.White.copy(alpha = if (dark) .35f else .9f), Color.White.copy(alpha = .12f)),
            ),
            shape,
        )
}

@Composable
fun GlassBar(selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val ink = MaterialTheme.colorScheme.onBackground
    Row(
        modifier
            .navigationBarsPadding()
            .padding(bottom = 14.dp)
            .glass(RoundedCornerShape(50))
            .padding(7.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        for (i in 0..4) {
            Box(
                Modifier
                    .size(width = 56.dp, height = 50.dp)
                    .clip(CircleShape)
                    .background(if (i == selected) ink.copy(alpha = .14f) else Color.Transparent)
                    .clickable { onSelect(i) },
                contentAlignment = Alignment.Center,
            ) {
                if (i < 4) {
                    Icon(tabIcons[i], tabNames[i], Modifier.size(26.dp), tint = ink)
                } else {
                    Box(
                        Modifier
                            .size(27.dp)
                            .clip(CircleShape)
                            .background(Brush.linearGradient(listOf(Color(0xFFFF9A62), Color(0xFFB0348A))))
                            .border(2.dp, ink, CircleShape),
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
                contentPadding = PaddingValues(bottom = 200.dp),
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
        Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "gabsy", fontFamily = FontFamily.Serif, fontStyle = FontStyle.Italic,
            fontWeight = FontWeight.Bold, fontSize = 28.sp,
        )
        Spacer(Modifier.weight(1f))
        Icon(KilauIcons.Heart, "Notifikasi", Modifier.size(26.dp))
        Spacer(Modifier.width(18.dp))
        Icon(KilauIcons.Share, "Pesan", Modifier.size(26.dp))
    }
}

@Composable
fun Avatar(name: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
        Text(name.take(1).uppercase(), color = Color.White, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun StoriesStrip() {
    val ink = MaterialTheme.colorScheme.onBackground
    LazyRow(
        Modifier.padding(horizontal = 14.dp).glass(RoundedCornerShape(28.dp)),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        items(sampleStories) { s ->
            val ring: Brush = if (s.seen) {
                SolidColor(ink.copy(alpha = .25f))
            } else {
                Brush.sweepGradient(
                    listOf(
                        Color(0xFFFEDA75), Color(0xFFFA7E1E), Color(0xFFD62976),
                        Color(0xFF962FBF), Color(0xFF4F5BD5), Color(0xFFFEDA75),
                    ),
                )
            }
            Column(Modifier.width(58.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).border(2.5.dp, ring, CircleShape).padding(5.dp)) {
                    Avatar(s.name, s.color, Modifier.fillMaxSize())
                }
                Text(
                    s.name, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
    }
}

// Dipisah dari PostCard supaya ColumnScope tidak ikut terbawa ke AnimatedVisibility.
@Composable
private fun PostImage(art: List<Color>, burst: Boolean, onDoubleTap: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = { onDoubleTap() })
            },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRect(Brush.linearGradient(art))
            val c = Offset(size.width * .62f, size.height * .38f)
            drawCircle(Color.White.copy(alpha = .18f), radius = size.minDimension * .32f, center = c)
            drawCircle(Color.White.copy(alpha = .22f), radius = size.minDimension * .18f, center = c)
        }
        AnimatedVisibility(
            visible = burst,
            modifier = Modifier.align(Alignment.Center),
            enter = scaleIn(initialScale = .4f) + fadeIn(),
            exit = fadeOut(),
        ) {
            Icon(KilauIcons.HeartFilled, null, Modifier.size(96.dp), tint = Color.White)
        }
    }
}

@Composable
fun PostCard(p: Post) {
    var liked by remember { mutableStateOf(false) }
    var saved by remember { mutableStateOf(false) }
    var burst by remember { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    val soft = MaterialTheme.colorScheme.onBackground.copy(alpha = .6f)

    LaunchedEffect(liked) {
        if (liked) {
            pop.animateTo(1.3f, tween(120))
            pop.animateTo(1f, tween(160))
        }
    }
    LaunchedEffect(burst) {
        if (burst) {
            delay(700)
            burst = false
        }
    }

    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = MaterialTheme.colorScheme.onBackground.copy(alpha = .1f))
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(p.user, p.color, Modifier.size(34.dp))
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(p.user, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(p.place, fontSize = 12.sp, color = soft)
            }
            Icon(KilauIcons.More, "Opsi lainnya", Modifier.size(24.dp))
        }
        PostImage(p.art, burst) {
            liked = true
            burst = true
        }
        Row(
            Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Icon(
                if (liked) KilauIcons.HeartFilled else KilauIcons.Heart, "Suka",
                Modifier
                    .size(26.dp)
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .clickable { liked = !liked },
                tint = if (liked) Color(0xFFFF2D55) else MaterialTheme.colorScheme.onBackground,
            )
            Icon(KilauIcons.Comment, "Komentar", Modifier.size(26.dp))
            Icon(KilauIcons.Share, "Bagikan", Modifier.size(26.dp))
            Spacer(Modifier.weight(1f))
            Icon(
                if (saved) KilauIcons.BookmarkFilled else KilauIcons.Bookmark, "Simpan",
                Modifier.size(26.dp).clickable { saved = !saved },
            )
        }
        Column(Modifier.padding(horizontal = 14.dp)) {
            Text("${fmt(p.likes + if (liked) 1 else 0)} suka", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(p.user) }
                    append(" " + p.caption)
                },
                fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
            )
            Text("Lihat ${p.comments} komentar", fontSize = 14.sp, color = soft, modifier = Modifier.padding(top = 4.dp))
            Text("${p.time} lalu", fontSize = 12.sp, color = soft, modifier = Modifier.padding(top = 2.dp, bottom = 8.dp))
        }
    }}
