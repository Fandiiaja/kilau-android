package id.kilau.app

import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Base64
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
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
    // Foto edge-to-edge tanpa bingkai kartu, seperti feed Instagram:
    // tidak ada panel/border/shadow yang mengganggu di sekelilingnya.
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .background(Gabsy.Raised)
            .pointerInput(Unit) { detectTapGestures(onDoubleTap = { latest() }) },
    ) {
        if (bmp != null) {
            Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        AnimatedVisibility(
            visible = burst,
            modifier = Modifier.align(Alignment.Center),
            enter = scaleIn(initialScale = .4f) + fadeIn(),
            exit = fadeOut(),
        ) {
            Box(
                Modifier
                    .size(88.dp)
                    .clip(CircleShape)
                    .background(Gabsy.AuroraDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(KilauIcons.HeartFilled, null, Modifier.size(48.dp), tint = Gabsy.OnAurora)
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
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Icon(
            icon,
            description,
            Modifier.size(25.dp),
            tint = Gabsy.Ink,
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

    // Tanpa kartu: postingan mengalir flat di feed, dipisah garis tipis.
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { PeopleUi.open(p.authorId) }
                .padding(start = 14.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .border(1.5.dp, Gabsy.Aurora, CircleShape)
                    .padding(2.dp),
            ) {
                UserAvatar(p.authorId, shownName, Modifier.fillMaxSize())
            }
            Column(Modifier.padding(start = 10.dp).weight(1f)) {
                Text(
                    shownName,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(agoShort(p.createdAt), fontSize = 11.sp, color = Gabsy.Mute)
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
            Modifier.padding(start = 8.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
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
        Column(Modifier.padding(start = 14.dp, end = 14.dp, top = 4.dp)) {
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
                    modifier = Modifier.padding(top = 3.dp),
                )
            }
        }
        Spacer(Modifier.height(14.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(Gabsy.Line.copy(alpha = .65f)),
        )
    }
}

// Penampil postingan profil ala Instagram: ketuk foto di grid, lalu
// scroll ke bawah/atas melewati postingan lain milik pengguna itu,
// mulai dari foto yang diketuk.
@Composable
fun ProfilePostsViewer(
    username: String,
    posts: List<FeedPost>,
    startIndex: Int,
    onClose: () -> Unit,
) {
    BackHandler { onClose() }
    val listState = rememberLazyListState(
        initialFirstVisibleItemIndex = startIndex.coerceIn(0, maxOf(0, posts.size - 1)),
    )
    Column(
        Modifier
            .fillMaxSize()
            .background(Gabsy.Bg),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 12.dp, end = 16.dp, top = 12.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(42.dp)
                    .glassPanel(CircleShape, alpha = .90f, shadow = 4.dp)
                    .clickable(onClick = onClose),
                contentAlignment = Alignment.Center,
            ) {
                Text("‹", fontSize = 28.sp, fontWeight = FontWeight.Bold, color = Gabsy.Ink)
            }
            Column(Modifier.padding(start = 12.dp)) {
                Text("Postingan", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                Text(username, color = Gabsy.Mute, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(posts, key = { _, post -> post.id }) { _, post ->
                PostCardV2(post)
            }
        }
    }
}
