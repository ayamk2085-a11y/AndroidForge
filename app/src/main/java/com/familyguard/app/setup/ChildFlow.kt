package com.familyguard.app.setup

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.familyguard.app.data.AppContainer
import com.familyguard.app.pairing.ChildScannerScreen
import com.familyguard.app.service.MonitoringForegroundService
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary

/** Alur Mode Anak: wizard izin -> scan QR -> (sudah terhubung & layanan pemantauan berjalan). */
@Composable
fun ChildFlow(container: AppContainer) {
    val linked by produceState<Boolean?>(initialValue = null, container) {
        container.prefs.childId.collect { value = it != null }
    }
    var step by rememberSaveable { mutableIntStateOf(0) }

    when (linked) {
        null -> Box(Modifier.fillMaxSize().background(BgDeep))
        true -> ChildLinkedScreen()
        false -> when (step) {
            0 -> ChildSetupWizardScreen(onReady = { step = 1 })
            else -> ChildScannerScreen(container, onLinked = { /* childId tersimpan, flow akan berpindah */ })
        }
    }
}

@Composable
private fun ChildLinkedScreen() {
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, MonitoringForegroundService::class.java)
            )
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .systemBarsPadding()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            "Perangkat ini sudah terhubung",
            style = MaterialTheme.typography.headlineMedium,
            color = TextPrimary,
            textAlign = TextAlign.Center
        )
        GlassCard(Modifier.padding(top = 16.dp)) {
            Text(
                "Pemantauan aktif sedang berjalan. Notifikasi FamilyGuard akan selalu tampil di bilah notifikasi perangkat ini.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center
            )
        }
    }
}
