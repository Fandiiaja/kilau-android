package id.kilau.app

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

object UpdateState {
    var tick by mutableIntStateOf(0)
    var latest by mutableStateOf("")
    // Nomor build rilis terbaru (dari baris "build=" di catatan rilis).
    // -1 kalau catatan rilis tidak memuatnya (rilis lama).
    var latestBuild by mutableIntStateOf(-1)
    var notes by mutableStateOf("")
    var url by mutableStateOf("")
    var assetSize by mutableLongStateOf(0L)
    var assetDigest by mutableStateOf("")
    var dismissed by mutableStateOf("")

    var checking by mutableStateOf(false)
    var checkError by mutableStateOf<String?>(null)
    var downloading by mutableStateOf(false)
    // -1 = total ukuran belum diketahui, 0..1 = progres unduhan.
    var progress by mutableFloatStateOf(-1f)
    var downloadedBytes by mutableLongStateOf(0L)
    var downloadedPath by mutableStateOf("")
    var downloadError by mutableStateOf<String?>(null)
    var installMessage by mutableStateOf<String?>(null)
}

// Membandingkan versi seperti 5.0.1 dan 5.0.10 per bagian angka.
fun compareVersions(a: String, b: String): Int {
    val pa = a.split('.').map { it.toIntOrNull() ?: 0 }
    val pb = b.split('.').map { it.toIntOrNull() ?: 0 }
    for (i in 0 until maxOf(pa.size, pb.size)) {
        val x = pa.getOrElse(i) { 0 }
        val y = pb.getOrElse(i) { 0 }
        if (x != y) return x.compareTo(y)
    }
    return 0
}

private const val RELEASE_API =
    "https://api.github.com/repos/Fandiiaja/kilau-android/releases/tags/debug-terbaru"

private suspend fun fetchLatest() {
    UpdateState.checking = true
    UpdateState.checkError = null
    try {
        withContext(Dispatchers.IO) {
            val c = URL(RELEASE_API).openConnection() as HttpURLConnection
            try {
                c.connectTimeout = 8000
                c.readTimeout = 8000
                c.setRequestProperty("Accept", "application/vnd.github+json")
                c.setRequestProperty("User-Agent", "gabsy-app")
                if (c.responseCode != 200) {
                    throw IOException("GitHub membalas ${c.responseCode}")
                }
                val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
                val body = j.optString("body")
                // Catatan rilis menulis "build=<run_number>" dan
                // "version=0.2.<run_number>". Baca dua-duanya: dulu app
                // hanya membaca version= padahal workflow hanya menulis
                // build=, jadi prompt update tidak pernah muncul dan
                // perbaikan tidak pernah sampai ke HP.
                val buildNo = Regex("(?m)^build=(\\d+)").find(body)?.groupValues?.get(1)?.toIntOrNull()
                val ver = Regex("version=([0-9]+(?:\\.[0-9]+)*)").find(body)?.groupValues?.get(1)
                    ?: buildNo?.let { "0.2.$it" } ?: ""

                // Pilih aset APK secara eksplisit, jangan asal aset pertama.
                var apkUrl = ""
                var apkSize = 0L
                var apkDigest = ""
                val assets = j.optJSONArray("assets")
                if (assets != null) {
                    for (i in 0 until assets.length()) {
                        val asset = assets.optJSONObject(i) ?: continue
                        val name = asset.optString("name")
                        if (name == "app-debug.apk" || name.endsWith(".apk", ignoreCase = true)) {
                            apkUrl = asset.optString("browser_download_url")
                            apkSize = asset.optLong("size", 0L)
                            apkDigest = asset.optString("digest")
                                .removePrefix("sha256:")
                                .trim()
                                .lowercase(Locale.US)
                            break
                        }
                    }
                }

                val isNewRelease = ver != UpdateState.latest || buildNo != UpdateState.latestBuild
                UpdateState.notes = body.lines()
                    .filterNot { it.startsWith("version=") || it.startsWith("build=") }
                    .joinToString("\n").trim()
                UpdateState.url = apkUrl
                UpdateState.assetSize = apkSize
                UpdateState.assetDigest = apkDigest
                UpdateState.latest = ver
                UpdateState.latestBuild = buildNo ?: -1
                if (isNewRelease && !UpdateState.downloading) {
                    // APK lama dari rilis sebelumnya tidak boleh ikut terpasang.
                    UpdateState.downloadedPath = ""
                    UpdateState.downloadedBytes = 0L
                    UpdateState.progress = -1f
                    UpdateState.downloadError = null
                    UpdateState.installMessage = null
                }
            } finally {
                c.disconnect()
            }
        }
    } catch (e: Exception) {
        UpdateState.checkError = "Gagal memeriksa pembaruan. Periksa koneksi lalu coba lagi."
    } finally {
        UpdateState.checking = false
    }
}

private fun sha256(file: File): String {
    val digest = MessageDigest.getInstance("SHA-256")
    FileInputStream(file).use { input ->
        val buffer = ByteArray(64 * 1024)
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            digest.update(buffer, 0, read)
        }
    }
    return digest.digest().joinToString("") { "%02x".format(it) }
}

private fun updateFile(ctx: Context): File {
    val dir = File(ctx.cacheDir, "updates")
    if (!dir.exists()) dir.mkdirs()
    val suffix = when {
        UpdateState.latestBuild > 0 -> UpdateState.latestBuild.toString()
        UpdateState.latest.isNotBlank() -> UpdateState.latest
        else -> "terbaru"
    }
    return File(dir, "gabsy-$suffix.apk")
}

private fun isVerified(file: File): Boolean {
    if (!file.exists() || file.length() <= 0L) return false
    if (UpdateState.assetSize > 0L && file.length() != UpdateState.assetSize) return false
    val expected = UpdateState.assetDigest
    return expected.isBlank() || sha256(file).equals(expected, ignoreCase = true)
}

/**
 * OTA ala aplikasi Android non-sistem: APK diunduh di dalam aplikasi
 * (pengguna tidak perlu membuka browser/GitHub), diverifikasi ukuran
 * dan SHA-256 bila GitHub menyediakannya, lalu installer sistem dibuka.
 * Android tetap mewajibkan pengguna menekan Pasang di installer dan
 * memberi izin "pasang aplikasi tidak dikenal" sekali untuk Gabsy;
 * pemasangan senyap tanpa konfirmasi hanya bisa dilakukan aplikasi
 * sistem/device owner.
 */
private suspend fun downloadUpdate(ctx: Context): Boolean {
    if (UpdateState.downloading) return false
    if (UpdateState.url.isBlank()) {
        UpdateState.downloadError = "Tautan APK pembaruan tidak ditemukan."
        return false
    }
    UpdateState.downloading = true
    UpdateState.downloadError = null
    UpdateState.installMessage = null
    UpdateState.progress = 0f
    UpdateState.downloadedBytes = 0L
    return try {
        withContext(Dispatchers.IO) {
            val target = updateFile(ctx)
            if (isVerified(target)) {
                UpdateState.downloadedPath = target.absolutePath
                UpdateState.downloadedBytes = target.length()
                UpdateState.progress = 1f
                return@withContext true
            }

            // Bersihkan APK/part lama supaya cache tidak menumpuk.
            target.parentFile?.listFiles()?.forEach { file ->
                if (file.absolutePath != target.absolutePath) file.delete()
            }
            val part = File(target.parentFile, target.name + ".part")
            if (part.exists()) part.delete()

            val connection = URL(UpdateState.url).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 15_000
                connection.readTimeout = 30_000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("Accept", "application/vnd.android.package-archive")
                connection.setRequestProperty("User-Agent", "gabsy-app")
                if (connection.responseCode !in 200..299) {
                    throw IOException("Server membalas ${connection.responseCode}")
                }
                val total = when {
                    UpdateState.assetSize > 0L -> UpdateState.assetSize
                    connection.contentLengthLong > 0L -> connection.contentLengthLong
                    else -> 0L
                }
                var downloaded = 0L
                var lastReported = 0L
                connection.inputStream.use { input ->
                    FileOutputStream(part).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (downloaded - lastReported >= 256 * 1024 || downloaded == total) {
                                lastReported = downloaded
                                UpdateState.downloadedBytes = downloaded
                                UpdateState.progress = if (total > 0L) {
                                    (downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                                } else {
                                    -1f
                                }
                            }
                        }
                    }
                }
                UpdateState.downloadedBytes = downloaded
                if (total > 0L && downloaded != total) {
                    throw IOException("Unduhan tidak lengkap")
                }
                if (!isVerified(part)) {
                    part.delete()
                    throw IOException("Verifikasi APK gagal")
                }
                if (target.exists()) target.delete()
                if (!part.renameTo(target)) {
                    part.copyTo(target, overwrite = true)
                    part.delete()
                }
                UpdateState.downloadedPath = target.absolutePath
                UpdateState.progress = 1f
                true
            } finally {
                connection.disconnect()
            }
        }
    } catch (e: Exception) {
        UpdateState.downloadError = when {
            e.message?.contains("Verifikasi", ignoreCase = true) == true ->
                "File pembaruan gagal diverifikasi dan sudah dibuang. Coba unduh lagi."
            e.message?.contains("tidak lengkap", ignoreCase = true) == true ->
                "Unduhan terputus sebelum selesai. Coba lagi saat koneksi stabil."
            else -> "Unduhan gagal. Periksa koneksi lalu coba lagi."
        }
        UpdateState.progress = -1f
        false
    } finally {
        UpdateState.downloading = false
    }
}

private fun openInstallPermission(ctx: Context) {
    val intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${ctx.packageName}"),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { ctx.startActivity(intent) }
        .onFailure {
            runCatching {
                ctx.startActivity(
                    Intent(Settings.ACTION_SECURITY_SETTINGS)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
}

private fun installDownloaded(ctx: Context): Boolean {
    val path = UpdateState.downloadedPath
    val file = File(path)
    if (path.isBlank() || !file.exists()) {
        UpdateState.installMessage = "APK belum selesai diunduh. Ketuk Unduh & pasang dulu."
        return false
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
        !ctx.packageManager.canRequestPackageInstalls()
    ) {
        UpdateState.installMessage =
            "Izinkan Gabsy memasang aplikasi dari sumber ini, lalu kembali dan ketuk Pasang sekarang."
        openInstallPermission(ctx)
        return false
    }
    return try {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        ctx.startActivity(intent)
        UpdateState.installMessage = "Installer Android dibuka. Ketuk Pasang untuk menyelesaikan pembaruan."
        true
    } catch (e: ActivityNotFoundException) {
        UpdateState.installMessage = "Installer APK tidak ditemukan di perangkat ini."
        false
    } catch (e: Exception) {
        UpdateState.installMessage = "Gagal membuka installer. Coba lagi atau buka halaman unduhan."
        false
    }
}

private fun formatMb(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.toDouble() / (1024.0 * 1024.0))

@Composable
fun UpdateHost() {
    LaunchedEffect(UpdateState.tick) { fetchLatest() }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val current = BuildConfig.VERSION_NAME
    // Utamakan perbandingan nomor build (pasti naik tiap rilis);
    // perbandingan versi teks hanya cadangan untuk rilis lama yang
    // catatan rilisnya tidak memuat baris build=.
    val newer = if (UpdateState.latestBuild >= 0) {
        UpdateState.latestBuild > BuildConfig.BUILD_NUMBER
    } else {
        UpdateState.latest.isNotEmpty() && compareVersions(UpdateState.latest, current) > 0
    }
    val show = newer &&
        UpdateState.latest.isNotEmpty() &&
        UpdateState.latest != UpdateState.dismissed
    val downloaded = UpdateState.downloadedPath.isNotBlank()
    val shape = RoundedCornerShape(30.dp)

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = show,
            enter = scaleIn(initialScale = 0.94f) + fadeIn(),
            exit = scaleOut(targetScale = 0.94f) + fadeOut(),
        ) {
            Column(
                Modifier
                    .padding(horizontal = 22.dp)
                    .fillMaxWidth()
                    .glassPanel(shape, alpha = .97f, shadow = 18.dp)
                    .border(1.dp, Gabsy.Aurora, shape)
                    .padding(20.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(52.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(Gabsy.AuroraDiagonal),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "↓",
                            color = Gabsy.OnAurora,
                            fontSize = 27.sp,
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        Text(
                            "Pembaruan tersedia",
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 19.sp,
                        )
                        Text(
                            "Gabsy ${UpdateState.latest} • kamu memakai $current",
                            fontSize = 13.sp,
                            color = Gabsy.Mute,
                            modifier = Modifier.padding(top = 2.dp),
                        )
                    }
                }

                if (UpdateState.notes.isNotBlank()) {
                    Text(
                        UpdateState.notes,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        maxLines = 4,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 15.dp),
                    )
                }

                Text(
                    "APK diunduh langsung di dalam aplikasi. Android tetap meminta konfirmasi Pasang di installer sistem.",
                    fontSize = 12.sp,
                    lineHeight = 18.sp,
                    color = Gabsy.Mute,
                    modifier = Modifier.padding(top = 12.dp),
                )

                if (UpdateState.downloading || UpdateState.progress > 0f) {
                    Spacer(Modifier.height(16.dp))
                    if (UpdateState.progress >= 0f) {
                        LinearProgressIndicator(
                            progress = { UpdateState.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)),
                            color = Gabsy.Ink,
                            trackColor = Gabsy.Raised,
                        )
                    } else {
                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(50)),
                            color = Gabsy.Ink,
                            trackColor = Gabsy.Raised,
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(top = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            if (downloaded && !UpdateState.downloading) {
                                "Selesai diunduh dan terverifikasi"
                            } else {
                                "Mengunduh pembaruan…"
                            },
                            fontSize = 12.sp,
                            color = Gabsy.Mute,
                        )
                        Text(
                            buildString {
                                if (UpdateState.progress >= 0f) {
                                    append("${(UpdateState.progress * 100).toInt()}%")
                                }
                                if (UpdateState.downloadedBytes > 0L) {
                                    if (isNotEmpty()) append(" • ")
                                    append(formatMb(UpdateState.downloadedBytes))
                                    if (UpdateState.assetSize > 0L) {
                                        append(" / ")
                                        append(formatMb(UpdateState.assetSize))
                                    }
                                }
                            },
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                }

                val message = UpdateState.downloadError ?: UpdateState.installMessage
                if (message != null) {
                    Text(
                        message,
                        color = if (UpdateState.downloadError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            Gabsy.Ink
                        },
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 14.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(
                                if (UpdateState.downloadError != null) {
                                    MaterialTheme.colorScheme.error.copy(alpha = .10f)
                                } else {
                                    Gabsy.Raised.copy(alpha = .72f)
                                },
                            )
                            .padding(horizontal = 13.dp, vertical = 10.dp),
                    )
                }

                Row(
                    Modifier.padding(top = 18.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            if (downloaded) {
                                installDownloaded(ctx)
                            } else {
                                scope.launch {
                                    if (downloadUpdate(ctx)) installDownloaded(ctx)
                                }
                            }
                        },
                        enabled = !UpdateState.downloading && UpdateState.url.isNotEmpty(),
                        shape = RoundedCornerShape(17.dp),
                        modifier = Modifier.weight(1f).height(52.dp),
                    ) {
                        Text(
                            when {
                                UpdateState.downloading -> "Mengunduh…"
                                downloaded -> "Pasang sekarang"
                                UpdateState.downloadError != null -> "Coba unduh lagi"
                                else -> "Unduh & pasang"
                            },
                            fontWeight = FontWeight.ExtraBold,
                        )
                    }
                    TextButton(
                        onClick = { UpdateState.dismissed = UpdateState.latest },
                        modifier = Modifier.height(52.dp),
                    ) {
                        Text("Nanti", fontWeight = FontWeight.Bold)
                    }
                }

                if (UpdateState.downloadError != null && UpdateState.url.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            runCatching {
                                ctx.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(UpdateState.url))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                )
                            }
                        },
                        modifier = Modifier.align(Alignment.CenterHorizontally),
                    ) {
                        Text("Buka halaman unduhan sebagai cadangan")
                    }
                }
            }
        }
    }
}
