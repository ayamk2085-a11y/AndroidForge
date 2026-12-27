package com.familyguard.app.pairing

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.familyguard.app.data.AppContainer
import com.familyguard.app.ui.theme.Accent
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.BgSurface
import com.familyguard.app.ui.theme.GlassBorder
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.GlassPill
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary
import com.familyguard.app.ui.theme.Warning
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
    // Penanda layar sudah ditutup; dicek sebelum bind kamera dan sebelum memproses frame/gambar
    val disposed = remember { AtomicBoolean(false) }
    val providerHolder = remember { arrayOfNulls<ProcessCameraProvider>(1) }

    var hasCamera by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var status by remember { mutableStateOf("Arahkan kamera ke QR, atau pilih screenshot/foto QR") }
    var busy by remember { mutableStateOf(false) }
    var handled by remember { mutableStateOf(false) }

    // State untuk dialog input kode manual
    var showManualDialog by remember { mutableStateOf(false) }
    var manualCodeInput by remember { mutableStateOf("") }
    var manualFamilyIdInput by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }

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

    fun linkWithPayload(payload: QrPayload) {
        if (disposed.get() || handled) return
        handled = true
        busy = true
        showManualDialog = false
        status = "Menghubungkan..."
        scope.launch {
            val result = runCatching {
                container.repo.redeemPairingCode(payload.familyId, payload.code).getOrThrow()
                val childId = container.repo
                    .registerChild(payload.familyId, payload.code, "Anak ${Build.MODEL}")
                    .getOrThrow()
                container.prefs.saveLink(payload.familyId, childId)
            }
            if (disposed.get()) return@launch
            busy = false
            result
                .onSuccess { onLinked() }
                .onFailure {
                    status = "Gagal: ${it.message ?: "coba lagi"}"
                    handled = false
                }
        }
    }

    // Launcher untuk memilih screenshot atau foto QR dari galeri (tanpa izin penyimpanan)
    val galleryLauncher = rememberLauncherForActivityResult(
        PickVisualMedia()
    ) { uri ->
        if (uri == null || disposed.get() || handled || busy) return@rememberLauncherForActivityResult
        busy = true
        status = "Membaca gambar dari galeri..."
        scope.launch {
            val imageResult = withContext(Dispatchers.IO) {
                runCatching { InputImage.fromFilePath(context, uri) }
            }
            if (disposed.get() || handled) return@launch
            val inputImage = imageResult.getOrElse { err ->
                busy = false
                status = "Gagal membuka gambar: ${err.message ?: "file tidak didukung"}"
                return@launch
            }
            runCatching {
                scanner.process(inputImage)
                    .addOnSuccessListener { codes ->
                        if (disposed.get() || handled) return@addOnSuccessListener
                        val rawValues = codes.mapNotNull { it.rawValue }
                        val validPayload = rawValues.firstNotNullOfOrNull { QrPayload.parse(it) }
                        when {
                            validPayload != null -> linkWithPayload(validPayload)
                            rawValues.isNotEmpty() -> {
                                busy = false
                                status = "QR terdeteksi, tetapi bukan QR FamilyGuard"
                            }
                            else -> {
                                busy = false
                                status = "QR code tidak ditemukan di gambar/screenshot ini"
                            }
                        }
                    }
                    .addOnFailureListener { err ->
                        if (disposed.get() || handled) return@addOnFailureListener
                        busy = false
                        status = "Gagal memproses gambar: ${err.message ?: "coba foto lebih jelas"}"
                    }
            }.onFailure { err ->
                if (!handled) {
                    busy = false
                    status = "Gagal membaca QR: ${err.message ?: "coba lagi"}"
                }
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
                            if (mediaImage == null || disposed.get() || handled || busy) {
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
                                        val validPayload = codes.firstNotNullOfOrNull { code ->
                                            code.rawValue?.let { QrPayload.parse(it) }
                                        }
                                        if (validPayload != null) {
                                            mainExecutor.execute {
                                                if (!busy && !handled) linkWithPayload(validPayload)
                                            }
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
                    "Izin kamera dibutuhkan untuk memindai QR langsung. Kamu tetap bisa pakai screenshot/foto QR dari galeri.",
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyLarge,
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(16.dp))
                GlassPill(
                    selected = true,
                    modifier = Modifier.clickable {
                        permissionLauncher.launch(Manifest.permission.CAMERA)
                    }
                ) {
                    Text("Izinkan Kamera", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        GlassCard(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(16.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    status,
                    color = TextPrimary,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    GlassPill(
                        selected = true,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = !busy && !handled) {
                                galleryLauncher.launch(
                                    PickVisualMediaRequest(PickVisualMedia.ImageOnly)
                                )
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Image,
                                contentDescription = null,
                                tint = TextPrimary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Galeri / SS",
                                color = TextPrimary,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    GlassPill(
                        selected = false,
                        modifier = Modifier
                            .weight(1f)
                            .clickable(enabled = !busy && !handled) {
                                manualError = null
                                showManualDialog = true
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Rounded.Keyboard,
                                contentDescription = null,
                                tint = TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "Kode Manual",
                                color = TextSecondary,
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        if (showManualDialog) {
            AlertDialog(
                onDismissRequest = { showManualDialog = false },
                title = {
                    Text(
                        "Hubungkan secara Manual",
                        color = TextPrimary,
                        style = MaterialTheme.typography.titleMedium
                    )
                },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            "Masukkan Kode Pairing dan Family ID yang tampil di layar HP Orang Tua:",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
                        OutlinedTextField(
                            value = manualCodeInput,
                            onValueChange = {
                                manualCodeInput = it.uppercase().filter { ch -> ch.isLetterOrDigit() }.take(8)
                                manualError = null
                            },
                            label = { Text("Kode Pairing (6–8 karakter)") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = GlassBorder,
                                focusedLabelColor = Accent,
                                unfocusedLabelColor = TextSecondary,
                                cursorColor = Accent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = manualFamilyIdInput,
                            onValueChange = {
                                manualFamilyIdInput = it.trim()
                                manualError = null
                            },
                            label = { Text("Family ID") },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = TextPrimary,
                                unfocusedTextColor = TextPrimary,
                                focusedBorderColor = Accent,
                                unfocusedBorderColor = GlassBorder,
                                focusedLabelColor = Accent,
                                unfocusedLabelColor = TextSecondary,
                                cursorColor = Accent
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                        manualError?.let { err ->
                            Text(
                                err,
                                color = Warning,
                                style = MaterialTheme.typography.bodyMedium
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = !busy && !handled,
                        onClick = {
                            val payload = QrPayload.fromManual(manualFamilyIdInput, manualCodeInput)
                            if (payload == null) {
                                manualError = "Isi Family ID dan kode pairing (6–8 huruf/angka)."
                            } else {
                                manualError = null
                                linkWithPayload(payload)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Accent)
                    ) {
                        Text("Hubungkan", color = BgDeep)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showManualDialog = false }) {
                        Text("Batal", color = TextSecondary)
                    }
                },
                containerColor = BgSurface,
                shape = RoundedCornerShape(20.dp)
            )
        }
    }
}
