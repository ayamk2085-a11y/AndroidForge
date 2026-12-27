package com.familyguard.app.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.MainActivity
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.data.model.ScreenState
import com.familyguard.app.data.model.StreamStatus
import com.familyguard.app.messaging.FamilyMessagingService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class MonitoringForegroundService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)

    private var pollJob: Job? = null
    private var streamRequestJob: Job? = null
    private var lastNotifiedStreamSessionId: String = ""
    private var receiverRegistered = false
    private var lastEventTimeMs = 0L
    private var lastReportedBattery = -1

    private val systemReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_ON -> {
                    startFallbackPolling()
                    serviceScope.launch {
                        ForegroundAppCoordinator.onScreenStateChanged(
                            context = applicationContext,
                            screenState = ScreenState.ACTIVE
                        )
                    }
                }
                Intent.ACTION_SCREEN_OFF -> {
                    stopFallbackPolling()
                    serviceScope.launch {
                        ForegroundAppCoordinator.onScreenStateChanged(
                            context = applicationContext,
                            screenState = ScreenState.LOCKED
                        )
                    }
                }
                Intent.ACTION_BATTERY_CHANGED -> {
                    val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                    val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
                    if (level >= 0 && scale > 0) {
                        val pct = (level * 100f / scale).toInt().coerceIn(0, 100)
                        ForegroundAppCoordinator.updateBatteryPercent(pct)
                        // Dorong pembaruan baterai hanya saat berubah >= 5% agar hemat tulis Firestore
                        if (lastReportedBattery < 0 || kotlin.math.abs(pct - lastReportedBattery) >= 5) {
                            lastReportedBattery = pct
                            serviceScope.launch {
                                ForegroundAppCoordinator.pushBatteryHeartbeat(applicationContext)
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
        startInForeground()
        registerSystemReceiver()
        lastEventTimeMs = System.currentTimeMillis() - INITIAL_LOOKBACK_MS
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startInForeground()
        serviceScope.launch {
            val app = application as? FamilyGuardApp ?: run {
                stopSelf()
                return@launch
            }
            val prefs = app.container.prefs
            val isChild = prefs.mode.first() == AppMode.CHILD
            val linked = !prefs.familyId.first().isNullOrBlank() && !prefs.childId.first().isNullOrBlank()
            if (!isChild || !linked) {
                Log.i(TAG, "Layanan pemantauan dihentikan: perangkat belum terhubung sebagai Mode Anak")
                stopSelf()
                return@launch
            }

            val initialState = if (ForegroundAppCoordinator.isScreenInteractive(applicationContext)) {
                startFallbackPolling()
                ScreenState.ACTIVE
            } else {
                stopFallbackPolling()
                ScreenState.LOCKED
            }
            ForegroundAppCoordinator.onScreenStateChanged(applicationContext, initialState)
            val familyId = prefs.familyId.first().orEmpty()
            val childId = prefs.childId.first().orEmpty()
            if (familyId.isNotBlank() && childId.isNotBlank()) {
                startStreamRequestObserver(app, familyId, childId)
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopFallbackPolling()
        streamRequestJob?.cancel()
        streamRequestJob = null
        unregisterSystemReceiver()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun registerSystemReceiver() {
        if (receiverRegistered) return
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_BATTERY_CHANGED)
        }
        val stickyBattery = ContextCompat.registerReceiver(
            this,
            systemReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
        receiverRegistered = true

        stickyBattery?.let { b ->
            val level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            if (level >= 0 && scale > 0) {
                val pct = (level * 100f / scale).toInt().coerceIn(0, 100)
                ForegroundAppCoordinator.updateBatteryPercent(pct)
                lastReportedBattery = pct
            }
        }
    }

    private fun unregisterSystemReceiver() {
        if (!receiverRegistered) return
        runCatching { unregisterReceiver(systemReceiver) }
        receiverRegistered = false
    }

    private fun startFallbackPolling() {
        if (pollJob?.isActive == true) return
        pollJob = serviceScope.launch {
            while (isActive) {
                // Fallback hanya berjalan saat layar menyala & Accessibility tidak aktif
                if (ForegroundAppCoordinator.isScreenInteractive(applicationContext) &&
                    !ForegroundAppCoordinator.isAccessibilityActive()
                ) {
                    pollUsageStatsOnce()
                }
                delay(POLL_INTERVAL_MS)
            }
        }
    }

    private fun stopFallbackPolling() {
        pollJob?.cancel()
        pollJob = null
    }

    private suspend fun pollUsageStatsOnce() {
        val usm = getSystemService(UsageStatsManager::class.java) ?: return
        val now = System.currentTimeMillis()
        val start = lastEventTimeMs.coerceAtLeast(now - MAX_LOOKBACK_MS)
        if (now <= start) return

        val events = runCatching { usm.queryEvents(start, now) }.getOrNull() ?: return
        val event = UsageEvents.Event()
        var latestPackage: String? = null
        var latestTime = 0L

        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val isForegroundEvent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                event.eventType == UsageEvents.Event.ACTIVITY_RESUMED
            } else {
                @Suppress("DEPRECATION")
                event.eventType == UsageEvents.Event.MOVE_TO_FOREGROUND
            }
            if (!isForegroundEvent) continue
            val pkg = event.packageName ?: continue
            if (ForegroundAppCoordinator.shouldIgnorePackage(applicationContext, pkg)) continue
            if (event.timeStamp >= latestTime) {
                latestTime = event.timeStamp
                latestPackage = pkg
            }
        }

        lastEventTimeMs = now
        if (!latestPackage.isNullOrBlank()) {
            ForegroundAppCoordinator.onForegroundApp(
                context = applicationContext,
                packageName = latestPackage,
                timestampMs = latestTime.takeIf { it > 0L } ?: now
            )
        }
    }

    private fun startStreamRequestObserver(app: FamilyGuardApp, familyId: String, childId: String) {
        if (streamRequestJob?.isActive == true) return
        streamRequestJob = serviceScope.launch {
            app.container.repo.observeStream(familyId, childId).collect { session ->
                if (session == null || session.status != StreamStatus.REQUESTED) return@collect
                val sid = session.sessionId
                if (sid.isBlank() || sid == lastNotifiedStreamSessionId) return@collect
                lastNotifiedStreamSessionId = sid
                showStreamRequestNotification(sid)
            }
        }
    }

    private fun showStreamRequestNotification(sessionId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Izin POST_NOTIFICATIONS belum diberikan; notifikasi permintaan layar dilewati")
            return
        }

        val nm = getSystemService(NotificationManager::class.java)
        if (nm != null && nm.getNotificationChannel(FamilyMessagingService.CHANNEL_ID) == null) {
            nm.createNotificationChannel(
                NotificationChannel(
                    FamilyMessagingService.CHANNEL_ID,
                    "Permintaan & peringatan",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Notifikasi permintaan berbagi layar dan peringatan penting"
                }
            )
        }

        val intent = Intent(this, MediaProjectionRequestActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            putExtra(FamilyMessagingService.EXTRA_SESSION_ID, sessionId)
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_STREAM_PERMISSION,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, FamilyMessagingService.CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Permintaan Lihat Layar Live")
            .setContentText("Ketuk untuk menyetujui atau menolak berbagi layar dengan orang tua.")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(STREAM_REQUEST_NOTIFICATION_ID, notification)
        }.onFailure {
            Log.w(TAG, "Gagal menampilkan notifikasi permintaan layar", it)
        }
    }

    private fun buildNotification(): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_OPEN,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_lock)
            .setContentTitle("FamilyGuard Aktif")
            .setContentText("Pemantauan perangkat keluarga sedang berjalan.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(pendingIntent)
            .build()
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Monitoring aktif",
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    companion object {
        private const val TAG = "MonitoringService"
        const val CHANNEL_ID = "familyguard_monitor"
        private const val NOTIFICATION_ID = 1001
        private const val REQUEST_CODE_OPEN = 1001
        private const val REQUEST_CODE_STREAM_PERMISSION = 4001
        private const val STREAM_REQUEST_NOTIFICATION_ID = 4001
        private const val POLL_INTERVAL_MS = 4_000L
        private const val INITIAL_LOOKBACK_MS = 60_000L
        private const val MAX_LOOKBACK_MS = 5 * 60_000L
    }
}
