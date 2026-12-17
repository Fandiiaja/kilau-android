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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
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
            .padding(horizontal = 12.dp)
            .fillMaxWidth()
            .aspectRatio(4f / 5f)
            .clip(RoundedCornerShape(18.dp))
            .background(Gabsy.Panel)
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
            Icon(KilauIcons.HeartFilled, null, Modifier.size(96.dp), tint = Color.White)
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

    Column(Modifier.fillMaxWidth().padding(bottom = 22.dp)) {
        Row(
            Modifier.clickable { PeopleUi.open(p.authorId) }.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            UserAvatar(p.authorId, shownName, Modifier.size(32.dp))
            Text(
                shownName, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                modifier = Modifier.padding(start = 10.dp).weight(1f),
            )
            Text(agoShort(p.createdAt), fontSize = 12.sp, color = Gabsy.Mute); OwnerMenu(p)
        }
        PostPhoto(bmp, burst) {
            if (!liked) {
                setLike(true)
                popHeart()
            }
            burst = true
        }
        Row(
            Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Icon(
                if (liked) KilauIcons.HeartFilled else KilauIcons.Heart, "Suka",
                Modifier
                    .size(26.dp)
                    .graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .clickable {
                        val v = !liked
                        setLike(v)
                        if (v) popHeart()
                    },
                tint = if (liked) Gabsy.Like else Gabsy.Ink,
            )
            Row(
    Modifier.clickable { CommentUi.post = p },
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(6.dp),
) {
    Icon(KilauIcons.Comment, "Komentar", Modifier.size(26.dp), tint = Gabsy.Ink)
    if (p.comments > 0) Text("${p.comments}", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
           Icon(KilauIcons.Share, "Bagikan", Modifier.size(26.dp).clickable { ShareUi.post = p }, tint = Gabsy.Ink)
            Spacer(Modifier.weight(1f))
            Icon(
                if (saved) KilauIcons.BookmarkFilled else KilauIcons.Bookmark, "Simpan",
                Modifier.size(26.dp).clickable { saved = !saved },
                tint = Gabsy.Ink,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Text("${maxOf(0L, p.likes)} suka", fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
            if (p.caption.isNotBlank()) {
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(shownName) }
                        append(" " + p.caption)
                    },
                    fontSize = 14.sp, modifier = Modifier.padding(top = 4.dp),
                )
            }
        }
    }
}
