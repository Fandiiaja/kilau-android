package id.kilau.app

import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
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

// Warna dominan cover (rata-rata piksel), dibuat lebih gelap supaya teks tetap terbaca.
private fun dominantColor(bmp: ImageBitmap): Color {
    val b = bmp.asAndroidBitmap()
    val stepX = maxOf(1, b.width / 16)
    val stepY = maxOf(1, b.height / 16)
    var r = 0L
    var g = 0L
    var bl = 0L
    var n = 0L
    var x = 0
    while (x < b.width) {
        var y = 0
        while (y < b.height) {
            val c = b.getPixel(x, y)
            r += android.graphics.Color.red(c)
            g += android.graphics.Color.green(c)
            bl += android.graphics.Color.blue(c)
            n++
            y += stepY
        }
        x += stepX
    }
    if (n == 0L) return Color(0xFF3A2A28)
    val k = 0.55f
    return Color(
        (r.toFloat() / n) / 255f * k,
        (g.toFloat() / n) / 255f * k,
        (bl.toFloat() / n) / 255f * k,
    )
}

@Composable
fun NowPlayingScreen() {
    val track = MusicState.current ?: return
    // key(track.id): state cover dibuat ulang tiap ganti lagu, jadi
    // cover lagu lama tidak pernah tertinggal di layar. fallbackUrl
    // (thumb lagu) ditampilkan/diunduh duluan sambil versi HD dimuat.
    val thumb = key(track.id) { rememberHdThumb(track.id, track.thumb) }
    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(200)
        }
    }
    val posMs = estimatePosMs(nowMs, withOffset = false)
    val lyricPos = estimatePosMs(nowMs, withOffset = true)
    val durMs = (MusicState.durS * 1000).toLong()
    // Ikon mengikuti niat memutar: buffering (3) tampil Pause, sama
    // seperti togglePlay() yang menjeda pada pState 1/3 dan ikon
    // notifikasi. Dulu buffering tampil Play, jadi pengguna yang
    // menekan "Play" saat lagu belum bunyi justru menjedanya, lalu
    // resume ke buffering lagi — pause berulang tanpa sebab jelas.
    val isPlaying = MusicState.pState == 1 || MusicState.pState == 3

    var showLyrics by remember { mutableStateOf(false) }
    var showQueue by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }

    val lines = LyricsState.synced
    val active = remember(lyricPos, lines) { lines.indexOfLast { it.timeMs <= lyricPos } }
    val listState = rememberLazyListState()
    LaunchedEffect(active, showLyrics) {
        if (showLyrics && active >= 0) listState.animateScrollToItem((active - 1).coerceAtLeast(0))
    }

    val next = MusicState.queue.getOrNull(MusicState.qIndex + 1)
    val nextThumb = rememberThumb(next?.thumb ?: "")

    val tint = remember(thumb) { thumb?.let { dominantColor(it) } ?: Color(0xFF3A2A28) }

    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(tint, Color(0xFF17102B), Color(0xFF070711)))),
    ) {
        // Latar glassy: cover HD diblur berat (Android 12+; di bawahnya
        // ditampilkan diredupkan tanpa blur) + lapisan gelap.
        if (thumb != null) {
            Image(
                bitmap = thumb,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .matchParentSize()
                    .let { m -> if (Build.VERSION.SDK_INT >= 31) m.blur(64.dp) else m.alpha(.22f) },
            )
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(listOf(Color(0x66000000), Color(0xB3120B24), Color(0xF2070711)))
                    ),
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 12.dp,
                    bottom = 16.dp,
                ),
        ) {
            // Bar atas
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .12f))
                        .border(1.dp, Color.White.copy(alpha = .16f), CircleShape)
                        .clickable { MusicState.nowPlayingOpen = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowDown, contentDescription = "Tutup",
                        tint = Color.White, modifier = Modifier.size(29.dp),
                    )
                }
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        "SEDANG DIPUTAR",
                        color = Color.White.copy(alpha = .72f),
                        fontSize = 10.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.6.sp,
                    )
                    Text(
                        track.channel,
                        color = Color.White,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    Modifier
                        .size(46.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .12f))
                        .border(1.dp, Color.White.copy(alpha = .16f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.MoreVert, contentDescription = "Lainnya", tint = Color.White)
                }
            }

            Spacer(Modifier.height(10.dp))

            // Kartu utama: cover atau lirik
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(1f)
                    .shadow(24.dp, RoundedCornerShape(30.dp), clip = false, spotColor = Gabsy.Accent2.copy(alpha = .45f))
                    .clip(RoundedCornerShape(30.dp))
                    .background(Color.White.copy(alpha = .08f))
                    .border(1.dp, Color.White.copy(alpha = .18f), RoundedCornerShape(30.dp))
                    .clickable { showLyrics = !showLyrics },
                contentAlignment = Alignment.Center,
            ) {
                if (!showLyrics) {
                    if (thumb != null) {
                        Image(
                            bitmap = thumb,
                            contentDescription = track.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(30.dp)),
                        )
                    } else {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(30.dp))
                                .background(Gabsy.AuroraDiagonal),
                        )
                    }
                } else {
                    Box(Modifier.fillMaxSize().padding(16.dp)) {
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
            }
            }

            Spacer(Modifier.height(18.dp))

            // Judul, artis, dan tombol Aa
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        track.title,
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 24.sp,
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
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(
                            if (showLyrics) Gabsy.AuroraDiagonal
                            else Brush.linearGradient(
                                listOf(Color.White.copy(alpha = .14f), Color.White.copy(alpha = .14f)),
                            ),
                        )
                        .border(1.dp, Color.White.copy(alpha = .18f), CircleShape)
                        .clickable { showLyrics = !showLyrics },
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        "Aa",
                        color = Color.White,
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
                colors = SliderDefaults.colors(
                    thumbColor = Color.White,
                    activeTrackColor = Gabsy.Accent2,
                    inactiveTrackColor = Color.White.copy(alpha = .25f),
                ),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(fmtTime(posMs), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
                Text("-" + fmtTime(durMs - posMs), color = Color.White.copy(alpha = .7f), fontSize = 12.sp)
            }

            Spacer(Modifier.height(10.dp))

            // Kontrol
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(
                            if (MusicState.shuffle) Gabsy.Accent.copy(alpha = .34f)
                            else Color.White.copy(alpha = .10f),
                        )
                        .border(1.dp, Color.White.copy(alpha = .14f), CircleShape)
                        .clickable { MusicState.toggleShuffle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Shuffle, contentDescription = "Acak",
                        tint = if (MusicState.shuffle) Color.White else Color.White.copy(alpha = .55f),
                        modifier = Modifier.size(25.dp),
                    )
                }
                Box(
                    Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .10f))
                        .border(1.dp, Color.White.copy(alpha = .14f), CircleShape)
                        .clickable { MusicState.prev() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                Box(
                    Modifier
                        .size(78.dp)
                        .shadow(18.dp, CircleShape, clip = false, spotColor = Gabsy.Accent2.copy(alpha = .65f))
                        .clip(CircleShape)
                        .background(Gabsy.AuroraDiagonal)
                        .border(1.dp, Color.White.copy(alpha = .28f), CircleShape)
                        .clickable { MusicState.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Jeda" else "Putar",
                        tint = Color.White,
                        modifier = Modifier.size(40.dp),
                    )
                }
                Box(
                    Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .10f))
                        .border(1.dp, Color.White.copy(alpha = .14f), CircleShape)
                        .clickable { MusicState.next() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Berikutnya",
                        tint = Color.White,
                        modifier = Modifier.size(34.dp),
                    )
                }
                // Penyeimbang visual agar tombol play tetap di tengah.
                Spacer(Modifier.size(52.dp))
            }

            // Diagnostik mesin/alasan jeda otomatis, supaya pengguna
            // bisa melihat (dan melaporkan) kenapa lagu berhenti —
            // dulu hanya tampil di header halaman Musik.
            MusicState.diag?.let {
                Text(
                    it,
                    color = Color.White.copy(alpha = .55f),
                    fontSize = 11.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = .08f))
                        .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(50))
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            Spacer(Modifier.height(14.dp))

            // Kartu "Setelah ini": dipencet untuk membuka antrian lagu.
            if (next != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(Color.White.copy(alpha = .09f))
                        .border(1.dp, Gabsy.Aurora, RoundedCornerShape(22.dp))
                        .clickable { showQueue = true }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (nextThumb != null) {
                        Image(
                            bitmap = nextThumb,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)),
                        )
                    } else {
                        Box(Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)).background(Color(0xFF333333)))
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
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "Acak",
                        tint = if (MusicState.shuffle) Color.White else Color.White.copy(alpha = .35f),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { MusicState.toggleShuffle() }
                            .padding(8.dp)
                            .size(18.dp),
                    )
                }
            }
        }

        // Panel antrian lagu: muncul dari bawah saat kartu "Setelah ini"
        // dipencet. Tap lagu = langsung lompat ke lagu itu.
        AnimatedVisibility(
            visible = showQueue,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000))
                    .clickable { showQueue = false },
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.78f)
                        .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                        .background(Color(0xFF141422))
                        .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp)),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 10.dp, bottom = 2.dp)
                            .width(42.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Gabsy.Aurora),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Antrian", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                            Text(
                                "${MusicState.queue.size} lagu • lanjut otomatis satu vibe",
                                color = Color.White.copy(alpha = .5f), fontSize = 12.sp,
                            )
                        }
                        IconButton(onClick = { showQueue = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Tutup", tint = Color.White)
                        }
                    }
                    LazyColumn(Modifier.weight(1f)) {
                        itemsIndexed(MusicState.queue, key = { i, t -> "$i-${t.id}" }) { i, t ->
                            val isCur = i == MusicState.qIndex
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .background(if (isCur) Gabsy.Accent.copy(alpha = .20f) else Color.Transparent)
                                    .clickable {
                                        showQueue = false
                                        MusicState.play(MusicState.queue, i)
                                    }
                                    .padding(horizontal = 16.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val bmp = rememberThumb(t.thumb)
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp, contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)),
                                    )
                                } else {
                                    Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF333333)))
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        t.title,
                                        color = if (isCur) Color.White else Color.White.copy(alpha = .85f),
                                        fontWeight = if (isCur) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        t.channel,
                                        color = Color.White.copy(alpha = .5f),
                                        fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                if (isCur) {
                                    Text(
                                        "Sekarang",
                                        color = Color.White,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Gabsy.Aurora)
                                            .padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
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
