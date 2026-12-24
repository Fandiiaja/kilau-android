package id.kilau.app

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Base64
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private fun agoShort(d: Date?): String =
    if (d == null) "baru saja"
    else DateUtils.getRelativeTimeSpanString(
        d.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_RELATIVE,
    ).toString()

@Composable
private fun rememberPostBitmap(image: String): ImageBitmap? {
    val bmp by produceState<ImageBitmap?>(null, image) {
        value = withContext(Dispatchers.Default) {
            runCatching {
                val b = Base64.decode(image, Base64.NO_WRAP)
                BitmapFactory.decodeByteArray(b, 0, b.size)?.asImageBitmap()
            }.getOrNull()
        }
    }
    return bmp
}

@Composable
private fun PostPhoto(bmp: ImageBitmap?, burst: Boolean, onDoubleTap: () -> Unit) {
    val latest by rememberUpdatedState(onDoubleTap)
    Box(
        Modifier
            .padding(horizontal = 10.dp)
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .clip(RoundedCornerShape(23.dp))
            .background(
                Brush.linearGradient(
                    listOf(
                        Gabsy.Accent.copy(alpha = .28f),
                        Gabsy.Accent2.copy(alpha = .20f),
                        Gabsy.Accent3.copy(alpha = .22f),
                    ),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = .10f), RoundedCornerShape(23.dp))
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latest() }) },
    ) {
        if (bmp != null) {
            Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        // Vignette bawah yang sangat tipis membuat foto terasa menyatu
        // dengan kartu tanpa menggelapkan isi foto.
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color.Transparent, Color.Black.copy(alpha = .16f)),
                    ),
                ),
        )
        AnimatedVisibility(
            visible = burst,
            modifier = Modifier.align(Alignment.Center),
            enter = scaleIn(initialScale = .4f) + fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .size(112.dp)
                    .clip(CircleShape)
                    .background(Gabsy.AuroraDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KilauIcons.HeartFilled, null, Modifier.size(64.dp), tint = Gabsy.OnAurora)
            }
        }
    }
}

@Composable
private fun PostAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    active: Boolean = false,
    count: Long? = null,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(
                if (active) Gabsy.Like.copy(alpha = .13f)
                else Gabsy.Raised.copy(alpha = if (Gabsy.dark) .62f else .72f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Icon(
            icon,
            description,
            Modifier.size(22.dp),
            tint = if (active) Gabsy.Like else Gabsy.Ink,
        )
        if (count != null && count > 0) {
            Text(count.toString(), fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
fun PostCardV2(p: FeedPost) {
    val liked by rememberLiked(p.id)
    var saved by remember { mutableStateOf(false) }
    var burst by remember { mutableStateOf(false) }
    val pop = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val bmp = rememberPostBitmap(p.image)
    val shownName = displayNameOf(p.authorId, p.author)

    fun setLike(v: Boolean) {
        scope.launch { runCatching { setLiked(p.id, v) } }
    }
    fun popHeart() {
        scope.launch {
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

    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp)
            .padding(bottom = 18.dp)
            .glassPanel(RoundedCornerShape(29.dp), alpha = .94f, shadow = 7.dp)
            .padding(bottom = 16.dp),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { PeopleUi.open(p.authorId) }
                .padding(start = 14.dp, end = 8.dp, top = 13.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .border(2.dp, Gabsy.Aurora, CircleShape)
                    .padding(2.5.dp),
            ) {
                UserAvatar(p.authorId, shownName, Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = 11.dp).weight(1f)) {
                Text(
                    shownName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(agoShort(p.createdAt), fontSize = 12.sp, color = Gabsy.Mute)
            }
            OwnerMenu(p)
        }
        PostPhoto(bmp, burst) {
            if (!liked) {
                setLike(true)
                popHeart()
            }
            burst = true
        }
        Row(
            Modifier.padding(start = 14.dp, end = 14.dp, top = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(Modifier.graphicsLayer { scaleX = pop.value; scaleY = pop.value }) {
                PostAction(
                    if (liked) KilauIcons.HeartFilled else KilauIcons.Heart,
                    "Suka",
                    active = liked,
                    count = maxOf(0L, p.likes),
                ) {
                    val v = !liked
                    setLike(v)
                    if (v) popHeart()
                }
            }
            PostAction(
                KilauIcons.Comment,
                "Komentar",
                count = if (p.comments > 0) p.comments.toLong() else null,
            ) { CommentUi.post = p }
            PostAction(KilauIcons.Share, "Bagikan") { ShareUi.post = p }
            Spacer(Modifier.weight(1f))
            PostAction(
                if (saved) KilauIcons.BookmarkFilled else KilauIcons.Bookmark,
                "Simpan",
                active = saved,
            ) { saved = !saved }
        }
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
            Text(
                "${maxOf(0L, p.likes)} suka",
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
            if (p.caption.isNotBlank()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = Gabsy.Accent)) {
                            append(shownName)
                        }
                        append("  " + p.caption)
                    },
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
