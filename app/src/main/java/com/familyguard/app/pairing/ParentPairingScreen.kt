package com.familyguard.app.pairing

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.familyguard.app.data.AppContainer
import com.familyguard.app.ui.theme.Accent
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.GlassBorder
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.GlassPill
import com.familyguard.app.ui.theme.Success
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary
import com.familyguard.app.ui.theme.Warning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ParentPairingScreen(container: AppContainer, onOpenDashboard: (() -> Unit)? = null) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var familyId by remember { mutableStateOf<String?>(null) }
    var payload by remember { mutableStateOf<QrPayload?>(null) }
    var expiresAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    var infoMessage by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }
    var savingQr by remember { mutableStateOf(false) }

    suspend fun issueCode(fid: String) {
        loading = true
        infoMessage = null
        container.repo.createPairingCode(fid)
            .onSuccess {
                payload = QrPayload(fid, it.code)
                expiresAt = it.expiresAt
                error = null
            }
            .onFailure { error = it.message ?: "Gagal membuat kode" }
        loading = false
    }

    LaunchedEffect(Unit) {
        val fid = container.prefs.familyId.first()
            ?: container.repo.createFamily().onFailure { error = it.message }.getOrNull()?.familyId
        if (fid != null) {
            container.prefs.saveLink(fid, null)
            familyId = fid
            issueCode(fid)
        } else {
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(1000)
        }
    }

    val bitmap = remember(payload) { payload?.let { QrCodeUtils.encode(it.toJson()) } }
    val remaining = ((expiresAt - now) / 1000).coerceAtLeast(0L)
    val expired = payload != null && remaining == 0L

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Mode Orang Tua", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        Text(
            "Scan QR ini dari HP anak, simpan ke galeri untuk dikirim, atau salin kode manual.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary,
            textAlign = TextAlign.Center
        )

        GlassCard(Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                when {
                    loading -> CircularProgressIndicator(color = Accent)
                    bitmap != null && !expired -> {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .background(Color.White)
                                .padding(10.dp)
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = "QR pairing",
                                modifier = Modifier.size(240.dp)
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        val minutes = remaining / 60
                        val seconds = remaining % 60
                        Text(
                            "Berlaku $minutes:${"%02d".format(seconds)} lagi",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )

                        Spacer(Modifier.height(12.dp))
                        HorizontalDivider(color = GlassBorder)
                        Spacer(Modifier.height(8.dp))

                        val activePayload = payload
                        if (activePayload != null) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Kode Pairing", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    Text(
                                        activePayload.code,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = Accent
                                    )
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(activePayload.code))
                                    infoMessage = "Kode pairing disalin"
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin kode", tint = TextPrimary)
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("Family ID", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                    Text(
                                        activePayload.familyId,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontFamily = FontFamily.Monospace,
                                        color = TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                IconButton(onClick = {
                                    clipboard.setText(AnnotatedString(activePayload.familyId))
                                    infoMessage = "Family ID disalin"
                                }) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = "Salin Family ID", tint = TextPrimary)
                                }
                            }
                        }
                    }
                    expired -> Text(
                        "Kode sudah kedaluwarsa. Tekan tombol di bawah untuk membuat kode baru.",
                        color = Warning,
                        textAlign = TextAlign.Center
                    )
                    else -> Text(error ?: "Menyiapkan kode...", color = Warning, textAlign = TextAlign.Center)
                }
            }
        }

        infoMessage?.let { msg ->
            Text(
                msg,
                style = MaterialTheme.typography.bodyMedium,
                color = Success,
                textAlign = TextAlign.Center
            )
        }

        val currentPayload = payload
        if (bitmap != null && !expired && currentPayload != null) {
            GlassPill(
                selected = false,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !savingQr) {
                        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            infoMessage = "Android 8/9: silakan screenshot layar QR ini"
                            return@clickable
                        }
                        savingQr = true
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                saveQrToGallery(context, bitmap, currentPayload.code)
                            }
                            savingQr = false
                            infoMessage = result.fold(
                                onSuccess = { "QR tersimpan di Galeri (Pictures/FamilyGuard)" },
                                onFailure = { "Gagal menyimpan QR: ${it.message ?: "coba screenshot"}" }
                            )
                        }
                    }
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, tint = Accent, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (savingQr) "Menyimpan..." else "Simpan QR ke Galeri",
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        GlassPill(
            modifier = Modifier
                .fillMaxWidth()
                .clickable {
                    val fid = familyId ?: return@clickable
                    scope.launch { issueCode(fid) }
                }
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("Buat kode baru", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
            }
        }

        if (onOpenDashboard != null && !familyId.isNullOrBlank()) {
            GlassPill(
                selected = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onOpenDashboard() }
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Text(
                        "Buka Dashboard Pemantauan",
                        color = TextPrimary,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

private fun saveQrToGallery(context: Context, bitmap: Bitmap, code: String): Result<Unit> = runCatching {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
        error("Perlu Android 10+ atau gunakan screenshot layar")
    }
    val fileName = "FamilyGuard_QR_${code}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/FamilyGuard")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Tidak bisa membuat file di Galeri")
    try {
        resolver.openOutputStream(uri)?.use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) { "Gagal menulis PNG" }
        } ?: error("OutputStream null")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Throwable) {
        runCatching { resolver.delete(uri, null, null) }
        throw e
    }
}
