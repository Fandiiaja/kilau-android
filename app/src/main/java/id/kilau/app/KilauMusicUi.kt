package id.kilau.app

import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.lazy.items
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

// Kartu lagu untuk rak horizontal beranda (gaya Spotify/Apple Music).
@Composable
private fun TrackCard(t: Track, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb)
    Column(
        Modifier
            .width(148.dp)
            .clip(RoundedCornerShape(12.dp))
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
private fun ShelfSection(s: Shelf) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            s.title, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 20.dp, top = 20.dp, bottom = 10.dp),
        )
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
private fun MusicTabs(sel: Int, onSel: (Int) -> Unit) {
    val names = listOf("Beranda", "Cari")
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        names.forEachIndexed { i, n ->
            val on = i == sel
            val shape = RoundedCornerShape(50)
            Box(
                Modifier
                    .clip(shape)
                    .background(if (on) Gabsy.Ink else Color.Transparent)
                    .border(1.dp, if (on) Gabsy.Ink else Gabsy.Line, shape)
                    .clickable { onSel(i) }
                    .padding(horizontal = 18.dp, vertical = 8.dp),
            ) {
                Text(n, color = if (on) Gabsy.Bg else Gabsy.Ink, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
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

// Beranda: rak-rak lagu horizontal ala Spotify.
@Composable
private fun HomeTab(modifier: Modifier) {
    if (MusicState.loading && MusicState.shelves.isEmpty()) {
        Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    } else if (MusicState.shelves.isEmpty()) {
        Text(
            "Rak lagu belum termuat. Buka tab Cari untuk mencari lagu.",
            color = Gabsy.Mute, textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
        )
    } else {
        LazyColumn(modifier, contentPadding = PaddingValues(bottom = 120.dp)) {
            items(MusicState.shelves, key = { it.title }) { s -> ShelfSection(s) }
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
            TextButton(onClick = onSubmit) { Text("Cari") }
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

// Mini player menempel di bawah layar: judul, jeda/putar, shuffle.
@Composable
private fun MiniPlayer() {
    val cur = MusicState.current ?: return
    val bmp = rememberThumb(cur.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Gabsy.Panel)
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
                tint = if (MusicState.shuffle) MaterialTheme.colorScheme.primary else Gabsy.Mute,
            )
        }
        IconButton(onClick = { MusicState.togglePlay() }) {
            Icon(
                if (MusicState.pState == 1) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                contentDescription = "Putar atau jeda",
            )
        }
    }
}

@Composable
fun MusicScreen() {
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
    fun submit() {
        val t = q.trim()
        if (t.isEmpty()) {
            scope.launch { MusicState.popular() }
            return
        }
        val id = videoIdOf(t)
        scope.launch { if (id != null) MusicState.playLink(id) else MusicState.search(t) }
    }

    BackHandler(enabled = MusicState.nowPlayingOpen) { MusicState.nowPlayingOpen = false }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        Text(
            "Musik", fontWeight = FontWeight.ExtraBold, fontSize = 26.sp,
            modifier = Modifier.padding(start = 20.dp, top = 12.dp, bottom = 4.dp),
        )
        MusicTabs(tab) { MusicState.tab = it }
        // Pemutar YouTube tetap aktif di sini, tampilannya memakai cover.
        PlayerBox(Modifier.size(1.dp))
        MusicState.msg?.let {
            Text(
                it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
        }
        when (tab) {
            0 -> HomeTab(Modifier.weight(1f).fillMaxWidth())
            else -> SearchTab(q, { q = it }, { submit() }, Modifier.weight(1f).fillMaxWidth())
        }
    }

    // Mini player menempel di bawah, di atas konten (gaya Spotify).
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
        enter = slideInVertically { it } + fadeIn(),
        exit = slideOutVertically { it } + fadeOut(),
    ) {
        NowPlayingScreen()
    }
    }
}
