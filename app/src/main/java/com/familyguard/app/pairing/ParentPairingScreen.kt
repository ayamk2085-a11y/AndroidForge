package com.familyguard.app.pairing

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.familyguard.app.data.AppContainer
import com.familyguard.app.ui.theme.Accent
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.GlassPill
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary
import com.familyguard.app.ui.theme.Warning
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@Composable
fun ParentPairingScreen(container: AppContainer, onOpenDashboard: (() -> Unit)? = null) {
    val scope = rememberCoroutineScope()
    var familyId by remember { mutableStateOf<String?>(null) }
    var payload by remember { mutableStateOf<QrPayload?>(null) }
    var expiresAt by remember { mutableLongStateOf(0L) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(true) }

    suspend fun issueCode(fid: String) {
        loading = true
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
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Mode Orang Tua", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        Text(
            "Scan QR ini dari HP anak untuk menghubungkan perangkat.",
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
                        Image(
                            bitmap = bitmap.asImageBitmap(),
                            contentDescription = "QR pairing",
                            modifier = Modifier.size(260.dp).clip(RoundedCornerShape(16.dp))
                        )
                        Spacer(Modifier.height(12.dp))
                        val minutes = remaining / 60
                        val seconds = remaining % 60
                        Text(
                            "Berlaku $minutes:${"%02d".format(seconds)} lagi",
                            style = MaterialTheme.typography.bodyMedium,
                            color = TextSecondary
                        )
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

        GlassPill(
            modifier = Modifier.clickable {
                val fid = familyId ?: return@clickable
                scope.launch { issueCode(fid) }
            }
        ) {
            Text("Buat kode baru", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
        }

        if (onOpenDashboard != null && !familyId.isNullOrBlank()) {
            GlassPill(
                selected = true,
                modifier = Modifier.clickable { onOpenDashboard() }
            ) {
                Text(
                    "Buka Dashboard Pemantauan",
                    color = TextPrimary,
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}
