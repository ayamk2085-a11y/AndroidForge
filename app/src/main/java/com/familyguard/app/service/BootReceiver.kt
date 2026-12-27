package com.familyguard.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.content.ContextCompat
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.AppMode
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext as? FamilyGuardApp ?: return
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val prefs = app.container.prefs
                val mode = prefs.mode.first()
                val childId = prefs.childId.first()
                if (mode == AppMode.CHILD && !childId.isNullOrBlank()) {
                    val serviceIntent = Intent(context, MonitoringForegroundService::class.java)
                    runCatching {
                        ContextCompat.startForegroundService(context, serviceIntent)
                    }.onFailure { err ->
                        // Aman terhadap pembatasan foreground service background di Android 12–15 saat boot
                        Log.w(TAG, "Tidak dapat memulai MonitoringForegroundService saat boot", err)
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
