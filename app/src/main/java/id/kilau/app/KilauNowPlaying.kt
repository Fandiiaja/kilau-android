package id.kilau.app

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

// Posisi perkiraan di antara dua callback onTime, supaya lirik berjalan halus.
private fun estimatePosMs(nowMs: Long, withOffset: Boolean): Long {
    val base = MusicState.posMs
    val playing = MusicState.pState == 1
    val extra = if (playing && MusicState.posAt > 0L) (nowMs - MusicState.posAt).coerceIn(0L, 1000L) else 0L
    return base + extra + if (withOffset) MusicState.lyricOffsetMs else 0L
}

private fun fmtTime(ms: Long): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return "%d:%02d".format(sec / 60, sec % 60)
}

@Composable
fun NowPlayingScreen(embedded: Boolean = false) {
    val track = MusicState.current ?: return
    val thumb = rememberThumb(track.thumb)
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(200)
        }
    }
    val posMs = estimatePosMs(nowMs, withOffset = false)
    val lyricPos = estimatePosMs(nowMs, withOffset = true)
    val durMs = (MusicState.durS * 1000).toLong()
    val isPlaying = MusicState.pState == 1

    var showLyrics by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }

    val lines = LyricsState.synced
    val active = remember(lyricPos, lines) { lines.indexOfLast { it.timeMs <= lyricPos } }
    val listState = rememberLazyListState()
    LaunchedEffect(active) {
        if (active >= 0) listState.animateScrollToItem((active - 2).coerceAtLeast(0))
    }

    val next = MusicState.queue.getOrNull(MusicState.qIndex + 1)
    val nextThumb = rememberThumb(next?.thumb ?: "")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF4A2F2A), Color(0xFF1A1414), Color(0xFF0B0B0B))))
            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = if (embedded) 110.dp else 12.dp),
    ) {
        // Bar atas
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (embedded) {
                Spacer(Modifier.size(48.dp))
            } else {
                IconButton(onClick = { MusicState.nowPlayingOpen = false }) {
                    Icon(Icons.Filled.KeyboardArrowDown, contentDescription = "Tutup", tint = Color.White)
                }
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Lagu sekarang", color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            }
            IconButton(onClick = {}) {
                Icon(Icons.Filled.MoreVert, contentDescription = "Lainnya", tint = Color.White)
            }
        }

        // Area cover atau lirik
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(16.dp))
                .clickable { showLyrics = !showLyrics },
            contentAlignment = Alignment.Center,
        ) {
            if (!showLyrics) {
                if (thumb != null) {
                    Image(
                        bitmap = thumb,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(16.dp)),
                    )
                } else {
                    Box(Modifier.fillMaxSize().background(Color(0xFF222222)))
                }
            } else {
                LyricsArea(
                    lines = lines,
                    plain = LyricsState.plain,
                    note = LyricsState.note,
                    loading = LyricsState.loading,
                    active = active,
                    listState = listState,
                )
            }
        }

        Spacer(Modifier.height(20.dp))

        // Judul dan artis
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(
                    track.title,
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    track.channel,
                    color = Color.White.copy(alpha = .65f),
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(if (showLyrics) Color.White else Color.White.copy(alpha = .14f))
                    .clickable { showLyrics = !showLyrics },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "Aa",
                    color = if (showLyrics) Color.Black else Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 16.sp,
                )
            }
        }

        Spacer(Modifier.height(16.dp))

        // Progres
        val sliderValue = dragFrac ?: if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
        Slider(
            value = sliderValue,
            onValueChange = { dragFrac = it },
            onValueChangeFinished = {
                dragFrac?.let { MusicState.seekTo(it * MusicState.durS) }
                dragFrac = null
            },
            enabled = durMs > 0,
        )
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(fmtTime(posMs), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            Text("-" + fmtTime(durMs - posMs), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
        }

        Spacer(Modifier.height(12.dp))

        // Kontrol
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = { MusicState.prev() }) {
                Icon(Icons.Filled.SkipPrevious, contentDescription = "Sebelumnya", tint = Color.White, modifier = Modifier.size(36.dp))
            }
            FilledIconButton(
                onClick = { MusicState.togglePlay() },
                modifier = Modifier.size(68.dp),
            ) {
                Icon(
                    if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    contentDescription = if (isPlaying) "Jeda" else "Putar",
                    modifier = Modifier.size(36.dp),
                )
            }
            IconButton(onClick = { MusicState.next() }) {
                Icon(Icons.Filled.SkipNext, contentDescription = "Berikutnya", tint = Color.White, modifier = Modifier.size(36.dp))
            }
        }

        Spacer(Modifier.height(16.dp))

        // Lagu berikutnya
        if (next != null) {
            Surface(
                onClick = { MusicState.next() },
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = .08f),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (nextThumb != null) {
                        Image(
                            bitmap = nextThumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                        )
                    } else {
                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF333333)))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text("Setelah ini", color = Color.White.copy(alpha = .6f), fontSize = 12.sp)
                        Text(
                            next.title,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsArea(
    lines: List<LyricLine>,
    plain: String,
    note: String,
    loading: Boolean,
    active: Int,
    listState: LazyListState,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val pad = maxHeight * 0.4f
        when {
            loading -> Text(
                "Memuat lirik...",
                color = Color.White.copy(alpha = .7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center),
            )
            lines.isNotEmpty() -> LazyColumn(
                state = listState,
                contentPadding = PaddingValues(top = pad, bottom = pad),
                modifier = Modifier.fillMaxSize(),
            ) {
                itemsIndexed(lines) { i, line ->
                    val target = when {
                        i == active -> 1f
                        i < active -> .30f
                        else -> .45f
                    }
                    val alpha by animateFloatAsState(targetValue = target, label = "lyricAlpha")
                    Text(
                        text = line.text.ifBlank { "♪" },
                        color = Color.White.copy(alpha = alpha),
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 28.sp,
                        lineHeight = 36.sp,
                        textAlign = TextAlign.Start,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { MusicState.seekTo(line.timeMs / 1000.0) }
                            .padding(vertical = 10.dp, horizontal = 12.dp),
                    )
                }
            }
            plain.isNotBlank() -> LazyColumn(
                contentPadding = PaddingValues(vertical = 24.dp, horizontal = 12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item {
                    Text(
                        plain,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 22.sp,
                        lineHeight = 34.sp,
                    )
                }
            }
            else -> Text(
                note.ifBlank { "Lirik belum tersedia." },
                color = Color.White.copy(alpha = .7f),
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(24.dp),
            )
        }
    }
}
