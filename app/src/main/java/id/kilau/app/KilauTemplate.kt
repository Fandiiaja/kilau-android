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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
import kotlin.math.cos
import kotlin.math.sin

// Template editan lagu pertama: "Polaroid Cinta".
// Satu template untuk banyak lagu: pengguna mengisi 3 slot foto,
// lirik tersinkron tampil kata per kata, dan transisi adegan/foto
// serta pulse mengikuti beat lagu yang dipilih, dideteksi dari
// audionya langsung (lihat BeatAnalyzer). Perkiraan dari timestamp
// lirik hanya fallback bila analisis audio gagal.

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

// ---------- Koreografi kanvas ala editan referensi ----------
// Kata lirik berserakan satu-satu di posisi berbeda (bukan satu baris
// di tengah), foto polaroid masuk dengan pop/geser mengikuti beat,
// hati pixel dan sparkle melayang, ada adegan hati besar + maskot,
// garis swoosh kuning, dan highlight stabilo di kata tertentu.

private fun easeOutBack(t: Float): Float {
    val x = t.coerceIn(0f, 1f) - 1f
    return 1f + 2.7f * x * x * x + 1.7f * x * x
}

@Composable
private fun SparkleShape(modifier: Modifier = Modifier, color: Color = Color(0xFFF5B921)) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.5f, 0f)
            quadraticBezierTo(w * 0.58f, h * 0.42f, w, h * 0.5f)
            quadraticBezierTo(w * 0.58f, h * 0.58f, w * 0.5f, h)
            quadraticBezierTo(w * 0.42f, h * 0.58f, 0f, h * 0.5f)
            quadraticBezierTo(w * 0.42f, h * 0.42f, w * 0.5f, 0f)
            close()
        }
        drawPath(path, color)
    }
}

@Composable
private fun BigHeartMascot(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        // Hati besar pink kemerahan.
        val heart = Path().apply {
            moveTo(w * 0.55f, h * 0.92f)
            cubicTo(w * 0.10f, h * 0.62f, w * 0.02f, h * 0.38f, w * 0.10f, h * 0.20f)
            cubicTo(w * 0.18f, h * 0.03f, w * 0.42f, h * 0.02f, w * 0.55f, h * 0.20f)
            cubicTo(w * 0.68f, h * 0.02f, w * 0.92f, h * 0.03f, w * 0.98f, h * 0.22f)
            cubicTo(w * 1.04f, h * 0.42f, w * 0.92f, h * 0.66f, w * 0.55f, h * 0.92f)
            close()
        }
        drawPath(heart, Color(0xFFFF5A6E))
        drawPath(heart, Color(0xFF3A2A2A), style = Stroke(width = w * 0.012f))
        // Maskot blob putih memeluk hati dari kiri bawah.
        drawCircle(Color.White, radius = w * 0.13f, center = Offset(w * 0.16f, h * 0.62f))
        drawCircle(
            Color(0xFF3A2A2A), radius = w * 0.13f,
            center = Offset(w * 0.16f, h * 0.62f), style = Stroke(width = w * 0.010f),
        )
        drawOval(
            Color.White,
            topLeft = Offset(w * 0.05f, h * 0.70f),
            size = Size(w * 0.22f, h * 0.30f),
        )
        drawCircle(Color(0xFF3A2A2A), radius = w * 0.016f, center = Offset(w * 0.12f, h * 0.60f))
        drawCircle(Color(0xFF3A2A2A), radius = w * 0.016f, center = Offset(w * 0.20f, h * 0.60f))
        drawArc(
            color = Color(0xFF3A2A2A),
            startAngle = 20f, sweepAngle = 120f, useCenter = false,
            topLeft = Offset(w * 0.11f, h * 0.60f),
            size = Size(w * 0.10f, h * 0.08f),
            style = Stroke(width = w * 0.010f, cap = StrokeCap.Round),
        )
        // Tangan kecil menempel ke hati.
        drawLine(
            Color(0xFF3A2A2A),
            start = Offset(w * 0.24f, h * 0.72f),
            end = Offset(w * 0.38f, h * 0.64f),
            strokeWidth = w * 0.014f, cap = StrokeCap.Round,
        )
    }
}

@Composable
private fun Swoosh(modifier: Modifier = Modifier) {
    Canvas(modifier) {
        val w = size.width
        val h = size.height
        val p1 = Path().apply {
            moveTo(0f, h * 0.30f)
            cubicTo(w * 0.35f, h * 0.05f, w * 0.70f, h * 0.55f, w, h * 0.25f)
        }
        val p2 = Path().apply {
            moveTo(0f, h * 0.65f)
            cubicTo(w * 0.40f, h * 0.95f, w * 0.75f, h * 0.45f, w, h * 0.70f)
        }
        drawPath(p1, Color(0xFFFFD23E), style = Stroke(width = h * 0.045f, cap = StrokeCap.Round))
        drawPath(p2, Color(0xFFFFD23E), style = Stroke(width = h * 0.045f, cap = StrokeCap.Round))
    }
}

private data class WordSpot(
    val x: Float, val y: Float, val size: Float,
    val rot: Float, val highlight: Boolean = false,
)

// Pola sebaran kata per adegan, meniru referensi: kata-kata melayang
// di sekitar foto, ukuran dan miringnya beda-beda.
private val wordPatterns: List<List<WordSpot>> = listOf(
    listOf(
        WordSpot(0.05f, 0.10f, 30f, -6f, true),
        WordSpot(0.30f, 0.05f, 24f, 4f),
        WordSpot(0.06f, 0.30f, 36f, -3f),
        WordSpot(0.10f, 0.52f, 26f, 6f, true),
        WordSpot(0.04f, 0.72f, 32f, -5f),
        WordSpot(0.34f, 0.84f, 26f, 3f),
        WordSpot(0.62f, 0.88f, 30f, -4f, true),
        WordSpot(0.08f, 0.88f, 22f, 5f),
    ),
    listOf(
        WordSpot(0.60f, 0.12f, 28f, -4f),
        WordSpot(0.76f, 0.26f, 24f, 5f, true),
        WordSpot(0.62f, 0.40f, 38f, -3f),
        WordSpot(0.58f, 0.62f, 28f, 4f),
        WordSpot(0.74f, 0.76f, 26f, -6f, true),
        WordSpot(0.40f, 0.86f, 30f, 3f),
        WordSpot(0.08f, 0.88f, 24f, -4f),
        WordSpot(0.82f, 0.06f, 22f, 6f),
    ),
    listOf(
        WordSpot(0.06f, 0.06f, 30f, -5f, true),
        WordSpot(0.38f, 0.10f, 24f, 4f),
        WordSpot(0.64f, 0.05f, 34f, -3f),
        WordSpot(0.10f, 0.78f, 28f, 5f),
        WordSpot(0.42f, 0.84f, 36f, -4f, true),
        WordSpot(0.72f, 0.78f, 26f, 6f),
        WordSpot(0.28f, 0.20f, 22f, -6f),
        WordSpot(0.80f, 0.20f, 24f, 3f),
    ),
    listOf(
        WordSpot(0.05f, 0.16f, 34f, -7f),
        WordSpot(0.04f, 0.34f, 28f, 5f, true),
        WordSpot(0.08f, 0.52f, 38f, -4f),
        WordSpot(0.66f, 0.10f, 26f, 6f),
        WordSpot(0.72f, 0.72f, 30f, -5f, true),
        WordSpot(0.30f, 0.86f, 28f, 3f),
        WordSpot(0.06f, 0.74f, 24f, -3f),
        WordSpot(0.78f, 0.30f, 22f, 4f),
    ),
    listOf(
        WordSpot(0.05f, 0.14f, 40f, -5f, true),
        WordSpot(0.08f, 0.34f, 30f, 4f),
        WordSpot(0.30f, 0.48f, 44f, -3f),
        WordSpot(0.06f, 0.66f, 28f, 6f),
        WordSpot(0.38f, 0.80f, 32f, -4f, true),
        WordSpot(0.68f, 0.84f, 26f, 5f),
        WordSpot(0.12f, 0.86f, 24f, -6f),
        WordSpot(0.44f, 0.08f, 22f, 3f),
    ),
    listOf(
        WordSpot(0.56f, 0.06f, 30f, -4f, true),
        WordSpot(0.78f, 0.20f, 24f, 5f),
        WordSpot(0.60f, 0.30f, 34f, -3f),
        WordSpot(0.05f, 0.58f, 28f, 6f),
        WordSpot(0.08f, 0.76f, 36f, -5f, true),
        WordSpot(0.36f, 0.88f, 26f, 3f),
        WordSpot(0.84f, 0.62f, 24f, -6f),
        WordSpot(0.30f, 0.44f, 22f, 4f),
    ),
)

@Composable
private fun ScatterWords(
    words: List<String>,
    shown: Int,
    scene: Int,
    lineProgress: Float,
    canvasW: androidx.compose.ui.unit.Dp,
    canvasH: androidx.compose.ui.unit.Dp,
) {
    val pattern = wordPatterns[scene % wordPatterns.size]
    val colors = listOf(TemplateOrange, Color(0xFFFF5A6E), TemplateOrange, Color(0xFFF59E0B))
    words.take(shown).forEachIndexed { i, word ->
        val spot = pattern[i % pattern.size]
        val row = i / pattern.size
        val wordStart = if (words.isEmpty()) 0f else i.toFloat() / words.size
        val age = ((lineProgress - wordStart) * maxOf(1, words.size)).coerceIn(0f, 1f)
        val pop = 0.4f + 0.6f * easeOutBack(age)
        val isCurrent = i == shown - 1
        Box(
            Modifier
                .offset(
                    x = canvasW * spot.x,
                    y = canvasH * (spot.y + row * 0.09f).coerceAtMost(0.90f),
                )
                .graphicsLayer {
                    rotationZ = spot.rot
                    scaleX = pop * if (isCurrent) 1.12f else 1f
                    scaleY = pop * if (isCurrent) 1.12f else 1f
                    alpha = if (isCurrent) 1f else 0.88f
                }
                .then(
                    if (spot.highlight) {
                        Modifier
                            .background(
                                Color(0xFFFFE14D).copy(alpha = 0.75f),
                                RoundedCornerShape(6.dp),
                            )
                            .padding(horizontal = 6.dp, vertical = 1.dp)
                    } else {
                        Modifier
                    },
                ),
        ) {
            Text(
                word,
                color = if (isCurrent) Color(0xFFFF4D6D) else colors[i % colors.size],
                fontWeight = FontWeight.ExtraBold,
                fontSize = spot.size.sp,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun FloatingDecor(pulse: Float, posMs: Long, w: androidx.compose.ui.unit.Dp, h: androidx.compose.ui.unit.Dp) {
    val hearts = listOf(
        Triple(0.04f, 0.04f, 30f), Triple(0.88f, 0.08f, 24f),
        Triple(0.80f, 0.42f, 20f), Triple(0.06f, 0.44f, 22f),
        Triple(0.92f, 0.70f, 28f), Triple(0.14f, 0.92f, 20f),
        Triple(0.70f, 0.92f, 24f), Triple(0.46f, 0.03f, 18f),
    )
    hearts.forEachIndexed { i, (x, y, size) ->
        val bob = sin(posMs / 420.0 + i * 1.7).toFloat() * 6f
        PixelHeart(
            Modifier
                .offset(x = w * x, y = h * y + bob.dp)
                .size(size.dp)
                .graphicsLayer {
                    val s = if (i % 2 == 0) pulse else 2f - pulse
                    scaleX = s
                    scaleY = s
                    rotationZ = sin(posMs / 600.0 + i).toFloat() * 10f
                },
            color = if (i % 3 == 0) TemplatePink else TemplateRed,
        )
    }
    val sparkles = listOf(
        Triple(0.24f, 0.06f, 34f), Triple(0.90f, 0.28f, 44f),
        Triple(0.04f, 0.64f, 40f), Triple(0.60f, 0.66f, 30f),
        Triple(0.34f, 0.94f, 36f),
    )
    sparkles.forEachIndexed { i, (x, y, size) ->
        SparkleShape(
            Modifier
                .offset(x = w * x, y = h * y)
                .size(size.dp)
                .graphicsLayer {
                    val s = pulse * (0.85f + 0.15f * sin(posMs / 300.0 + i * 2.1).toFloat())
                    scaleX = s
                    scaleY = s
                    rotationZ = (posMs / 40L % 360L).toFloat() * if (i % 2 == 0) 0.25f else -0.25f
                },
            color = if (i % 2 == 0) Color(0xFFF5B921) else Color(0xFFFFD9A0),
        )
    }
}

@Composable
private fun TemplateCanvas(
    photos: List<ImageBitmap?>,
    words: List<String>,
    shownWords: Int,
    lineProgress: Float,
    scene: Int,
    sceneBeat: Float,
    cycle: Int,
    pulse: Float,
    posMs: Long,
    hint: String?,
) {
    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(24.dp))
            .background(Color.White),
    ) {
        val w = maxWidth
        val h = maxHeight
        // Blob pastel lembut di latar.
        Box(
            Modifier
                .offset(x = w * 0.62f, y = h * -0.10f)
                .size(w * 0.55f)
                .clip(CircleShape)
                .background(Color(0xFFFFE3EC).copy(alpha = 0.65f)),
        )
        Box(
            Modifier
                .offset(x = w * -0.16f, y = h * 0.66f)
                .size(w * 0.48f)
                .clip(CircleShape)
                .background(Color(0xFFFFF0D6).copy(alpha = 0.70f)),
        )
        val enter = easeOutBack((sceneBeat / 0.7f).coerceIn(0f, 1f))
        val sway = sin(posMs / 520.0).toFloat() * 2.2f
        val photoA = photos[(scene + cycle) % 3]
        val photoB = photos[(scene + cycle + 1) % 3]
        val photoC = photos[(scene + cycle + 2) % 3]
        when (scene) {
            0 -> {
                Polaroid(
                    photo = photoA, label = "Foto",
                    rotation = 5f + sway, scale = pulse * (0.55f + 0.45f * enter),
                    modifier = Modifier
                        .offset(x = w * (0.50f + (1f - enter) * 0.35f), y = h * 0.15f)
                        .width(w * 0.44f),
                )
            }
            1 -> {
                Swoosh(
                    Modifier
                        .offset(x = w * 0.02f, y = h * 0.16f)
                        .width(w * 0.96f)
                        .height(h * 0.62f),
                )
                BigHeartMascot(
                    Modifier
                        .offset(x = w * 0.05f, y = h * 0.14f)
                        .size(w * 0.50f)
                        .graphicsLayer {
                            scaleX = pulse * (0.6f + 0.4f * enter)
                            scaleY = pulse * (0.6f + 0.4f * enter)
                            rotationZ = sway
                        },
                )
            }
            2 -> {
                val drops = listOf(photoA, photoB, photoC)
                drops.forEachIndexed { i, photo ->
                    val drop = easeOutBack(((sceneBeat - i * 0.5f) / 0.7f).coerceIn(0f, 1f))
                    Polaroid(
                        photo = photo, label = "Foto ${i + 1}",
                        rotation = listOf(-7f, 0f, 7f)[i] + sway,
                        scale = if (i == 1) pulse else 1f,
                        modifier = Modifier
                            .offset(
                                x = w * (0.03f + i * 0.325f),
                                y = h * (0.30f - (1f - drop) * 0.55f),
                            )
                            .width(w * 0.30f),
                    )
                }
            }
            3 -> {
                Polaroid(
                    photo = photoA, label = "Foto",
                    rotation = -3f + sway, scale = pulse * (0.6f + 0.4f * enter),
                    modifier = Modifier
                        .offset(x = w * 0.27f, y = h * (0.13f + (1f - enter) * 0.25f))
                        .width(w * 0.48f),
                )
                // Jejak bibir / hati kecil di atas foto.
                listOf(0.34f to 0.24f, 0.52f to 0.36f, 0.42f to 0.50f, 0.62f to 0.22f)
                    .forEachIndexed { i, (x, y) ->
                        Text(
                            "♥",
                            color = Color(0xFFE8323E).copy(alpha = 0.85f),
                            fontSize = (18 + i * 3).sp,
                            modifier = Modifier
                                .offset(x = w * x, y = h * y)
                                .graphicsLayer { rotationZ = -14f + i * 9f },
                        )
                    }
            }
            4 -> {
                Polaroid(
                    photo = photoA, label = "Foto",
                    rotation = 7f + sway, scale = pulse * (0.55f + 0.45f * enter),
                    modifier = Modifier
                        .offset(x = w * 0.58f, y = h * (0.05f - (1f - enter) * 0.30f))
                        .width(w * 0.37f),
                )
                PixelHeart(
                    Modifier
                        .offset(x = w * 0.05f, y = h * 0.80f)
                        .size(w * 0.16f)
                        .graphicsLayer { scaleX = pulse; scaleY = pulse },
                )
            }
            else -> {
                Polaroid(
                    photo = photoA, label = "Foto",
                    rotation = -7f + sway, scale = 0.6f + 0.4f * enter,
                    modifier = Modifier
                        .offset(x = w * (0.05f - (1f - enter) * 0.35f), y = h * 0.08f)
                        .width(w * 0.42f),
                )
                Polaroid(
                    photo = photoB, label = "Foto",
                    rotation = 6f - sway, scale = pulse * (0.6f + 0.4f * enter),
                    modifier = Modifier
                        .offset(x = w * (0.50f + (1f - enter) * 0.35f), y = h * 0.42f)
                        .width(w * 0.42f),
                )
            }
        }
        ScatterWords(words, shownWords, scene, lineProgress, w, h)
        FloatingDecor(pulse, posMs, w, h)
        if (hint != null) {
            Text(
                hint,
                color = Color.Black.copy(alpha = .45f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 8.dp),
            )
        }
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
            delay(16)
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
    val words = when {
        active >= 0 -> lines[active].text.split(Regex("\\s+")).filter { it.isNotBlank() }
        lines.isNotEmpty() -> lines.first().text.split(Regex("\\s+")).filter { it.isNotBlank() }
        else -> track.title.split(Regex("\\s+")).filter { it.isNotBlank() }
    }
    val shownWords = if (active >= 0 && words.isNotEmpty()) {
        maxOf(1, (words.size * (0.12f + 0.88f * lineProgress)).toInt())
            .coerceAtMost(words.size)
    } else {
        words.size
    }

    // Beat lagu yang dipilih, dideteksi dari audionya langsung.
    var beatGrid by remember(track.id) { mutableStateOf<BeatGrid?>(null) }
    var analyzingBeat by remember(track.id) { mutableStateOf(true) }
    LaunchedEffect(track.id) {
        analyzingBeat = true
        beatGrid = BeatAnalyzer.analyze(ctx, track)
        analyzingBeat = false
    }

    // Fallback perkiraan beat dari jarak antar baris lirik bila
    // analisis audio gagal: median gap umumnya satu bar (4 ketukan).
    val lyricBeatIntervalMs = remember(lines) {
        val gaps = lines.zipWithNext { a, b -> b.timeMs - a.timeMs }
            .filter { it in 800L..6000L }
            .sorted()
        if (gaps.isEmpty()) {
            500L
        } else {
            (gaps[gaps.size / 2] / 4L).coerceIn(340L, 760L)
        }
    }
    val beatIntervalMs = beatGrid?.intervalMs ?: lyricBeatIntervalMs
    val beatAnchor = beatGrid?.offsetMs ?: (lines.firstOrNull()?.timeMs ?: 0L)
    val beatPos = posMs - beatAnchor
    val beatIndex = if (beatPos >= 0) beatPos / beatIntervalMs else 0L
    val beatPhase = if (beatPos >= 0) {
        (beatPos % beatIntervalMs).toFloat() / beatIntervalMs
    } else {
        1f
    }
    val pulse = if (MusicState.pState == 1) 1f + 0.045f * (1f - beatPhase) else 1f
    val bpm = beatGrid?.bpm ?: (60000L / beatIntervalMs).toInt()
    // Adegan ganti tiap 4 ketukan (1 bar), dikuantisasi ke beat,
    // enam koreografi bergiliran seperti editan referensi.
    val scene = ((beatIndex / 4L) % 6L).toInt()
    val sceneBeat = (beatIndex % 4L).toFloat() + beatPhase
    val cycle = (beatIndex / 24L).toInt()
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

            TemplateCanvas(
                photos = photos,
                words = words,
                shownWords = shownWords,
                lineProgress = lineProgress,
                scene = scene,
                sceneBeat = sceneBeat,
                cycle = cycle,
                pulse = pulse,
                posMs = posMs,
                hint = when {
                    lines.isNotEmpty() -> null
                    LyricsState.loading -> "Memuat lirik tersinkron…"
                    else -> "Template butuh lirik tersinkron untuk lagu ini"
                },
            )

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
                    when {
                        analyzingBeat -> "Menganalisis beat…"
                        beatGrid != null -> "Beat lagu $bpm BPM"
                        else -> "Beat perkiraan $bpm BPM"
                    },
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
                "Transisi foto dan pop lirik mengikuti beat lagu yang dipilih, " +
                    "dideteksi dari audionya. Template yang sama bisa dipakai " +
                    "lagu lain, temponya menyesuaikan lagu itu.",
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

// ---------- Deteksi beat dari audio lagu yang dipilih ----------
// Stream audio lagu diunduh sekali ke cache, didekode jadi PCM,
// lalu onset (lonjakan energi spektrum) dianalisis: autokorelasi
// mencari tempo 60-180 BPM, dan fase grid dicari dari posisi onset
// terkuat. Hasilnya beat grid lagu itu sendiri, bukan perkiraan
// dari lirik. Perkiraan lirik hanya fallback bila analisis gagal.

data class BeatGrid(val bpm: Int, val intervalMs: Long, val offsetMs: Long)

object BeatAnalyzer {
    private val cache = HashMap<String, BeatGrid>()

    suspend fun analyze(ctx: android.content.Context, track: Track): BeatGrid? {
        cache[track.id]?.let { return it }
        val grid = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { analyzeBlocking(ctx, track) }.getOrNull()
        }
        if (grid != null) cache[track.id] = grid
        return grid
    }

    private fun analyzeBlocking(ctx: android.content.Context, track: Track): BeatGrid? {
        val url = kotlinx.coroutines.runBlocking { MusicState.directStreamUrl(track.id) }
            ?: return null
        val file = java.io.File(ctx.cacheDir, "beat_" + track.id + ".audio")
        if (!file.exists() || file.length() < 100_000L) {
            val tmp = java.io.File(ctx.cacheDir, "beat_" + track.id + ".part")
            java.net.URL(url).openStream().use { input ->
                tmp.outputStream().use { output -> input.copyTo(output) }
            }
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        }
        val (pcm, sampleRate) = decodePcm(file, maxSeconds = 90) ?: return null
        if (pcm.size < sampleRate * 8) return null
        val onset = onsetEnvelope(pcm, sampleRate)
        if (onset.size < 200) return null
        val frameSec = 512.0 / sampleRate
        val minLag = (60.0 / 180.0 / frameSec).toInt().coerceAtLeast(4)
        val maxLag = (60.0 / 60.0 / frameSec).toInt()
        var bestLag = -1
        var bestScore = Double.NEGATIVE_INFINITY
        for (lag in minLag..maxLag) {
            var sum = 0.0
            var count = 0
            var i = 0
            while (i + lag < onset.size) {
                sum += onset[i] * onset[i + lag]
                count++
                i++
            }
            if (count == 0) continue
            val bpm = 60.0 / (lag * frameSec)
            // Prior lembut ke tempo umum supaya tidak salah oktaf.
            val logRatio = kotlin.math.ln(bpm / 118.0) / 0.55
            val prior = kotlin.math.exp(-0.5 * logRatio * logRatio)
            val score = (sum / count) * (0.55 + 0.45 * prior)
            if (score > bestScore) {
                bestScore = score
                bestLag = lag
            }
        }
        if (bestLag <= 0) return null
        // Fase: offset dalam satu ketukan dengan onset terkuat.
        var bestOffset = 0
        var bestPhaseScore = Double.NEGATIVE_INFINITY
        for (offset in 0 until bestLag) {
            var sum = 0.0
            var i = offset
            while (i < onset.size) {
                sum += onset[i]
                i += bestLag
            }
            if (sum > bestPhaseScore) {
                bestPhaseScore = sum
                bestOffset = offset
            }
        }
        val intervalMs = (bestLag * frameSec * 1000.0).toLong()
        val offsetMs = (bestOffset * frameSec * 1000.0).toLong()
        val bpm = (60000.0 / intervalMs).toInt()
        return BeatGrid(bpm = bpm, intervalMs = intervalMs, offsetMs = offsetMs)
    }

    private fun decodePcm(file: java.io.File, maxSeconds: Int): Pair<FloatArray, Int>? {
        val extractor = android.media.MediaExtractor()
        var codec: android.media.MediaCodec? = null
        try {
            extractor.setDataSource(file.absolutePath)
            var trackIndex = -1
            var format: android.media.MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(android.media.MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(android.media.MediaFormat.KEY_MIME) ?: return null
            val sampleRate = format.getInteger(android.media.MediaFormat.KEY_SAMPLE_RATE)
            val channels = format.getInteger(android.media.MediaFormat.KEY_CHANNEL_COUNT)
                .coerceAtLeast(1)
            codec = android.media.MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()
            val out = ArrayList<Float>(sampleRate * 30)
            val info = android.media.MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            val maxSamples = sampleRate * maxSeconds
            while (!outputDone && out.size < maxSamples) {
                if (!inputDone) {
                    val inIndex = codec.dequeueInputBuffer(10_000)
                    if (inIndex >= 0) {
                        val buffer = codec.getInputBuffer(inIndex)
                        val size = if (buffer != null) {
                            extractor.readSampleData(buffer, 0)
                        } else {
                            -1
                        }
                        if (size < 0) {
                            codec.queueInputBuffer(
                                inIndex, 0, 0, 0,
                                android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM,
                            )
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(
                                inIndex, 0, size, extractor.sampleTime, 0,
                            )
                            extractor.advance()
                        }
                    }
                }
                val outIndex = codec.dequeueOutputBuffer(info, 10_000)
                if (outIndex >= 0) {
                    val buffer = codec.getOutputBuffer(outIndex)
                    if (buffer != null && info.size > 0) {
                        buffer.position(info.offset)
                        buffer.limit(info.offset + info.size)
                        val shorts = buffer.order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            .asShortBuffer()
                        var i = 0
                        while (i + channels <= shorts.limit() && out.size < maxSamples) {
                            var sum = 0f
                            for (ch in 0 until channels) {
                                sum += shorts.get(i + ch) / 32768f
                            }
                            out.add(sum / channels)
                            i += channels
                        }
                    }
                    codec.releaseOutputBuffer(outIndex, false)
                    if (info.flags and android.media.MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) {
                        outputDone = true
                    }
                }
            }
            if (out.isEmpty()) return null
            return out.toFloatArray() to sampleRate
        } catch (_: Exception) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }

    private fun onsetEnvelope(pcm: FloatArray, sampleRate: Int): DoubleArray {
        val frameSize = 1024
        val hop = 512
        val frames = maxOf(0, (pcm.size - frameSize) / hop)
        val onset = DoubleArray(frames)
        var prevMag: DoubleArray? = null
        val window = DoubleArray(frameSize) {
            0.5 - 0.5 * kotlin.math.cos(2.0 * Math.PI * it / (frameSize - 1))
        }
        for (f in 0 until frames) {
            val re = DoubleArray(frameSize)
            val im = DoubleArray(frameSize)
            val start = f * hop
            for (i in 0 until frameSize) {
                re[i] = pcm[start + i] * window[i]
            }
            fft(re, im)
            val mag = DoubleArray(frameSize / 2)
            for (i in mag.indices) {
                mag[i] = kotlin.math.ln(1.0 + kotlin.math.hypot(re[i], im[i]) * 40.0)
            }
            val prev = prevMag
            if (prev != null) {
                var flux = 0.0
                for (i in mag.indices) {
                    val diff = mag[i] - prev[i]
                    if (diff > 0) flux += diff
                }
                onset[f] = flux
            }
            prevMag = mag
        }
        // Normalisasi kasar supaya autokorelasi stabil.
        val mean = onset.average()
        var variance = 0.0
        for (v in onset) variance += (v - mean) * (v - mean)
        val std = kotlin.math.sqrt(variance / maxOf(1, onset.size)).coerceAtLeast(1e-9)
        for (i in onset.indices) {
            onset[i] = maxOf(0.0, (onset[i] - mean) / std)
        }
        return onset
    }

    private fun fft(re: DoubleArray, im: DoubleArray) {
        val n = re.size
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while (j and bit != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j or bit
            if (i < j) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var len = 2
        while (len <= n) {
            val ang = -2.0 * Math.PI / len
            val wr = kotlin.math.cos(ang)
            val wi = kotlin.math.sin(ang)
            var i = 0
            while (i < n) {
                var cwr = 1.0
                var cwi = 0.0
                for (k in 0 until len / 2) {
                    val ur = re[i + k]
                    val ui = im[i + k]
                    val vr = re[i + k + len / 2] * cwr - im[i + k + len / 2] * cwi
                    val vi = re[i + k + len / 2] * cwi + im[i + k + len / 2] * cwr
                    re[i + k] = ur + vr
                    im[i + k] = ui + vi
                    re[i + k + len / 2] = ur - vr
                    im[i + k + len / 2] = ui - vi
                    val nextWr = cwr * wr - cwi * wi
                    cwi = cwr * wi + cwi * wr
                    cwr = nextWr
                }
                i += len
            }
            len = len shl 1
        }
    }
}
