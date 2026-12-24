package id.kilau.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.AnimatedVisibility
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
private fun TrackRow(t: Track, selected: Boolean, onClick: () -> Unit) {
    // mqdefault: kecil, cepat, dan hampir selalu sudah ada di cache.
    val bmp = rememberThumb(t.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .background(if (selected) Gabsy.Ink.copy(alpha = .08f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(width = 96.dp, height = 54.dp).clip(RoundedCornerShape(8.dp)).background(Gabsy.Panel)) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                t.title, fontSize = 14.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
            )
            Text(t.channel, fontSize = 12.sp, color = Gabsy.Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

// Baris lagu ringkas untuk pratinjau di beranda.
@Composable
private fun TrackRowCompact(t: Track, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(10.dp)).background(Gabsy.Panel)) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                t.title, fontSize = 14.sp, fontWeight = FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(t.channel, fontSize = 12.sp, color = Gabsy.Mute, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(
            Icons.Filled.PlayArrow, contentDescription = "Putar",
            tint = Gabsy.Mute, modifier = Modifier.size(20.dp),
        )
    }
}

// Kartu lagu untuk rak horizontal beranda.
@Composable
private fun TrackCard(t: Track, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb.replace("mqdefault", "hqdefault"))
    Column(
        Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Color.White.copy(alpha = .04f))
            .clickable(onClick = onClick)
            .padding(6.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
                .background(Gabsy.Panel),
        ) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Text(
            t.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
        Text(
            t.channel, fontSize = 12.sp, color = Gabsy.Mute,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun CollageTile(t: Track) {
    val bmp = rememberThumb(t.thumb)
    Box(Modifier.size(60.dp).background(Gabsy.Panel)) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

// Kartu utama beranda: kolase 2x2 + tombol putar besar.
@Composable
private fun HeroCard(s: Shelf) {
    if (s.tracks.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White.copy(alpha = .06f))
            .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(24.dp))
            .clickable { MusicState.play(s.tracks, 0) }
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(120.dp).clip(RoundedCornerShape(14.dp))) {
            val four = s.tracks.take(4)
            Column {
                Row { for (t in four.take(2)) CollageTile(t) }
                Row { for (t in four.drop(2).take(2)) CollageTile(t) }
            }
        }
        Column(Modifier.weight(1f).padding(start = 14.dp)) {
            Text(s.title, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                "${s.tracks.size} lagu • pas buat sekarang",
                fontSize = 12.sp, color = Gabsy.Mute,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
        FilledIconButton(
            onClick = { MusicState.play(s.tracks, 0) },
            modifier = Modifier.size(56.dp),
        ) {
            Icon(Icons.Filled.PlayArrow, contentDescription = "Putar", modifier = Modifier.size(28.dp))
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp),
    )
}

@Composable
private fun ShelfSection(s: Shelf) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(s.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 14.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(s.tracks, key = { it.id }) { t ->
                TrackCard(t) { MusicState.playTrack(t) }
            }
        }
    }
}

@Composable
private fun Credit() {
    Text(
        "Lagu dari YouTube. Lirik dari LRCLIB dan Better Lyrics.", fontSize = 11.sp, color = Gabsy.Mute,
        textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(16.dp),
    )
}

// Beranda: kartu Mix besar, pratinjau "Putar cepat", lalu rak-rak genre.
@Composable
private fun HomeTab(modifier: Modifier) {
    val shelves = MusicState.shelves
    if (MusicState.loading && shelves.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (shelves.isEmpty()) {
        Text(
            "Rak lagu belum termuat. Ketuk ikon kaca pembesar untuk mencari lagu.",
            color = Gabsy.Mute, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        )
    } else {
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = 120.dp)) {
            val hero = shelves.first()
            item(key = "hero-${hero.title}") { HeroCard(hero) }
            item(key = "quick-header") { SectionHeader("Putar cepat") }
            items(hero.tracks.take(4), key = { it.id }) { t ->
                TrackRowCompact(t) { MusicState.playTrack(t) }
            }
            for (s in shelves.drop(1)) {
                item(key = "shelf-${s.title}") { ShelfSection(s) }
            }
            item { Credit() }
        }
    }
}

@Composable
private fun SearchTab(q: String, onQ: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    val cur = MusicState.current
    Column(modifier) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = q,
                onValueChange = onQ,
                placeholder = { Text("Cari lagu atau tempel tautan") },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { onSubmit() }),
                modifier = Modifier.weight(1f),
            )
            IconButton(onClick = onSubmit) {
                Icon(Icons.Filled.Search, contentDescription = "Cari")
            }
        }
        Text(
            MusicState.heading, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Gabsy.Mute,
            modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
        )
        if (MusicState.loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 140.dp)) {
                itemsIndexed(MusicState.results, key = { _, t -> t.id }) { _, t ->
                    TrackRow(t, cur?.id == t.id) { MusicState.playTrack(t) }
                }
                item { Credit() }
            }
        }
    }
}

// Mini player menempel di bawah layar: tombol play dengan cincin progres bulat.
@Composable
private fun MiniPlayer() {
    val cur = MusicState.current ?: return
    // key(cur.id): cover mini player reset seketika saat ganti lagu.
    val bmp = key(cur.id) { rememberThumb(cur.thumb) }
    val accent = MaterialTheme.colorScheme.primary
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color.White.copy(alpha = .07f))
            .border(1.dp, Color.White.copy(alpha = .12f), RoundedCornerShape(18.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { MusicState.nowPlayingOpen = true }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)),
                )
            } else {
                Box(Modifier.size(46.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF333333)))
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp),
            ) {
                Text(cur.title, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(cur.channel, color = Gabsy.Mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            IconButton(onClick = { MusicState.toggleShuffle() }) {
                Icon(
                    Icons.Filled.Shuffle, contentDescription = "Acak",
                    tint = if (MusicState.shuffle) accent else Gabsy.Mute,
                )
            }
            // Tombol play/pause dengan cincin progres membulat (gaya YT Music).
            Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                val frac = if (MusicState.durS > 0)
                    (MusicState.posMs / 1000.0 / MusicState.durS).coerceIn(0.0, 1.0) else 0.0
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 3.dp.toPx()
                    drawArc(
                        color = Gabsy.Line,
                        startAngle = 0f, sweepAngle = 360f, useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = accent,
                        startAngle = -90f, sweepAngle = (frac * 360.0).toFloat(), useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                IconButton(onClick = { MusicState.togglePlay() }, modifier = Modifier.size(44.dp)) {
                    // Buffering (3) = niat memutar, ikon Pause — sama
                    // dengan togglePlay() dan notifikasi. Ikon Play saat
                    // buffering membuat tap pengguna justru menjeda.
                    val tampilPause = MusicState.pState == 1 || MusicState.pState == 3
                    Icon(
                        if (tampilPause) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (tampilPause) "Jeda" else "Putar",
                    )
                }
            }
        }
    }
}


@Composable
fun MusicScreen(onExit: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    val cur = MusicState.current
    val tab = MusicState.tab

    LaunchedEffect(Unit) {
        if (MusicState.shelves.isEmpty()) MusicState.popular()
    }
    LaunchedEffect(cur?.id) {
        val t = cur ?: return@LaunchedEffect
        var waited = 0
        while (MusicState.durS <= 0.0 && waited < 6000) {
            delay(300)
            waited += 300
        }
        LyricsState.fetch(t, MusicState.durS)
    }
    // Hasil langsung sambil mengetik: 500ms setelah jeda ngetik, cari otomatis.
    LaunchedEffect(q) {
        val text = q.trim()
        if (text.length < 2 || text.contains("youtu")) return@LaunchedEffect
        delay(500)
        MusicState.search(text)
    }
    fun submit() {
        val t = q.trim()
        if (t.isEmpty()) {
            scope.launch { MusicState.popular() }
            return
        }
        val id = videoIdOf(t)
        scope.launch { if (id != null) MusicState.playLink(id) else MusicState.search(t) }
    }
    fun acak() {
        val all = MusicState.shelves.flatMap { it.tracks }
        if (all.isNotEmpty()) MusicState.playTrack(all.random())
    }

    BackHandler(enabled = true) {
        if (MusicState.nowPlayingOpen) MusicState.nowPlayingOpen = false else onExit()
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 20.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onExit) {
                Icon(
                    Icons.Filled.ArrowBack, contentDescription = "Kembali",
                    modifier = Modifier.size(26.dp),
                )
            }
            Text(
                if (tab == 1) "Cari lagu" else "Musik",
                fontWeight = FontWeight.ExtraBold, fontSize = 24.sp,
                modifier = Modifier.weight(1f).padding(start = 2.dp),
            )
            IconButton(onClick = { MusicState.tab = if (tab == 1) 0 else 1 }) {
                Icon(
                    if (tab == 1) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = if (tab == 1) "Tutup cari" else "Cari lagu",
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(50))
                    .background(Color.White.copy(alpha = .07f))
                    .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(50))
                    .clickable { acak() }
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                Text("Acak", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Pemutar YouTube sudah di-host di KilauApp (di atas semua tab),
        // jadi tidak dibuat ulang di sini lagi.
        MusicState.msg?.let {
            Text(
                it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        MusicState.diag?.let {
            Text(
                it, color = Gabsy.Mute, fontSize = 11.sp, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 1.dp),
            )
        }
        when (tab) {
            0 -> HomeTab(Modifier.weight(1f).fillMaxWidth())
            else -> SearchTab(q, { q = it }, { submit() }, Modifier.weight(1f).fillMaxWidth())
        }
    }

    // Mini player menempel di bawah, di atas konten.
    Column(
        Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(horizontal = 12.dp, vertical = 8.dp),
    ) {
        MiniPlayer()
    }

    AnimatedVisibility(
        visible = MusicState.nowPlayingOpen,
        enter = slideInVertically(
            animationSpec = tween(300, easing = FastOutSlowInEasing),
        ) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(
            animationSpec = tween(260, easing = FastOutSlowInEasing),
        ) { it } + fadeOut(tween(180)),
    ) {
        NowPlayingScreen()
    }
    }
}
