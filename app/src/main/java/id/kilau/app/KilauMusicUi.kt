package id.kilau.app

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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

@Composable
private fun MusicTabs(sel: Int, onSel: (Int) -> Unit) {
    val names = listOf("Putar", "Lirik", "Cari")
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

@Composable
private fun NowPlayingTab(modifier: Modifier) {
    val cur = MusicState.current
    val upNext = MusicState.queue.drop(MusicState.qIndex + 1)
    val coverBmp = rememberThumb(cur?.thumb ?: "")
    Column(modifier) {
        if (cur != null) {
            Box(Modifier.fillMaxWidth().padding(top = 8.dp), contentAlignment = Alignment.Center) {
                Box(
                    Modifier
                        .size(220.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Gabsy.Panel)
                        .clickable { MusicState.nowPlayingOpen = true },
                ) {
                    if (coverBmp != null) {
                        Image(
                            bitmap = coverBmp,
                            contentDescription = cur.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
            }
            TextButton(
                onClick = { MusicState.nowPlayingOpen = true },
                modifier = Modifier.align(Alignment.CenterHorizontally),
            ) { Text("Buka pemutar") }
        }
        Text(
            cur?.title ?: "Belum ada lagu. Buka tab Cari lalu pilih lagu.",
            fontWeight = FontWeight.Bold, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 6.dp),
        )
        if (cur != null) {
            Text(
                cur.channel, color = Gabsy.Mute, fontSize = 14.sp, maxLines = 1,
                modifier = Modifier.padding(start = 20.dp, top = 2.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp)) {
            TextButton(onClick = { MusicState.prev() }, enabled = MusicState.qIndex > 0) { Text("\u2039 Sebelumnya") }
            Spacer(Modifier.weight(1f))
            TextButton(
                onClick = { MusicState.next() },
                enabled = MusicState.qIndex in 0 until MusicState.queue.size - 1,
            ) { Text("Berikutnya \u203A") }
        }
        HorizontalDivider(color = Gabsy.Line)
        Text(
            "Berikutnya", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = Gabsy.Mute,
            modifier = Modifier.padding(start = 20.dp, top = 10.dp, bottom = 2.dp),
        )
        LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 140.dp)) {
            itemsIndexed(upNext, key = { _, t -> t.id }) { i, t ->
                TrackRow(t, false) { MusicState.play(MusicState.queue, MusicState.qIndex + 1 + i) }
            }
            item { Credit() }
        }
    }
}

@Composable
private fun LyricsTab(modifier: Modifier) {
    val cur = MusicState.current
    val lines = LyricsState.synced
    val pos = MusicState.posMs
    val idx = lines.indexOfLast { it.timeMs <= pos + 250 }
    val listState = rememberLazyListState()
    LaunchedEffect(idx, lines.size) {
        if (idx >= 0) listState.animateScrollToItem(maxOf(0, idx - 1))
    }
    Column(modifier) {
        if (cur != null) {
            Text(
                cur.title, fontWeight = FontWeight.Bold, fontSize = 16.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 2.dp),
            )
            Text(
                cur.channel, color = Gabsy.Mute, fontSize = 13.sp, maxLines = 1,
                modifier = Modifier.padding(start = 20.dp),
            )
        }
        when {
            cur == null -> Text(
                "Pilih lagu dulu di tab Cari.", color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
            LyricsState.loading -> Box(Modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            lines.isNotEmpty() -> LazyColumn(
                state = listState,
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 160.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(lines) { i, l ->
                    Text(
                        l.text.ifBlank { "\u266A" },
                        fontSize = 22.sp, fontWeight = FontWeight.Bold,
                        color = if (i == idx) Gabsy.Ink else Gabsy.Mute.copy(alpha = .55f),
                        modifier = Modifier.clickable { MusicState.seekTo(l.timeMs / 1000.0) },
                    )
                }
                item { Credit() }
            }
            LyricsState.plain.isNotBlank() -> Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 160.dp),
            ) {
                if (LyricsState.note.isNotBlank()) {
                    Text(LyricsState.note, fontSize = 12.sp, color = Gabsy.Mute, modifier = Modifier.padding(bottom = 10.dp))
                }
                Text(LyricsState.plain, fontSize = 18.sp, lineHeight = 28.sp)
                Credit()
            }
            else -> Text(
                LyricsState.note.ifBlank { "Lirik tidak tersedia." },
                color = Gabsy.Mute, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().padding(40.dp),
            )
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
                itemsIndexed(MusicState.results, key = { _, t -> t.id }) { i, t ->
                    TrackRow(t, cur?.id == t.id) { MusicState.play(MusicState.results, i) }
                }
                item { Credit() }
            }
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
        if (MusicState.results.isEmpty()) MusicState.popular()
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
    Column(Modifier.fillMaxSize().then(if (tab == 1) Modifier.background(lyricsBrush()) else Modifier).statusBarsPadding()) {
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
            0 -> NowPlayingTab(Modifier.weight(1f).fillMaxWidth())
            1 -> LyricsTab(Modifier.weight(1f).fillMaxWidth())
            else -> SearchTab(q, { q = it }, { submit() }, Modifier.weight(1f).fillMaxWidth())
        }
    }

    AnimatedVisibility(visible = MusicState.nowPlayingOpen) {
        NowPlayingScreen()
    }
    }
}
