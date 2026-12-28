package com.cosmic.kdeconnect.ui.photo

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Cameraswitch
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cosmic.kdeconnect.core.prefs.CosmicPrefsStore
import com.cosmic.kdeconnect.core.service.CosmicEngineHolder
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.theme.CosmicConnectTheme
import com.cosmic.kdeconnect.ui.theme.CosmicTheme
import java.io.File

/**
 * PC'den gelen `kdeconnect.photo.request` veya Paylaşım sekmesinden açılan
 * CameraX COSMIC uzaktan fotoğraf çekim aktivitesi.
 */
class RemotePhotoActivity : ComponentActivity() {
    private var deviceId: String = ""
    private var triggeredByPc: Boolean = false
    private var photoSubmitted: Boolean = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        deviceId = intent?.getStringExtra(EXTRA_DEVICE_ID).orEmpty()
        val deviceName = intent?.getStringExtra(EXTRA_DEVICE_NAME).orEmpty().ifBlank { "COSMIC PC" }
        triggeredByPc = intent?.getBooleanExtra(EXTRA_TRIGGERED_BY_PC, false) ?: false

        val appCtx = applicationContext
        val themeMode = CosmicPrefsStore.loadThemeMode(appCtx)
        val accentPreset = CosmicPrefsStore.loadAccentPreset(appCtx)

        setContent {
            CosmicConnectTheme(mode = themeMode, accent = accentPreset) {
                RemotePhotoScreen(
                    peerName = deviceName,
                    onCaptured = { file ->
                        photoSubmitted = true
                        val hub = CosmicEngineHolder.getOrCreatePluginHub(appCtx)
                        hub.photo.sendCapturedPhoto(deviceId, file) { ok, msg ->
                            runOnUiThread {
                                Toast.makeText(
                                    this,
                                    if (ok) "Fotoğraf PC'ye gönderildi" else "Hata: $msg",
                                    Toast.LENGTH_SHORT,
                                ).show()
                            }
                        }
                        Toast.makeText(this, "Fotoğraf $deviceName cihazına aktarılıyor...", Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    onCancel = {
                        finish()
                    },
                )
            }
        }
    }

    override fun onDestroy() {
        if (!photoSubmitted && triggeredByPc && deviceId.isNotBlank()) {
            CosmicEngineHolder.getOrCreatePluginHub(applicationContext)
                .photo
                .sendPhotoCancelled(deviceId)
        }
        super.onDestroy()
    }

    companion object {
        const val EXTRA_DEVICE_ID = "extra_device_id"
        const val EXTRA_DEVICE_NAME = "extra_device_name"
        const val EXTRA_TRIGGERED_BY_PC = "extra_triggered_by_pc"
    }
}

@Composable
private fun RemotePhotoScreen(
    peerName: String,
    onCaptured: (File) -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val p = CosmicTheme.palette

    var hasCamPerm by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted -> hasCamPerm = granted }

    LaunchedEffect(Unit) {
        if (!hasCamPerm) permLauncher.launch(Manifest.permission.CAMERA)
    }

    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var flashOn by remember { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (hasCamPerm) {
            val previewView = remember {
                PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            }

            LaunchedEffect(lensFacing, flashOn) {
                val providerFuture = ProcessCameraProvider.getInstance(context)
                providerFuture.addListener(
                    {
                        runCatching {
                            val provider = providerFuture.get()
                            val preview = Preview.Builder().build().also {
                                it.surfaceProvider = previewView.surfaceProvider
                            }
                            val capture = ImageCapture.Builder()
                                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                                .setFlashMode(
                                    if (flashOn) ImageCapture.FLASH_MODE_ON else ImageCapture.FLASH_MODE_OFF,
                                )
                                .build()
                            val selector = CameraSelector.Builder()
                                .requireLensFacing(lensFacing)
                                .build()
                            provider.unbindAll()
                            provider.bindToLifecycle(lifecycleOwner, selector, preview, capture)
                            imageCapture = capture
                        }
                    },
                    ContextCompat.getMainExecutor(context),
                )
            }

            AndroidView(
                factory = { previewView },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(p.bgBase)
                    .padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                CosmicCard(accentHighlight = true) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = p.accentBase,
                            modifier = Modifier.size(42.dp),
                        )
                        Text(
                            text = "Uzaktan Fotoğraf İçin Kamera İzni Gerekli",
                            style = MaterialTheme.typography.titleMedium,
                            color = p.primaryOn,
                            textAlign = TextAlign.Center,
                        )
                        CosmicAccentButton(
                            text = "Kamera İzni Ver",
                            icon = Icons.Rounded.CameraAlt,
                            onClick = { permLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Üst çubuk
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onCancel,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
            ) {
                Icon(Icons.Rounded.Close, contentDescription = "İptal", tint = Color.White)
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = "Uzaktan Kamera",
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Text(
                    text = "Hedef: $peerName",
                    style = MaterialTheme.typography.labelSmall,
                    color = p.accentBase,
                )
            }

            IconButton(
                onClick = { flashOn = !flashOn },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.56f)),
            ) {
                Icon(
                    imageVector = if (flashOn) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                    contentDescription = "Flaş",
                    tint = if (flashOn) p.accentBase else Color.White,
                )
            }
        }

        // Alt deklanşör & ön/arka kamera değiştirme
        if (hasCamPerm) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 32.dp, vertical = 28.dp)
                    .align(Alignment.BottomCenter),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(modifier = Modifier.size(48.dp))

                // Deklanşör düğmesi
                Box(
                    modifier = Modifier
                        .size(78.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.22f))
                        .border(4.dp, p.accentBase, CircleShape)
                        .clickable(enabled = !capturing && imageCapture != null) {
                            val cap = imageCapture ?: return@clickable
                            capturing = true
                            val outFile = File(context.cacheDir, "cosmic_photo_${System.currentTimeMillis()}.jpg")
                            val opts = ImageCapture.OutputFileOptions.Builder(outFile).build()
                            cap.takePicture(
                                opts,
                                ContextCompat.getMainExecutor(context),
                                object : ImageCapture.OnImageSavedCallback {
                                    override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                                        onCaptured(outFile)
                                    }

                                    override fun onError(exception: ImageCaptureException) {
                                        capturing = false
                                        runCatching { outFile.delete() }
                                        Toast.makeText(
                                            context,
                                            "Fotoğraf çekilemedi: ${exception.message}",
                                            Toast.LENGTH_SHORT,
                                        ).show()
                                    }
                                },
                            )
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (capturing) {
                        CircularProgressIndicator(
                            color = p.accentBase,
                            modifier = Modifier.size(34.dp),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(58.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                        )
                    }
                }

                IconButton(
                    onClick = {
                        lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                            CameraSelector.LENS_FACING_FRONT
                        } else {
                            CameraSelector.LENS_FACING_BACK
                        }
                    },
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background(Color.Black.copy(alpha = 0.56f)),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Cameraswitch,
                        contentDescription = "Kamera Değiştir",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}
