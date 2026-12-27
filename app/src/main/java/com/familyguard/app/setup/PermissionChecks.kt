package com.familyguard.app.setup

import android.Manifest
import android.app.AppOpsManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat

data class PermissionStatus(
    val usageAccess: Boolean,
    val accessibility: Boolean,
    val notificationListener: Boolean,
    val batteryUnrestricted: Boolean,
    val postNotifications: Boolean
) {
    val allGranted: Boolean
        get() = usageAccess && accessibility && notificationListener &&
            batteryUnrestricted && postNotifications
}

object PermissionChecks {
    // Nama kelas relatif terhadap package
    private const val ACCESSIBILITY_CLASS = ".service.AppUsageAccessibilityService"
    private const val LISTENER_CLASS = ".chat.ChatNotificationListenerService"

    fun read(context: Context): PermissionStatus {
        val pkg = context.packageName
        return PermissionStatus(
            usageAccess = hasUsageAccess(context),
            accessibility = containsComponent(
                context,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
                "$pkg$ACCESSIBILITY_CLASS"
            ),
            notificationListener = containsComponent(
                context,
                Settings.Secure.ENABLED_NOTIFICATION_LISTENERS,
                "$pkg$LISTENER_CLASS"
            ),
            batteryUnrestricted = isBatteryUnrestricted(context),
            postNotifications = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        )
    }

    private fun hasUsageAccess(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    /**
     * Mengecek apakah [className] (nama kelas penuh, mis. "com.familyguard.app.service.X")
     * termasuk dalam daftar komponen yang diaktifkan pengguna. Format pendek
     * (pkg/.service.X) maupun penuh (pkg/pkg.service.X) dinormalisasi oleh ComponentName.
     */
    private fun containsComponent(context: Context, key: String, className: String): Boolean {
        val raw = Settings.Secure.getString(context.contentResolver, key) ?: return false
        val target = ComponentName(context, className)
        return raw.split(":")
            .mapNotNull { ComponentName.unflattenFromString(it) }
            .any { it == target }
    }

    private fun isBatteryUnrestricted(context: Context): Boolean {
        val pm = context.getSystemService(PowerManager::class.java)
        return pm.isIgnoringBatteryOptimizations(context.packageName)
    }
}
