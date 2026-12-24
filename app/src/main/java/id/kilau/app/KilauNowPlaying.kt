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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.QueueMusic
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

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


// Progress tipis ala pemutar musik: garis 4dp + titik kecil, bisa
// diketuk dan digeser. Slider bawaan Material terlalu tebal/gede
// sehingga layar terasa sempit.
@Composable
private fun ThinProgress(
    frac: Float,
    enabled: Boolean,
    onDrag: (Float) -> Unit,
    onSeek: (Float) -> Unit,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeek((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        onDrag((offset.x / size.width.toFloat()).coerceIn(0f, 1f))
                    },
                    onHorizontalDrag = { change, _ ->
                        onDrag((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
                    },
                    onDragEnd = { onSeek(-1f) },
                    onDragCancel = { onSeek(-1f) },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val f = frac.coerceIn(0f, 1f)
        Box(
            Modifier
                .fillMaxWidth()
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White.copy(alpha = .25f)),
        )
        Box(
            Modifier
                .width(maxWidth * f)
                .height(4.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.White),
        )
        Box(
            Modifier
                .offset { IntOffset(((maxWidth * f) - 6.dp).roundToPx(), 0) }
                .size(12.dp)
                .clip(CircleShape)
                .background(Color.White),
        )
    }
}

@Composable
private fun GlassCircleButton(
    description: String,
    size: androidx.compose.ui.unit.Dp = 52.dp,
    filled: Boolean = false,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(if (filled) Color.White else Color.White.copy(alpha = .13f))
            .border(1.dp, Color.White.copy(alpha = .18f), CircleShape)
            .semantics { contentDescription = description }
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        content()
    }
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
    LaunchedEffect(track.id, MusicState.durS > 0.0) {
        LyricsState.fetch(track, MusicState.durS)
    }
    var showQueue by remember { mutableStateOf(false) }
    var dragFrac by remember { mutableStateOf<Float?>(null) }

    val lines = LyricsState.synced
    val active = remember(lyricPos, lines) { lines.indexOfLast { it.timeMs <= lyricPos } }
    val listState = rememberLazyListState()
    LaunchedEffect(track.id) {
        // Ganti lagu: lirik selalu mulai dari paling atas.
        listState.scrollToItem(0)
    }
    LaunchedEffect(active, showLyrics) {
        if (showLyrics && active >= 0) listState.animateScrollToItem((active - 1).coerceAtLeast(0))
    }
    val lyricPreview = when {
        active >= 0 && lines.getOrNull(active)?.text?.isNotBlank() == true -> lines[active].text
        LyricsState.plain.isNotBlank() -> LyricsState.plain.lineSequence().firstOrNull { it.isNotBlank() }.orEmpty()
        else -> ""
    }

    val next = MusicState.queue.getOrNull(MusicState.qIndex + 1)
    val nextThumb = rememberThumb(next?.thumb ?: "")

    // Ala screenshot referensi: cover memenuhi layar sebagai latar,
    // header + pill glass melayang di atas cover, toggle Cover/Lirik,
    // judul, progres tipis, kontrol, dan bar lagu berikutnya melayang
    // di atas gradasi hitam bawah. Tanpa card/radius/bingkai cover.
    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { },
    ) {
        if (showLyrics) {
            // Mode lirik: cover hilang, diganti latar hitam polos
            // supaya teks lirik bersih dibaca.
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF161616), Color(0xFF050505), Color.Black),
                        ),
                    ),
            )
        } else if (thumb != null) {
            Box(Modifier.matchParentSize().background(Color.Black)) {
                Image(
                    bitmap = thumb,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 84.dp, start = 22.dp, end = 22.dp)
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(22.dp)),
                )
            }
        } else {
            Box(
                Modifier
                    .matchParentSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(Color(0xFF2A2A2A), Color(0xFF111111), Color.Black),
                        ),
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.PlayArrow,
                    contentDescription = null,
                    tint = Color.White.copy(alpha = .20f),
                    modifier = Modifier.size(120.dp),
                )
            }
        }
        // Gradasi atas untuk teks header dan gradasi bawah untuk kontrol.
        Box(
            Modifier
                .matchParentSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = .48f),
                        .34f to Color.Black.copy(alpha = .04f),
                        .62f to Color.Black.copy(alpha = .55f),
                        .82f to Color.Black.copy(alpha = .92f),
                        1f to Color.Black,
                    ),
                ),
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(top = 12.dp, bottom = 14.dp),
        ) {
            // Header: sumber antrean di kiri, pill glass di kanan.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        "Lagu sekarang",
                        color = Color.White.copy(alpha = .72f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                    )
                    Text(
                        if (MusicState.queue.size > 1) {
                            "Antrean ${MusicState.qIndex + 1} dari ${MusicState.queue.size}"
                        } else {
                            track.channel
                        },
                        color = Color.White,
                        fontSize = 16.sp,
                        lineHeight = 20.sp,
                        fontWeight = FontWeight.ExtraBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = .34f))
                        .border(1.dp, Color.White.copy(alpha = .20f), RoundedCornerShape(50))
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(if (showLyrics) Color.White else Color.Transparent)
                            .clickable { showLyrics = !showLyrics },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "Aa",
                            color = if (showLyrics) Color.Black else Color.White,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 13.sp,
                        )
                    }
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { showQueue = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.QueueMusic,
                            contentDescription = "Antrian",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(
                        Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .clickable { MusicState.nowPlayingOpen = false },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.KeyboardArrowDown,
                            contentDescription = "Tutup",
                            tint = Color.White,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }

            Box(
                Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                if (showLyrics) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(Color.Transparent)
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                    ) {
                        Column(Modifier.fillMaxSize()) {
                            Box(Modifier.fillMaxWidth().weight(1f)) {
                                val retryScope = rememberCoroutineScope()
                                LyricsArea(
                                    lines = lines,
                                    plain = LyricsState.plain,
                                    note = LyricsState.note,
                                    loading = LyricsState.loading,
                                    active = active,
                                    listState = listState,
                                    onRetry = {
                                        retryScope.launch {
                                            LyricsState.fetch(track, MusicState.durS, force = true)
                                        }
                                    },
                                )
                            }
                            if (lines.isNotEmpty()) {
                                // Geser timing bila lirik telat/terlalu
                                // cepat dari suara (intro video beda dari
                                // versi rekaman). Tersimpan per lagu.
                                Row(
                                    Modifier.fillMaxWidth().padding(top = 6.dp),
                                    horizontalArrangement = Arrangement.Center,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        "−0,5 dtk",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White.copy(alpha = .12f))
                                            .clickable { LyricsState.adjustOffset(-500L) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                    Text(
                                        "Timing " +
                                            (if (MusicState.lyricOffsetMs >= 0) "+" else "") +
                                            (MusicState.lyricOffsetMs / 1000.0).toString() +
                                            " dtk",
                                        color = Color.White.copy(alpha = .65f),
                                        fontSize = 11.sp,
                                        modifier = Modifier
                                            .clickable { LyricsState.resetOffset() }
                                            .padding(horizontal = 10.dp, vertical = 7.dp),
                                    )
                                    Text(
                                        "+0,5 dtk",
                                        color = Color.White,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White.copy(alpha = .12f))
                                            .clickable { LyricsState.adjustOffset(500L) }
                                            .padding(horizontal = 12.dp, vertical = 7.dp),
                                    )
                                }
                            }
                        }
                    }
                } else {
                    // Area cover transparan: cover layar penuh di latar
                    // yang terlihat, persis seperti referensi. Ketuk
                    // untuk membuka lirik.
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable { showLyrics = true },
                    )
                }
            }

            // Toggle Cover/Lirik berbentuk pill glass, seperti toggle
            // Audio/Video pada referensi tetapi benar-benar berfungsi.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.Black.copy(alpha = .46f))
                        .border(1.dp, Color.White.copy(alpha = .18f), RoundedCornerShape(50))
                        .padding(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    listOf(false to "Cover", true to "Lirik").forEach { (lyrics, label) ->
                        val selected = showLyrics == lyrics
                        Row(
                            Modifier
                                .width(96.dp)
                                .height(36.dp)
                                .clip(RoundedCornerShape(50))
                                .background(if (selected) Color.White.copy(alpha = .24f) else Color.Transparent)
                                .clickable { showLyrics = lyrics },
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (lyrics) {
                                Text(
                                    "Aa",
                                    color = Color.White,
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 14.sp,
                                )
                            } else {
                                Icon(
                                    Icons.Filled.PlayArrow,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            Text(
                                label,
                                color = Color.White,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                modifier = Modifier.padding(start = 6.dp),
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    "✦ Template editan",
                    color = Color.Black,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White)
                        .clickable { MusicState.templateOpen = true }
                        .padding(horizontal = 18.dp, vertical = 9.dp),
                )
            }

            Spacer(Modifier.height(12.dp))

            // Judul, artis, pratinjau lirik aktif, dan shuffle.
            Row(
                Modifier.padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 14.dp)) {
                    Text(
                        track.title,
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 21.sp,
                        lineHeight = 25.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        track.channel,
                        color = Color.White.copy(alpha = .66f),
                        fontSize = 14.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                    if (lyricPreview.isNotBlank()) {
                        Text(
                            lyricPreview,
                            color = Color.White.copy(alpha = .82f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(top = 5.dp),
                        )
                    }
                }
                GlassCircleButton(
                    description = "Acak",
                    size = 44.dp,
                    filled = MusicState.shuffle,
                    onClick = { MusicState.toggleShuffle() },
                ) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "Acak",
                        tint = if (MusicState.shuffle) Color.Black else Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(6.dp))

            // Progres putih tipis di atas hitam.
            val sliderValue = dragFrac ?: if (durMs > 0) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
            Box(Modifier.padding(horizontal = 20.dp)) {
            ThinProgress(
                frac = sliderValue,
                enabled = durMs > 0,
                onDrag = { dragFrac = it },
                onSeek = { frac ->
                    val target = if (frac >= 0f) frac else dragFrac
                    target?.let { MusicState.seekTo(it * MusicState.durS) }
                    dragFrac = null
                },
            )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    fmtTime(posMs),
                    color = Color.White.copy(alpha = .72f),
                    fontSize = 12.sp,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    when (MusicState.pState) {
                        1 -> "Memutar"
                        3 -> "Memuat…"
                        2 -> "Jeda"
                        else -> "Siap"
                    },
                    color = Color.White.copy(alpha = .82f),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = .12f))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
                Text(
                    "-" + fmtTime((durMs - posMs).coerceAtLeast(0)),
                    color = Color.White.copy(alpha = .72f),
                    fontSize = 12.sp,
                    textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(4.dp))

            // Kontrol utama: lirik, prev, play besar tanpa lingkaran,
            // next, antrian dalam lingkaran putih.
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleButton(
                    description = "Lirik",
                    size = 46.dp,
                    filled = showLyrics,
                    onClick = { showLyrics = !showLyrics },
                ) {
                    Text(
                        "Aa",
                        color = if (showLyrics) Color.Black else Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 14.sp,
                    )
                }
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .clickable { MusicState.prev() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.SkipPrevious,
                        contentDescription = "Sebelumnya",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                Box(
                    Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable { MusicState.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Jeda" else "Putar",
                        tint = Color.White,
                        modifier = Modifier.size(if (isPlaying) 50.dp else 58.dp),
                    )
                }
                Box(
                    Modifier
                        .size(54.dp)
                        .clip(CircleShape)
                        .clickable { MusicState.next() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.SkipNext,
                        contentDescription = "Berikutnya",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp),
                    )
                }
                GlassCircleButton(
                    description = "Antrian",
                    size = 50.dp,
                    filled = true,
                    onClick = { showQueue = true },
                ) {
                    Icon(
                        Icons.Filled.QueueMusic,
                        contentDescription = "Antrian",
                        tint = Color.Black,
                        modifier = Modifier.size(23.dp),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Bar "Setelah ini" glass ringkas di paling bawah.
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = .10f))
                    .border(1.dp, Color.White.copy(alpha = .14f), RoundedCornerShape(20.dp))
                    .clickable { showQueue = true }
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (nextThumb != null) {
                    Image(
                        bitmap = nextThumb,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                    )
                } else {
                    Box(
                        Modifier
                            .size(34.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.White.copy(alpha = .14f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Filled.QueueMusic,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = .75f),
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Text(
                        if (next != null) "Setelah ini" else "Antrian",
                        color = Color.White.copy(alpha = .62f),
                        fontSize = 11.sp,
                        lineHeight = 13.sp,
                    )
                    Text(
                        next?.title ?: "Akhir antrean",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                Box(
                    Modifier
                        .width(1.dp)
                        .height(34.dp)
                        .background(Color.White.copy(alpha = .16f)),
                )
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(if (MusicState.shuffle) Color.White else Color.Transparent)
                        .clickable { MusicState.toggleShuffle() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Shuffle,
                        contentDescription = "Acak",
                        tint = if (MusicState.shuffle) Color.Black else Color.White,
                        modifier = Modifier.size(22.dp),
                    )
                }
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable { showQueue = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.KeyboardArrowUp,
                        contentDescription = "Buka antrian",
                        tint = Color.White,
                        modifier = Modifier.size(27.dp),
                    )
                }
            }
        }

        // Panel antrian lagu hitam glass dari bawah.
        AnimatedVisibility(
            visible = showQueue,
            enter = slideInVertically { it } + fadeIn(),
            exit = slideOutVertically { it } + fadeOut(),
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = .62f))
                    .clickable { showQueue = false },
            ) {
                Column(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .fillMaxHeight(0.78f)
                        .clip(RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp))
                        .background(Color(0xFF101010))
                        .border(
                            1.dp,
                            Color.White.copy(alpha = .13f),
                            RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
                        ),
                ) {
                    Box(
                        Modifier
                            .align(Alignment.CenterHorizontally)
                            .padding(top = 10.dp, bottom = 2.dp)
                            .width(42.dp)
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                            .background(Color.White.copy(alpha = .38f)),
                    )
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Antrian", color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                            Text(
                                "${MusicState.queue.size} lagu • lanjut otomatis satu vibe",
                                color = Color.White.copy(alpha = .55f),
                                fontSize = 12.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                        IconButton(onClick = { showQueue = false }) {
                            Icon(Icons.Filled.Close, contentDescription = "Tutup", tint = Color.White)
                        }
                    }
                    LazyColumn(
                        Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    ) {
                        itemsIndexed(MusicState.queue, key = { i, t -> "$i-${t.id}" }) { i, t ->
                            val isCur = i == MusicState.qIndex
                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(if (isCur) Color.White.copy(alpha = .12f) else Color.Transparent)
                                    .clickable {
                                        showQueue = false
                                        MusicState.play(MusicState.queue, i)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                val bmp = rememberThumb(t.thumb)
                                if (bmp != null) {
                                    Image(
                                        bitmap = bmp,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)),
                                    )
                                } else {
                                    Box(
                                        Modifier
                                            .size(42.dp)
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(Color(0xFF262626)),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        t.title,
                                        color = Color.White,
                                        fontWeight = if (isCur) FontWeight.ExtraBold else FontWeight.SemiBold,
                                        fontSize = 14.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Text(
                                        t.channel,
                                        color = Color.White.copy(alpha = .55f),
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.padding(top = 2.dp),
                                    )
                                }
                                if (isCur) {
                                    Text(
                                        "Sekarang",
                                        color = Color.Black,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(50))
                                            .background(Color.White)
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
    onRetry: () -> Unit = {},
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
                note.ifBlank { "Lirik belum tersedia. Ketuk untuk coba lagi." },
                color = Color.White.copy(alpha = .7f),
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .align(Alignment.Center)
                    .clickable { onRetry() }
                    .padding(24.dp),
            )
        }
    }
}
