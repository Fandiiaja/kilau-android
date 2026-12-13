package id.kilau.app

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import java.io.File

private fun vec(name: String, vararg d: String): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        for (p in d) {
            addPath(
                addPathNodes(p),
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.8f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
    }.build()

private val GalleryIcon = vec(
    "gallery",
    "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z",
    "M8 8.5a1.5 1.5 0 1 1-3 0a1.5 1.5 0 0 1 3 0z",
    "M21 15L16 10L5 21",
)
private val FlipIcon = vec(
    "flip",
    "M20 11a8 8 0 0 0-14-4", "M4 4v4h4",
    "M4 13a8 8 0 0 0 14 4", "M20 20v-4h-4",
)
private val CloseIcon = vec("close", "M6 6L18 18M18 6L6 18")

@Composable
fun CreateFlow(onPosted: () -> Unit, onClose: () -> Unit) {
    var uri by remember { mutableStateOf<Uri?>(null) }
    val u = uri
    if (u == null) {
        CameraStage(onPicked = { uri = it }, onClose = onClose)
    } else {
        ComposeStage(u, onRetake = { uri = null }, onPosted = onPosted)
    }
}

@Composable
private fun CameraPreview(front: Boolean, capture: ImageCapture, modifier: Modifier) {
    val ctx = LocalContext.current
    val owner = ctx as ComponentActivity
    val view = remember {
        PreviewView(ctx).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    DisposableEffect(front) {
        val future = ProcessCameraProvider.getInstance(ctx)
        future.addListener({
            runCatching {
                val provider = future.get()
                val preview = Preview.Builder().build()
                preview.setSurfaceProvider(view.surfaceProvider)
                val selector = if (front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
                provider.unbindAll()
                provider.bindToLifecycle(owner, selector, preview, capture)
            }
        }, ContextCompat.getMainExecutor(ctx))
        onDispose {
            if (future.isDone) runCatching { future.get().unbindAll() }
        }
    }
    AndroidView(factory = { view }, modifier = modifier)
}

@Composable
private fun CameraStage(onPicked: (Uri) -> Unit, onClose: () -> Unit) {
    val ctx = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var asked by remember { mutableStateOf(false) }
    var front by remember { mutableStateOf(false) }
    var shooting by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<String?>(null) }
    val capture = remember {
        ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build()
    }
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        granted = it
        asked = true
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { u ->
        if (u != null) onPicked(u)
    }
    LaunchedEffect(Unit) {
        if (!granted) permLauncher.launch(Manifest.permission.CAMERA)
    }
    BackHandler { onClose() }

    BoxWithConstraints(Modifier.fillMaxSize().statusBarsPadding()) {
        val ph = minOf((maxWidth - 24.dp) * 5f / 4f, maxHeight - 250.dp)
        val pw = ph * 4f / 5f
        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
            Row(
                Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier.size(44.dp).clip(CircleShape).clickable { onClose() },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(CloseIcon, "Tutup", Modifier.size(26.dp), tint = Gabsy.Ink)
                }
                Text("Foto baru", fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 6.dp))
            }
            Box(
                Modifier.size(pw, ph).clip(RoundedCornerShape(20.dp)).background(Gabsy.Panel),
                contentAlignment = Alignment.Center,
            ) {
                if (granted) {
                    CameraPreview(front, capture, Modifier.fillMaxSize())
                } else {
                    Column(Modifier.padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            if (asked) "Izin kamera ditolak. Aktifkan lewat pengaturan HP, atau pilih foto dari galeri."
                            else "Gabsy butuh izin kamera untuk memotret.",
                            textAlign = TextAlign.Center, color = Gabsy.Mute,
                        )
                        Button(
                            onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.padding(top = 14.dp),
                        ) { Text("Izinkan kamera") }
                    }
                }
            }
            msg?.let {
                Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 36.dp, end = 36.dp, bottom = 110.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(Gabsy.Panel)
                        .border(1.dp, Gabsy.Edge, RoundedCornerShape(14.dp))
                        .clickable {
                            gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(GalleryIcon, "Galeri", Modifier.size(26.dp), tint = Gabsy.Ink)
                }
                Box(
                    Modifier
                        .size(78.dp)
                        .border(4.dp, Gabsy.Ink, CircleShape)
                        .padding(7.dp)
                        .clip(CircleShape)
                        .background(if (shooting) Gabsy.Mute else Gabsy.Ink)
                        .clickable(enabled = granted && !shooting) {
                            shooting = true
                            msg = null
                            val file = File(ctx.cacheDir, "foto_${System.currentTimeMillis()}.jpg")
                            try {
                                capture.takePicture(
                                    ImageCapture.OutputFileOptions.Builder(file).build(),
                                    ContextCompat.getMainExecutor(ctx),
                                    object : ImageCapture.OnImageSavedCallback {
                                        override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                                            shooting = false
                                            onPicked(Uri.fromFile(file))
                                        }

                                        override fun onError(e: ImageCaptureException) {
                                            shooting = false
                                            msg = "Gagal memotret: ${e.message}"
                                        }
                                    },
                                )
                            } catch (e: Exception) {
                                shooting = false
                                msg = "Kamera belum siap: ${e.message}"
                            }
                        },
                )
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(Gabsy.Panel)
                        .border(1.dp, Gabsy.Edge, CircleShape)
                        .clickable { front = !front },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(FlipIcon, "Putar kamera", Modifier.size(26.dp), tint = Gabsy.Ink)
                }
            }
        }
    }
}
