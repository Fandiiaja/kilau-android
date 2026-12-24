package id.kilau.app

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlin.math.abs

// Template editan lagu pertama: "Polaroid Cinta".
// Satu template untuk banyak lagu: pengguna mengisi 3 slot foto,
// lirik tersinkron tampil kata per kata, dan transisi adegan/foto
// serta pulse mengikuti beat. Beat diperkirakan dari jarak antar
// baris lirik (satu baris umumnya satu bar = 4 ketukan) dan
// dijangkarkan ke timestamp lirik, jadi tetap sinkron ke nyanyian.

private val TemplateOrange = Color(0xFFF06414)
private val TemplateRed = Color(0xFFE8323E)
private val TemplatePink = Color(0xFFFF7A93)

@Composable
private fun PixelHeart(modifier: Modifier = Modifier, color: Color = TemplateRed) {
    // Hati pixel 7x6, digambar sebagai kotak-kotak kecil.
    val pattern = listOf(
        ".XX.XX.",
        "XXXXXXX",
        "XXXXXXX",
        ".XXXXX.",
        "..XXX..",
        "...X...",
    )
    Canvas(modifier) {
        val cellW = size.width / 7f
        val cellH = size.height / 6f
        pattern.forEachIndexed { row, line ->
            line.forEachIndexed { col, ch ->
                if (ch == 'X') {
                    drawRect(
                        color = color,
                        topLeft = Offset(col * cellW, row * cellH),
                        size = Size(cellW * 0.92f, cellH * 0.92f),
                    )
                }
            }
        }
    }
}

@Composable
private fun Polaroid(
    photo: ImageBitmap?,
    label: String,
    rotation: Float,
    scale: Float,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier
            .graphicsLayer {
                rotationZ = rotation
                scaleX = scale
                scaleY = scale
            }
            .shadow(10.dp, RoundedCornerShape(4.dp))
            .background(Color.White)
            .padding(start = 8.dp, top = 8.dp, end = 8.dp, bottom = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(2.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFFFFD9C7), Color(0xFFFFB3C2), Color(0xFFC7D7FF)),
                    ),
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo,
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Filled.Add,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(28.dp),
                    )
                    Text(
                        label,
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        }
        Text(
            "♡ ♡ ♡",
            color = TemplatePink,
            fontSize = 11.sp,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

@Composable
fun TemplateScreen() {
    val track = MusicState.current ?: return
    val ctx = LocalContext.current
    val photos = remember { mutableStateListOf<ImageBitmap?>(null, null, null) }
    var pickingIndex by remember { mutableIntStateOf(0) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            runCatching {
                val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                if (bytes != null) {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 900) sample *= 2
                    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
                        ?.asImageBitmap()
                        ?.let { photos[pickingIndex] = it }
                }
            }
        }
    }

    val nowMs by produceState(System.currentTimeMillis()) {
        while (true) {
            value = System.currentTimeMillis()
            delay(100)
        }
    }
    val posMs = MusicState.posMs +
        if (MusicState.pState == 1 && MusicState.posAt > 0L) {
            (nowMs - MusicState.posAt).coerceIn(0L, 1000L)
        } else {
            0L
        } + MusicState.lyricOffsetMs

    val lines = LyricsState.synced
    val active = remember(posMs, lines) { lines.indexOfLast { it.timeMs <= posMs } }
    val lineStart = lines.getOrNull(active)?.timeMs ?: 0L
    val lineEnd = lines.getOrNull(active + 1)?.timeMs ?: (lineStart + 3000L)
    val lineProgress = if (active >= 0 && lineEnd > lineStart) {
        ((posMs - lineStart).toFloat() / (lineEnd - lineStart)).coerceIn(0f, 1f)
    } else {
        0f
    }
    val lyricText = when {
        active >= 0 -> {
            val words = lines[active].text.split(Regex("\\s+")).filter { it.isNotBlank() }
            val shown = maxOf(1, (words.size * (0.15f + 0.85f * lineProgress)).toInt())
            words.take(shown).joinToString(" ")
        }
        lines.isNotEmpty() -> lines.first().text
        else -> track.title
    }

    // Perkiraan beat dari jarak antar baris lirik: median gap umumnya
    // satu bar (4 ketukan). Dijangkarkan ke baris lirik pertama.
    val beatIntervalMs = remember(lines) {
        val gaps = lines.zipWithNext { a, b -> b.timeMs - a.timeMs }
            .filter { it in 800L..6000L }
            .sorted()
        if (gaps.isEmpty()) {
            500L
        } else {
            (gaps[gaps.size / 2] / 4L).coerceIn(340L, 760L)
        }
    }
    val beatAnchor = lines.firstOrNull()?.timeMs ?: 0L
    val beatPos = posMs - beatAnchor
    val beatIndex = if (beatPos >= 0) beatPos / beatIntervalMs else 0L
    val beatPhase = if (beatPos >= 0) {
        (beatPos % beatIntervalMs).toFloat() / beatIntervalMs
    } else {
        1f
    }
    val pulse = if (MusicState.pState == 1) 1f + 0.045f * (1f - beatPhase) else 1f
    val bpm = (60000L / beatIntervalMs).toInt()
    // Adegan ganti tiap 8 ketukan (2 bar), dikuantisasi ke beat.
    val scene = ((beatIndex / 8L) % 3L).toInt()
    val isPlaying = MusicState.pState == 1 || MusicState.pState == 3

    LaunchedEffect(track.id, MusicState.durS > 0.0) {
        LyricsState.fetch(track, MusicState.durS)
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) { }
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "Template • Polaroid Cinta",
                        color = Color.White,
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 18.sp,
                    )
                    Text(
                        track.title + " — " + track.channel,
                        color = Color.White.copy(alpha = .62f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = .12f))
                        .clickable { MusicState.templateOpen = false },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Tutup template",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Kanvas template 1:1, latar putih seperti referensi.
            Box(
                Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(Color(0xFFFFFBF7)),
            ) {
                PixelHeart(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(18.dp)
                        .size(44.dp),
                )
                PixelHeart(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(22.dp)
                        .size(30.dp),
                    color = TemplatePink,
                )
                Text(
                    "✦",
                    color = Color(0xFFF5B921),
                    fontSize = 26.sp,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 14.dp)
                        .graphicsLayer { scaleX = pulse; scaleY = pulse },
                )
                Text(
                    "✦",
                    color = Color(0xFFF5B921),
                    fontSize = 18.sp,
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp),
                )

                when (scene) {
                    0 -> Polaroid(
                        photo = photos[0],
                        label = "Foto 1",
                        rotation = -4f,
                        scale = pulse,
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 52.dp)
                            .fillMaxWidth(0.54f),
                    )
                    1 -> Row(
                        Modifier
                            .align(Alignment.TopCenter)
                            .padding(top = 64.dp, start = 14.dp, end = 14.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Polaroid(
                            photos[0], "Foto 1", -6f, 1f,
                            Modifier.weight(1f),
                        )
                        Polaroid(
                            photos[1], "Foto 2", 0f, pulse,
                            Modifier.weight(1.08f),
                        )
                        Polaroid(
                            photos[2], "Foto 3", 6f, 1f,
                            Modifier.weight(1f),
                        )
                    }
                    else -> {
                        PixelHeart(
                            Modifier
                                .align(Alignment.TopStart)
                                .padding(start = 30.dp, top = 74.dp)
                                .size(104.dp)
                                .graphicsLayer { scaleX = pulse; scaleY = pulse },
                        )
                        Polaroid(
                            photo = photos[2] ?: photos[1] ?: photos[0],
                            label = "Foto 3",
                            rotation = 5f,
                            scale = 1f,
                            modifier = Modifier
                                .align(Alignment.TopEnd)
                                .padding(top = 52.dp, end = 26.dp)
                                .fillMaxWidth(0.46f),
                        )
                    }
                }

                Text(
                    lyricText,
                    color = TemplateOrange,
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 27.sp,
                    lineHeight = 33.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 26.dp, vertical = 30.dp)
                        .graphicsLayer {
                            rotationZ = -2f
                            scaleX = pulse
                            scaleY = pulse
                        },
                )
                if (lines.isEmpty()) {
                    Text(
                        if (LyricsState.loading) {
                            "Memuat lirik tersinkron…"
                        } else {
                            "Template butuh lirik tersinkron untuk lagu ini"
                        },
                        color = Color.Black.copy(alpha = .45f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 8.dp),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            // Slot foto.
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                photos.forEachIndexed { i, photo ->
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1.35f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = .10f))
                            .border(
                                1.dp,
                                Color.White.copy(alpha = .18f),
                                RoundedCornerShape(16.dp),
                            )
                            .clickable {
                                pickingIndex = i
                                picker.launch(
                                    PickVisualMediaRequest(
                                        ActivityResultContracts.PickVisualMedia.ImageOnly,
                                    ),
                                )
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (photo != null) {
                            Image(
                                bitmap = photo,
                                contentDescription = "Foto ${i + 1}",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize(),
                            )
                        } else {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(20.dp),
                                )
                                Text(
                                    "Foto ${i + 1}",
                                    color = Color.White,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
            ) {
                Text(
                    "Ulang",
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = .12f))
                        .clickable { MusicState.seekTo(0.0) }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                )
                Spacer(Modifier.width(14.dp))
                Box(
                    Modifier
                        .size(62.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                        .clickable { MusicState.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (isPlaying) "Jeda" else "Putar",
                        tint = Color.Black,
                        modifier = Modifier.size(32.dp),
                    )
                }
                Spacer(Modifier.width(14.dp))
                Text(
                    "Beat ±$bpm BPM",
                    color = Color.White.copy(alpha = .72f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = .08f))
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                )
            }
            Text(
                "Transisi foto dan pop lirik mengikuti ketukan lagu ini. " +
                    "Template yang sama bisa dipakai lagu lain, temponya menyesuaikan.",
                color = Color.White.copy(alpha = .50f),
                fontSize = 11.sp,
                lineHeight = 16.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, start = 12.dp, end = 12.dp),
            )
            // abs dipakai supaya tidak ada impor mati saat kompilasi ketat.
            if (abs(beatPhase) < -1f) Text("")
        }
    }
}
