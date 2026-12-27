package com.familyguard.app.pairing

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.familyguard.app.data.AppContainer
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.TextPrimary
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalGetImage::class)
@Composable
fun ChildScannerScreen(container: AppContainer, onLinked: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val executor: ExecutorService = remember { Executors.newSingleThreadExecutor() }
    val mainExecutor = remember { ContextCompat.getMainExecutor(context) }
    val scanner: BarcodeScanner = remember {
        BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build()
        )
    }
    // Penanda layar sudah ditutup; dicek sebelum bind kamera dan sebelum memproses frame
    val disposed = remember { AtomicBoolean(false) }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var status by remember { mutableStateOf("Arahkan kamera ke QR dari HP orang tua") }
    var busy by remember { mutableStateOf(false) }
    var handled by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { hasCamera = it }

    LaunchedEffect(Unit) {
        if (!hasCamera) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(Unit) {
        onDispose {
            disposed.set(true)
            providerHolder[0]?.unbindAll()
            runCatching { scanner.close() }
            executor.shutdown()
        }
    }

    fun handle(raw: String) {
        if (disposed.get() || handled || busy) return
        val payload = QrPayload.parse(raw) ?: return // Bukan QR FamilyGuard: abaikan
        handled = true
        busy = true
        status = "Menghubungkan..."
        scope.launch {
            val result = runCatching {
                container.repo.redeemPairingCode(payload.familyId, payload.code).getOrThrow()
                val childId = container.repo
                    .registerChild(payload.familyId, payload.code, "Anak ${Build.MODEL}")
                    .getOrThrow()
                container.prefs.saveLink(payload.familyId, childId)
            }
            busy = false
            result
                .onSuccess { onLinked() }
                .onFailure {
                    status = "Gagal: ${it.message ?: "coba lagi"}"
                    handled = false
                }
        }
    }

    Box(Modifier.fillMaxSize().background(BgDeep)) {
        if (hasCamera) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val future = ProcessCameraProvider.getInstance(ctx)
                    future.addListener({
                        // Layar sudah ditutup sebelum kamera siap: jangan bind apa pun
                        if (disposed.get()) return@addListener

                        val provider = future.get()
                        providerHolder[0] = provider

                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()

                        analysis.setAnalyzer(executor) { imageProxy ->
                            val mediaImage = imageProxy.image
                            if (mediaImage == null || disposed.get()) {
                                imageProxy.close()
                                return@setAnalyzer
                            }
                            val image = InputImage.fromMediaImage(
                                mediaImage,
                                imageProxy.imageInfo.rotationDegrees
                            )
                            runCatching {
                                scanner.process(image)
                                    .addOnSuccessListener { codes ->
                                        codes.firstNotNullOfOrNull { it.rawValue }?.let { raw ->
                                            mainExecutor.execute { handle(raw) }
                                        }
                                    }
                                    .addOnCompleteListener { imageProxy.close() }
                            }.onFailure { imageProxy.close() }
                        }

                        runCatching {
                            provider.unbindAll()
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis
                            )
                        }
                    }, mainExecutor)
                    previewView
                }
            )
        } else {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    "Izin kamera dibutuhkan untuk memindai QR.",
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyLarge
                )
                Text(
                    "Izinkan kamera",
                    color = TextPrimary,
                    modifier = Modifier.padding(top = 16.dp).clickable {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                )
            }
        }

        GlassCard(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(status, color = TextPrimary, style = MaterialTheme.typography.bodyMedium)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            }
        }
    }
}
