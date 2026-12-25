package id.kilau.app

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shuffle
import androidx.compose.material.icons.filled.Refresh
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.lazy.items
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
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
    // mqdefault: kecil, cepat, dan hampir selalu sudah ada di cache.
    val bmp = rememberThumb(t.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(21.dp))
            .background(
                if (selected) Gabsy.Accent.copy(alpha = if (Gabsy.dark) .20f else .11f)
                else Gabsy.Panel.copy(alpha = .88f),
            )
            .border(
                1.dp,
                if (selected) Gabsy.Aurora else Brush.linearGradient(listOf(Gabsy.Edge, Gabsy.Edge)),
                RoundedCornerShape(21.dp),
            )
            .clickable(onClick = onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(width = 92.dp, height = 54.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Gabsy.Raised),
        ) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            if (selected) {
                Box(
                    Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                        .clip(RoundedCornerShape(50))
                        .background(Gabsy.Aurora)
                        .padding(horizontal = 7.dp, vertical = 3.dp),
                ) {
                    Text("Diputar", color = Gabsy.OnAurora, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                t.title,
                fontSize = 14.sp,
                lineHeight = 18.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                color = if (selected) Gabsy.Accent else Gabsy.Ink,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                t.channel,
                fontSize = 12.sp,
                color = Gabsy.Mute,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            Modifier
                .size(38.dp)
                .clip(CircleShape)
                .background(if (selected) Gabsy.AuroraDiagonal else Brush.linearGradient(listOf(Gabsy.Raised, Gabsy.Raised))),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow,
                contentDescription = "Putar",
                tint = if (selected) Gabsy.OnAurora else Gabsy.Accent,
                modifier = Modifier.size(21.dp),
            )
        }
    }
}

// Baris lagu ringkas untuk pratinjau di beranda.
@Composable
private fun TrackRowCompact(t: Track, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .glassPanel(RoundedCornerShape(20.dp), alpha = .90f, shadow = 4.dp)
            .clickable(onClick = onClick)
            .padding(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(52.dp).clip(RoundedCornerShape(15.dp)).background(Gabsy.Raised)) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.padding(start = 12.dp).weight(1f)) {
            Text(
                t.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Text(
                t.channel, fontSize = 12.sp, color = Gabsy.Mute,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        Box(
            Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(Gabsy.Accent.copy(alpha = if (Gabsy.dark) .22f else .12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Filled.PlayArrow, contentDescription = "Putar",
                tint = Gabsy.Accent, modifier = Modifier.size(20.dp),
            )
        }
    }
}

// Kartu lagu untuk rak horizontal beranda.
@Composable
private fun TrackCard(t: Track, onClick: () -> Unit) {
    val bmp = rememberThumb(t.thumb.replace("mqdefault", "hqdefault"))
    Column(
        Modifier
            .width(154.dp)
            .glassPanel(RoundedCornerShape(23.dp), alpha = .92f, shadow = 5.dp)
            .clickable(onClick = onClick)
            .padding(8.dp),
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(17.dp))
                .background(Gabsy.Raised),
        ) {
            if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(8.dp)
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(Gabsy.AuroraDiagonal)
                    .border(1.dp, Color.White.copy(alpha = .35f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, "Putar", tint = Gabsy.OnAurora, modifier = Modifier.size(19.dp))
            }
        }
        Text(
            t.title, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp, end = 3.dp, top = 9.dp),
        )
        Text(
            t.channel, fontSize = 12.sp, color = Gabsy.Mute,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 3.dp, end = 3.dp, top = 2.dp, bottom = 3.dp),
        )
    }
}

@Composable
private fun CollageTile(t: Track) {
    val bmp = rememberThumb(t.thumb)
    Box(Modifier.size(58.dp).background(Color.White.copy(alpha = .18f))) {
        if (bmp != null) Image(bmp, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

// Kartu utama beranda: kolase 2x2 di atas gradasi aurora + tombol putar besar.
@Composable
private fun HeroCard(s: Shelf) {
    if (s.tracks.isEmpty()) return
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(30.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF2B2B2B), Color(0xFF111111), Color(0xFF000000)),
                ),
            )
            .border(1.dp, Color.White.copy(alpha = .22f), RoundedCornerShape(30.dp))
            .clickable { MusicState.play(s.tracks, 0) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .size(116.dp)
                .clip(RoundedCornerShape(20.dp))
                .border(1.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(20.dp)),
        ) {
            val four = s.tracks.take(4)
            Column {
                Row { for (t in four.take(2)) CollageTile(t) }
                Row { for (t in four.drop(2).take(2)) CollageTile(t) }
            }
        }
        Column(Modifier.weight(1f).padding(start = 15.dp)) {
            Text(
                "MIX HARI INI",
                color = Color.White.copy(alpha = .78f),
                fontSize = 10.sp,
                fontWeight = FontWeight.ExtraBold,
                letterSpacing = 1.4.sp,
            )
            Text(
                s.title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 20.sp,
                lineHeight = 24.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp),
            )
            Text(
                "${s.tracks.size} lagu • pas buat sekarang",
                fontSize = 12.sp,
                color = Color.White.copy(alpha = .82f),
                modifier = Modifier.padding(top = 5.dp),
            )
            Row(
                Modifier
                    .padding(top = 12.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Color.White)
                    .clickable { MusicState.play(s.tracks, 0) }
                    .padding(horizontal = 13.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = Color.Black, modifier = Modifier.size(18.dp))
                Text("Putar mix", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
    }
}

@Composable
private fun SectionHeader(text: String) {
    Row(
        Modifier.padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(24.dp)
                .clip(RoundedCornerShape(50))
                .background(Gabsy.Aurora),
        )
        Text(
            text,
            fontSize = 19.sp,
            fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.padding(start = 10.dp),
        )
    }
}

@Composable
private fun ShelfSection(s: Shelf) {
    Column(Modifier.fillMaxWidth()) {
        SectionHeader(s.title)
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(s.tracks, key = { it.id }) { t ->
                TrackCard(t) { MusicState.playTrack(t) }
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

// Beranda: kartu Mix besar, pratinjau "Putar cepat", lalu rak-rak genre.
@Composable
private fun MusicEmptyState(text: String) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 18.dp, vertical = 24.dp)
            .glassPanel(RoundedCornerShape(28.dp), alpha = .92f, shadow = 6.dp)
            .padding(horizontal = 26.dp, vertical = 34.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Gabsy.AuroraDiagonal),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.PlayArrow, null, tint = Gabsy.OnAurora, modifier = Modifier.size(30.dp))
            }
            Text(
                text,
                color = Gabsy.Mute,
                textAlign = TextAlign.Center,
                fontSize = 14.sp,
                lineHeight = 21.sp,
                modifier = Modifier.padding(top = 16.dp),
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HomeTab(modifier: Modifier) {
    val shelves = MusicState.shelves
    val scope = rememberCoroutineScope()
    val ctx = LocalContext.current
    // Baca tick update supaya banner izin Dynamic Island hilang
    // sendiri setelah pengguna kembali dari pengaturan izin.
    @Suppress("UNUSED_EXPRESSION") UpdateState.tick
    val islandAllowed = remember(UpdateState.tick) { Settings.canDrawOverlays(ctx) }
    if (MusicState.loading && shelves.isEmpty()) {
        Box(modifier.fillMaxWidth().padding(40.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = Gabsy.Accent)
        }
    } else if (shelves.isEmpty()) {
        Box(modifier.fillMaxWidth()) {
            MusicEmptyState("Rak lagu belum termuat. Ketuk ikon kaca pembesar untuk mencari lagu.")
        }
    } else {
        // Tarik ke bawah untuk refresh: beranda dimuat ulang dengan
        // benih/urutan baru, jadi lagu yang muncul berganti.
        PullToRefreshBox(
            isRefreshing = MusicState.homeRefreshing,
            onRefresh = { scope.launch { MusicState.popular(refresh = true) } },
            modifier = modifier,
        ) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(top = 4.dp, bottom = 128.dp),
            ) {
                if (!islandAllowed) {
                    item(key = "island-permission") {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 8.dp)
                                .glassPanel(RoundedCornerShape(24.dp), alpha = .95f, shadow = 6.dp)
                                .padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(
                                    "Dynamic Island lirik",
                                    fontWeight = FontWeight.ExtraBold,
                                    fontSize = 15.sp,
                                )
                                Text(
                                    "Izinkan Gabsy tampil di atas aplikasi lain, supaya pas keluar aplikasi muncul pulau kecil berisi lagu. Ketuk pulaunya untuk membesarkan: ada judul, lirik berjalan, dan tombol lagu sebelumnya/berikutnya.",
                                    color = Gabsy.Mute,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                    modifier = Modifier.padding(top = 4.dp),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(50))
                                    .background(Gabsy.AuroraDiagonal)
                                    .clickable {
                                        runCatching {
                                            ctx.startActivity(
                                                Intent(
                                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                    Uri.parse("package:${ctx.packageName}"),
                                                )
                                            )
                                        }
                                    }
                                    .padding(horizontal = 16.dp, vertical = 10.dp),
                            ) {
                                Text(
                                    "Aktifkan",
                                    color = Gabsy.OnAurora,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            }
                        }
                    }
                }
                item(key = "refresh-row") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Beranda lagu",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 17.sp,
                            )
                            Text(
                                "Tarik ke bawah atau ketuk Lagu baru untuk ganti rekomendasi",
                                color = Gabsy.Mute,
                                fontSize = 11.sp,
                            )
                        }
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(50))
                                .background(Gabsy.AuroraDiagonal)
                                .clickable(enabled = !MusicState.homeRefreshing) {
                                    scope.launch { MusicState.popular(refresh = true) }
                                }
                                .padding(horizontal = 14.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (MusicState.homeRefreshing) {
                                CircularProgressIndicator(
                                    color = Gabsy.OnAurora,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(15.dp),
                                )
                            } else {
                                Icon(
                                    Icons.Filled.Refresh,
                                    contentDescription = null,
                                    tint = Gabsy.OnAurora,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            Text(
                                "Lagu baru",
                                color = Gabsy.OnAurora,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.ExtraBold,
                            )
                        }
                    }
                }
                val hero = shelves.first()
                item(key = "hero-${hero.title}") { HeroCard(hero) }
                item(key = "quick-header") { SectionHeader("Putar cepat") }
                items(hero.tracks.take(4), key = { it.id }) { t ->
                    TrackRowCompact(t) { MusicState.playTrack(t) }
                }
                for (s in shelves.drop(1)) {
                    item(key = "shelf-${s.title}") { ShelfSection(s) }
                }
                item { Credit() }
            }
        }
    }
}

@Composable
private fun SearchTab(q: String, onQ: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    val cur = MusicState.current
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    fun hideKeyboard() {
        keyboard?.hide()
        focusManager.clearFocus()
    }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedTextField(
                value = q,
                onValueChange = onQ,
                placeholder = { Text("Cari lagu atau tempel tautan") },
                leadingIcon = {
                    Icon(Icons.Filled.Search, contentDescription = null, tint = Gabsy.Accent)
                },
                trailingIcon = if (q.isNotEmpty()) {
                    {
                        IconButton(onClick = { onQ("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Hapus pencarian", tint = Gabsy.Mute)
                        }
                    }
                } else null,
                singleLine = true,
                shape = RoundedCornerShape(21.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Gabsy.Panel.copy(alpha = .94f),
                    unfocusedContainerColor = Gabsy.Panel.copy(alpha = .88f),
                    focusedBorderColor = Gabsy.Accent,
                    unfocusedBorderColor = Gabsy.Edge,
                    focusedTextColor = Gabsy.Ink,
                    unfocusedTextColor = Gabsy.Ink,
                    cursorColor = Gabsy.Accent2,
                ),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { hideKeyboard(); onSubmit() }),
                modifier = Modifier.weight(1f),
            )
            Box(
                Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(19.dp))
                    .background(Gabsy.AuroraDiagonal)
                    .clickable { hideKeyboard(); onSubmit() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Search, contentDescription = "Cari", tint = Gabsy.OnAurora)
            }
        }
        Row(
            Modifier.padding(start = 20.dp, end = 20.dp, top = 13.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .width(4.dp)
                    .height(20.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Gabsy.Aurora),
            )
            Text(
                MusicState.heading,
                fontSize = 13.sp,
                fontWeight = FontWeight.ExtraBold,
                color = Gabsy.Ink,
                modifier = Modifier.padding(start = 9.dp),
            )
        }
        if (MusicState.loading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Gabsy.Accent)
            }
        } else if (MusicState.results.isEmpty()) {
            MusicEmptyState("Belum ada hasil. Coba judul lagu, nama penyanyi, atau tempel tautan YouTube.")
        } else {
            LazyColumn(Modifier.weight(1f), contentPadding = PaddingValues(bottom = 140.dp)) {
                itemsIndexed(MusicState.results, key = { _, t -> t.id }) { _, t ->
                    TrackRow(t, cur?.id == t.id) { hideKeyboard(); MusicState.playTrack(t) }
                }
                item { Credit() }
            }
        }
    }
}

// Mini player menempel di bawah layar: panel kaca, cover membulat, dan
// tombol play gradasi dengan cincin progres.
@Composable
private fun MiniPlayer() {
    val cur = MusicState.current ?: return
    // key(cur.id): cover mini player reset seketika saat ganti lagu.
    val bmp = key(cur.id) { rememberThumb(cur.thumb) }
    Column(
        Modifier
            .fillMaxWidth()
            .glassPanel(RoundedCornerShape(26.dp), alpha = .96f, shadow = 14.dp)
            .border(1.dp, Gabsy.Aurora, RoundedCornerShape(26.dp)),
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { MusicState.nowPlayingOpen = true }
                .padding(horizontal = 10.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.size(52.dp).clip(RoundedCornerShape(16.dp)),
                )
            } else {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Gabsy.AuroraDiagonal),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Filled.PlayArrow, null, tint = Gabsy.OnAurora)
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(horizontal = 11.dp),
            ) {
                Text(
                    cur.title,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(top = 3.dp),
                ) {
                    Box(
                        Modifier
                            .size(6.dp)
                            .clip(CircleShape)
                            .background(if (MusicState.pState == 1 || MusicState.pState == 3) Gabsy.Accent2 else Gabsy.Mute),
                    )
                    Text(
                        cur.channel,
                        color = Gabsy.Mute,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 6.dp),
                    )
                }
            }
            Box(
                Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (MusicState.shuffle) Gabsy.Accent.copy(alpha = .20f)
                        else Color.Transparent,
                    )
                    .clickable { MusicState.toggleShuffle() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Shuffle,
                    contentDescription = "Acak",
                    tint = if (MusicState.shuffle) Gabsy.Accent else Gabsy.Mute,
                    modifier = Modifier.size(20.dp),
                )
            }
            // Tombol play/pause gradasi dengan cincin progres membulat.
            Box(Modifier.size(54.dp), contentAlignment = Alignment.Center) {
                val frac = if (MusicState.durS > 0)
                    (MusicState.posMs / 1000.0 / MusicState.durS).coerceIn(0.0, 1.0) else 0.0
                Canvas(Modifier.fillMaxSize()) {
                    val stroke = 3.dp.toPx()
                    drawArc(
                        color = Gabsy.Line,
                        startAngle = 0f, sweepAngle = 360f, useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                    drawArc(
                        color = Gabsy.Accent2,
                        startAngle = -90f, sweepAngle = (frac * 360.0).toFloat(), useCenter = false,
                        style = Stroke(width = stroke, cap = StrokeCap.Round),
                    )
                }
                Box(
                    Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(Gabsy.AuroraDiagonal)
                        .clickable { MusicState.togglePlay() },
                    contentAlignment = Alignment.Center,
                ) {
                    // Buffering (3) = niat memutar, ikon Pause — sama
                    // dengan togglePlay() dan notifikasi. Ikon Play saat
                    // buffering membuat tap pengguna justru menjeda.
                    val tampilPause = MusicState.pState == 1 || MusicState.pState == 3
                    Icon(
                        if (tampilPause) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                        contentDescription = if (tampilPause) "Jeda" else "Putar",
                        tint = Gabsy.OnAurora,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }
    }
}


@Composable
fun MusicScreen(onExit: () -> Unit = {}) {
    val scope = rememberCoroutineScope()
    var q by remember { mutableStateOf("") }
    val cur = MusicState.current
    val tab = MusicState.tab

    LaunchedEffect(Unit) {
        if (MusicState.shelves.isEmpty()) MusicState.popular()
    }
    // Muat lirik setelah durasi lagu diketahui supaya pencocokan
    // judul/artis/durasi akurat; kalau durasi baru muncul belakangan,
    // efek ini jalan lagi dan lirik dimuat ulang dengan durasi.
    LaunchedEffect(cur?.id, MusicState.durS > 0.0) {
        val t = cur ?: return@LaunchedEffect
        var waited = 0
        while (MusicState.durS <= 0.0 && waited < 6000) {
            delay(300)
            waited += 300
        }
        LyricsState.fetch(t, MusicState.durS)
    }
    // Hasil langsung sambil mengetik, mulai dari 1 huruf: ketik "A"
    // langsung muncul judul berawalan A, dan urutannya makin persis
    // mengikuti ketikan sampai judul lengkap. Debounce singkat supaya
    // tidak menembak server di setiap huruf tanpa jeda.
    LaunchedEffect(q) {
        val text = q.trim()
        if (text.isEmpty() || text.contains("youtu")) return@LaunchedEffect
        delay(350)
        MusicState.search(text)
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
    fun acak() {
        val all = MusicState.shelves.flatMap { it.tracks }
        if (all.isNotEmpty()) MusicState.playTrack(all.random())
    }

    BackHandler(enabled = true) {
        when {
            MusicState.nowPlayingOpen -> MusicState.nowPlayingOpen = false
            else -> onExit()
        }
    }

    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier
                    .size(44.dp)
                    .glassPanel(CircleShape, alpha = .90f, shadow = 5.dp)
                    .clickable(onClick = onExit),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.ArrowBack, contentDescription = "Kembali",
                    tint = Gabsy.Ink, modifier = Modifier.size(23.dp),
                )
            }
            Column(Modifier.weight(1f).padding(start = 12.dp)) {
                Text(
                    if (tab == 1) "Cari lagu" else "Musik",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 27.sp,
                    lineHeight = 30.sp,
                    letterSpacing = (-0.6).sp,
                )
                Text(
                    if (tab == 1) "Judul, penyanyi, atau tautan" else "Temukan lagu favoritmu",
                    color = Gabsy.Mute,
                    fontSize = 12.sp,
                )
            }
            Box(
                Modifier
                    .size(44.dp)
                    .glassPanel(CircleShape, alpha = .90f, shadow = 5.dp)
                    .clickable { MusicState.tab = if (tab == 1) 0 else 1 },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    if (tab == 1) Icons.Filled.Close else Icons.Filled.Search,
                    contentDescription = if (tab == 1) "Tutup cari" else "Cari lagu",
                    tint = if (tab == 1) Gabsy.Ink else Gabsy.Accent,
                    modifier = Modifier.size(22.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            Row(
                Modifier
                    .height(44.dp)
                    .clip(RoundedCornerShape(50))
                    .background(Gabsy.AuroraDiagonal)
                    .clickable { acak() }
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(Icons.Filled.Shuffle, contentDescription = null, tint = Gabsy.OnAurora, modifier = Modifier.size(16.dp))
                Text("Acak", color = Gabsy.OnAurora, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold)
            }
        }
        // Pemutar YouTube sudah di-host di KilauApp (di atas semua tab),
        // jadi tidak dibuat ulang di sini lagi.
        MusicState.msg?.let {
            Text(
                it,
                color = MaterialTheme.colorScheme.error,
                fontSize = 13.sp,
                modifier = Modifier
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(16.dp))
                    .background(MaterialTheme.colorScheme.error.copy(alpha = .10f))
                    .padding(horizontal = 13.dp, vertical = 9.dp),
            )
        }
        when (tab) {
            0 -> HomeTab(Modifier.weight(1f).fillMaxWidth())
            else -> SearchTab(q, { q = it }, { submit() }, Modifier.weight(1f).fillMaxWidth())
        }
    }

    // Mini player menempel di bawah, di atas konten.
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
        enter = slideInVertically(
            animationSpec = tween(300, easing = FastOutSlowInEasing),
        ) { it } + fadeIn(tween(220)),
        exit = slideOutVertically(
            animationSpec = tween(260, easing = FastOutSlowInEasing),
        ) { it } + fadeOut(tween(180)),
    ) {
        NowPlayingScreen()
    }


    }
}
