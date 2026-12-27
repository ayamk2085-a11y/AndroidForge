package com.example.notiglass.service

import android.app.Notification
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.example.notiglass.data.NotiDatabase
import com.example.notiglass.data.NotiRepository
import com.example.notiglass.data.NotiSettings
import com.example.notiglass.data.NotificationLogEntity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/**
 * Mencatat notifikasi standar HANYA dari aplikasi yang diaktifkan pengguna
 * di tab Filter App. Tidak membaca data privat aplikasi lain.
 */
class NotiListenerService : NotificationListenerService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val pkg = sbn.packageName
        val extras = sbn.notification.extras ?: return
        val settings = NotiSettings(this)
        val repo = NotiRepository(NotiDatabase.get(this).dao())

        scope.launch {
            if (!settings.recording) return@launch
            if (pkg !in repo.enabledPackages()) return@launch

            val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
            val label = appLabel(pkg)
            val now = System.currentTimeMillis()
            val key = "$pkg|$title"

            val messages = extractMessages(extras)
            val texts = if (messages.isNotEmpty()) messages else listOfNotNull(
                extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
            )

            texts.filter { it.isNotBlank() }.forEach { text ->
                repo.record(
                    NotificationLogEntity(
                        conversationKey = key,
                        appPackage = pkg,
                        appLabel = label,
                        title = title,
                        messageText = text,
                        timestamp = now
                    )
                )
            }
            repo.pruneByRetention(settings.retentionDays)
        }
    }

    @Suppress("DEPRECATION")
    private fun extractMessages(extras: Bundle): List<String> {
        val raw = extras.getParcelableArray(Notification.EXTRA_MESSAGES) ?: return emptyList()
        return raw.mapNotNull { parcel ->
            (parcel as? Bundle)?.getCharSequence("text")?.toString()
        }
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: Exception) {
        pkg
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
