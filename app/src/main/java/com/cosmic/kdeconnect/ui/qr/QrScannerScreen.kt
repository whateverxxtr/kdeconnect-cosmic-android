package com.cosmic.kdeconnect.ui.qr

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.cosmic.kdeconnect.core.qr.CosmicQrParser
import com.cosmic.kdeconnect.core.qr.CosmicQrResult
import com.cosmic.kdeconnect.ui.components.CosmicAccentButton
import com.cosmic.kdeconnect.ui.components.CosmicCard
import com.cosmic.kdeconnect.ui.components.CosmicSecondaryButton
import com.cosmic.kdeconnect.ui.theme.CosmicTheme
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
fun QrScannerScreen(
    onClose: () -> Unit,
    onManualIpRequested: () -> Unit,
    onResult: (CosmicQrResult) -> Unit,
) {
    val context = LocalContext.current
    val p = CosmicTheme.palette
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var torchEnabled by remember { mutableStateOf(false) }
    var boundCamera by remember { mutableStateOf<Camera?>(null) }
    val decodedOnce = remember { AtomicBoolean(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black),
    ) {
        if (hasCameraPermission) {
            CameraQrPreview(
                onCameraReady = { cam -> boundCamera = cam },
                onQrTextDecoded = { text ->
                    if (decodedOnce.compareAndSet(false, true)) {
                        onResult(CosmicQrParser.parse(text))
                    }
                },
            )
            QrReticleOverlay(accentColor = p.accentBase)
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
                            modifier = Modifier.size(44.dp),
                        )
                        Text(
                            text = "QR Taramak İçin Kamera İzni Gerekli",
                            style = MaterialTheme.typography.titleMedium,
                            color = p.primaryOn,
                            textAlign = TextAlign.Center,
                        )
                        Text(
                            text = "CachyOS / COSMIC PC ekranındaki QR kodunu okuyup anında şifreli bağlantı kurmak için kamera izni ver.",
                            style = MaterialTheme.typography.bodySmall,
                            color = p.mutedText,
                            textAlign = TextAlign.Center,
                        )
                        CosmicAccentButton(
                            text = "Kamera İzni Ver",
                            icon = Icons.Rounded.CameraAlt,
                            onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        CosmicSecondaryButton(
                            text = "Manuel IP Gir",
                            icon = Icons.Rounded.Edit,
                            onClick = onManualIpRequested,
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                }
            }
        }

        // Üst kontrol çubuğu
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
                onClick = onClose,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Geri",
                    tint = Color.White,
                )
            }

            Text(
                text = "PC QR Kodunu Tara",
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = Color.White,
            )

            IconButton(
                onClick = {
                    val cam = boundCamera
                    if (cam != null && cam.cameraInfo.hasFlashUnit()) {
                        torchEnabled = !torchEnabled
                        cam.cameraControl.enableTorch(torchEnabled)
                    }
                },
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.58f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), CircleShape),
            ) {
                Icon(
                    imageVector = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                    contentDescription = "Flaş",
                    tint = if (torchEnabled) p.accentBase else Color.White,
                )
            }
        }

        // Alt bilgilendirme + Manuel IP geçişi
        if (hasCameraPermission) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .clip(RoundedCornerShape(p.radiusM))
                    .background(p.primaryBase.copy(alpha = 0.92f))
                    .border(1.dp, p.primaryDivider, RoundedCornerShape(p.radiusM))
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = "PC'de \"QR ile Bağla\" penceresini aç",
                    style = MaterialTheme.typography.titleSmall,
                    color = p.primaryOn,
                )
                Text(
                    text = "Yerel Wi-Fi (LAN) veya Tailscale QR kodunu çerçeveye tuttuğunda doğrudan bağlanıp eşleştirme isteği gönderilir.",
                    style = MaterialTheme.typography.bodySmall,
                    color = p.mutedText,
                )
                Spacer(Modifier.height(2.dp))
                CosmicSecondaryButton(
                    text = "QR Yerine IP / Tailscale Adresi Yaz",
                    icon = Icons.Rounded.Edit,
                    onClick = onManualIpRequested,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun CameraQrPreview(
    onCameraReady: (Camera) -> Unit,
    onQrTextDecoded: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val analysisExecutor = remember {
        Executors.newSingleThreadExecutor { r ->
            Thread(r, "cosmic-qr-analyzer").apply { isDaemon = true }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    runCatching {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also {
                                it.setAnalyzer(analysisExecutor, ZxingQrAnalyzer(onQrTextDecoded))
                            }
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                        onCameraReady(camera)
                    }
                },
                ContextCompat.getMainExecutor(ctx),
            )
            previewView
        },
    )
}

@Composable
private fun QrReticleOverlay(accentColor: Color) {
    val transition = rememberInfiniteTransition(label = "qrScanLine")
    val scanProgress by transition.animateFloat(
        initialValue = 0.08f,
        targetValue = 0.92f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1900, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "qrLinePos",
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val boxSize = (size.minDimension * 0.68f).coerceIn(220f, 760f)
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2.3f
        val right = left + boxSize
        val bottom = top + boxSize
        val scrim = Color.Black.copy(alpha = 0.56f)

        // Dış karartma alanları
        drawRect(scrim, topLeft = Offset.Zero, size = Size(size.width, top))
        drawRect(scrim, topLeft = Offset(0f, bottom), size = Size(size.width, size.height - bottom))
        drawRect(scrim, topLeft = Offset(0f, top), size = Size(left, boxSize))
        drawRect(scrim, topLeft = Offset(right, top), size = Size(size.width - right, boxSize))

        // İnce çerçeve
        drawRoundRect(
            color = Color.White.copy(alpha = 0.28f),
            topLeft = Offset(left, top),
            size = Size(boxSize, boxSize),
            cornerRadius = CornerRadius(24f, 24f),
            style = Stroke(width = 2.5f),
        )

        // COSMIC köşe işaretleri
        val cornerLen = boxSize * 0.14f
        val stroke = 8f
        // Sol-üst
        drawLine(accentColor, Offset(left, top + cornerLen), Offset(left, top), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(left, top), Offset(left + cornerLen, top), stroke, StrokeCap.Round)
        // Sağ-üst
        drawLine(accentColor, Offset(right - cornerLen, top), Offset(right, top), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(right, top), Offset(right, top + cornerLen), stroke, StrokeCap.Round)
        // Sol-alt
        drawLine(accentColor, Offset(left, bottom - cornerLen), Offset(left, bottom), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(left, bottom), Offset(left + cornerLen, bottom), stroke, StrokeCap.Round)
        // Sağ-alt
        drawLine(accentColor, Offset(right - cornerLen, bottom), Offset(right, bottom), stroke, StrokeCap.Round)
        drawLine(accentColor, Offset(right, bottom - cornerLen), Offset(right, bottom), stroke, StrokeCap.Round)

        // Hareketli lazer çizgisi
        val lineY = top + boxSize * scanProgress
        drawLine(
            color = accentColor.copy(alpha = 0.85f),
            start = Offset(left + 18f, lineY),
            end = Offset(right - 18f, lineY),
            strokeWidth = 4f,
            cap = StrokeCap.Round,
        )
    }
}

private class ZxingQrAnalyzer(
    private val onDecoded: (String) -> Unit,
) : ImageAnalysis.Analyzer {
    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.ALSO_INVERTED to true,
            ),
        )
    }

    override fun analyze(image: ImageProxy) {
        try {
            val plane = image.planes.firstOrNull() ?: return
            val width = image.width
            val height = image.height
            val yBytes = extractTightYPlane(plane, width, height)
            val source = PlanarYUVLuminanceSource(
                yBytes,
                width,
                height,
                0,
                0,
                width,
                height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val result = runCatching { reader.decodeWithState(bitmap) }.getOrNull()
            if (result != null && result.text.isNotBlank()) {
                onDecoded(result.text)
            }
        } finally {
            reader.reset()
            image.close()
        }
    }

    /**
     * Samsung S22 Ultra gibi rowStride > width olan ISP'lerde satır hizalamasını düzeltir.
     */
    private fun extractTightYPlane(
        plane: ImageProxy.PlaneProxy,
        width: Int,
        height: Int,
    ): ByteArray {
        val buffer = plane.buffer
        buffer.rewind()
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val out = ByteArray(width * height)
        if (pixelStride == 1 && rowStride == width) {
            buffer.get(out)
            return out
        }
        val row = ByteArray(rowStride)
        var dstPos = 0
        for (y in 0 until height) {
            val remaining = buffer.remaining()
            if (remaining <= 0) break
            val readLen = minOf(rowStride, remaining)
            buffer.get(row, 0, readLen)
            if (pixelStride == 1) {
                System.arraycopy(row, 0, out, dstPos, minOf(width, readLen))
                dstPos += width
            } else {
                for (x in 0 until width) {
                    val idx = x * pixelStride
                    out[dstPos++] = if (idx < readLen) row[idx] else 0
                }
            }
        }
        return out
    }
}
