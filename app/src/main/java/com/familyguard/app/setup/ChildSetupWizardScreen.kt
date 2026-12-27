package com.familyguard.app.setup

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.familyguard.app.ui.theme.Accent
import com.familyguard.app.ui.theme.BgDeep
import com.familyguard.app.ui.theme.GlassCard
import com.familyguard.app.ui.theme.GlassPill
import com.familyguard.app.ui.theme.Success
import com.familyguard.app.ui.theme.TextPrimary
import com.familyguard.app.ui.theme.TextSecondary

private data class WizardItem(
    val title: String,
    val description: String,
    val granted: Boolean,
    val actionLabel: String,
    val onAction: () -> Unit
)

private val brandTips = listOf(
    "Xiaomi / Redmi (MIUI / HyperOS)" to
        "Pengaturan > Aplikasi > Kelola aplikasi > FamilyGuard > aktifkan Autostart. " +
        "Lalu Pengaturan > Baterai > Penghemat baterai > Tanpa batasan.",
    "OPPO (ColorOS)" to
        "Pengaturan > Baterai > Penggunaan baterai > FamilyGuard > izinkan aktivitas di latar belakang. " +
        "Cek juga Manajer startup / Auto launch.",
    "realme (realme UI)" to
        "Pengaturan > Baterai, atur FamilyGuard ke 'Tanpa batasan'. " +
        "Izinkan Auto launch di Manajer aplikasi.",
    "vivo / iQOO (Funtouch / OriginOS)" to
        "iManager > Manajer aplikasi > Autostart, aktifkan FamilyGuard. " +
        "Lalu Pengaturan > Baterai > Latar belakang, izinkan."
)

@Composable
fun ChildSetupWizardScreen(onReady: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(PermissionChecks.read(context)) }

    // Status diperbarui setiap kali layar kembali aktif (misalnya dari halaman Pengaturan)
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) status = PermissionChecks.read(context)
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { status = PermissionChecks.read(context) }

    fun openAppInfo() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun openSettings(action: String) {
        runCatching {
            context.startActivity(Intent(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { openAppInfo() }
    }

    fun requestBatteryExemption() {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                    .setData(Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }.onFailure { openAppInfo() }
    }

    val items = listOf(
        WizardItem(
            "Akses Penggunaan",
            "Mengetahui aplikasi yang sedang dibuka anak.",
            status.usageAccess,
            "Buka pengaturan"
        ) { openSettings(Settings.ACTION_USAGE_ACCESS_SETTINGS) },
        WizardItem(
            "Layanan Aksesibilitas",
            "Mendeteksi perpindahan aplikasi. FamilyGuard tidak membaca isi layar.",
            status.accessibility,
            "Buka pengaturan"
        ) { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
        WizardItem(
            "Akses Notifikasi",
            "Membaca notifikasi chat (WhatsApp, Telegram, Instagram) untuk pemantauan.",
            status.notificationListener,
            "Buka pengaturan"
        ) { openSettings(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS) },
        WizardItem(
            "Pengecualian Baterai",
            "Mencegah sistem mematikan pemantauan di latar belakang.",
            status.batteryUnrestricted,
            "Izinkan"
        ) { requestBatteryExemption() },
        WizardItem(
            "Izin Notifikasi",
            "Menampilkan notifikasi persisten bahwa pemantauan sedang aktif.",
            status.postNotifications,
            "Izinkan"
        ) { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
    )

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(BgDeep)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Pengaturan Izin", style = MaterialTheme.typography.headlineMedium, color = TextPrimary)
        Text(
            "Setiap izin diberikan sendiri oleh Anda. Aplikasi tidak mengubahnya secara diam-diam. " +
                "Saat pemantauan aktif, notifikasi FamilyGuard akan selalu tampil di perangkat ini.",
            style = MaterialTheme.typography.bodyMedium,
            color = TextSecondary
        )

        items.forEach { item ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(item.title, style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                        Text(item.description, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                    }
                    Spacer(Modifier.width(12.dp))
                    if (item.granted) {
                        GlassPill(selected = true) {
                            Text("Aktif", color = Success, style = MaterialTheme.typography.labelLarge)
                        }
                    } else {
                        GlassPill(modifier = Modifier.clickable { item.onAction() }) {
                            Text(item.actionLabel, color = Accent, style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Android 13 ke atas (instal APK manual)",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    "Jika tombol Aksesibilitas atau Akses Notifikasi tidak bisa diaktifkan:\n" +
                        "1. Buka Pengaturan > Aplikasi > FamilyGuard.\n" +
                        "2. Tekan ikon titik tiga di pojok kanan atas.\n" +
                        "3. Pilih \"Izinkan pengaturan terbatas\".\n" +
                        "4. Kembali ke halaman ini, lalu aktifkan kembali Aksesibilitas dan Akses Notifikasi.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                GlassPill(modifier = Modifier.clickable { openAppInfo() }) {
                    Text("Buka info aplikasi", color = Accent, style = MaterialTheme.typography.labelLarge)
                }
            }
        }

        GlassCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Pengaturan khusus merek HP",
                    style = MaterialTheme.typography.titleMedium,
                    color = TextPrimary
                )
                Text(
                    "Beberapa merek mematikan aplikasi di latar belakang. Nama menu dapat berbeda sesuai versi ROM.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
                brandTips.forEach { (brand, tip) ->
                    Text(brand, style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                    Text(tip, style = MaterialTheme.typography.bodyMedium, color = TextSecondary)
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onReady,
            enabled = status.allGranted,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Lanjut ke pairing QR")
        }
        if (!status.allGranted) {
            Text(
                "Lengkapi semua izin di atas untuk melanjutkan.",
                style = MaterialTheme.typography.bodyMedium,
                color = TextSecondary,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}
