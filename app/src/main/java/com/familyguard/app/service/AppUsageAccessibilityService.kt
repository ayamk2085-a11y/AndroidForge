package com.familyguard.app.service

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class AppUsageAccessibilityService : AccessibilityService() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)

    override fun onServiceConnected() {
        super.onServiceConnected()
        ForegroundAppCoordinator.setAccessibilityActive(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return
        if (ForegroundAppCoordinator.shouldIgnorePackage(applicationContext, pkg)) return

        val timestamp = System.currentTimeMillis()
        serviceScope.launch {
            ForegroundAppCoordinator.onForegroundApp(
                context = applicationContext,
                packageName = pkg,
                timestampMs = timestamp
            )
        }
    }

    override fun onInterrupt() {
        // Tidak ada umpan balik audio/getar yang perlu dihentikan
    }

    override fun onUnbind(intent: Intent?): Boolean {
        ForegroundAppCoordinator.setAccessibilityActive(false)
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        ForegroundAppCoordinator.setAccessibilityActive(false)
        serviceScope.cancel()
        super.onDestroy()
    }
}
