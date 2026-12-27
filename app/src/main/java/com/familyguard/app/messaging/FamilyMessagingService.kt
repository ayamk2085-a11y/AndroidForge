package com.familyguard.app.messaging

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.service.MediaProjectionRequestActivity
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking

class FamilyMessagingService : FirebaseMessagingService() {

    override fun onMessageReceived(remoteMessage: RemoteMessage) {
        val data = remoteMessage.data
        val type = data["type"] ?: data["action"] ?: return
        if (type != ACTION_START_STREAM) return

        val app = application as? FamilyGuardApp ?: return
        val prefs = app.container.prefs
        val isLinkedChild = runBlocking {
            prefs.mode.first() == AppMode.CHILD &&
                !prefs.familyId.first().isNullOrBlank() &&
                !prefs.childId.first().isNullOrBlank()
        }
        if (!isLinkedChild) return

        showStreamPermissionNotification(sessionId = data["sessionId"].orEmpty())
    }

    override fun onNewToken(token: String) {
        Log.i(TAG, "Token FCM diperbarui (${token.take(8)}...)")
    }

    private fun showStreamPermissionNotification(sessionId: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED
        ) {
            Log.w(TAG, "Izin POST_NOTIFICATIONS belum diberikan; notifikasi permintaan layar dilewati")
            return
        }

        ensureChannel()

        val intent = Intent(this, MediaProjectionRequestActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
            if (sessionId.isNotBlank()) {
                putExtra(EXTRA_SESSION_ID, sessionId)
            }
        }

        val pendingIntent = PendingIntent.getActivity(
            this,
            REQUEST_CODE_START_STREAM,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Permintaan Lihat Layar Live")
            .setContentText("Ketuk untuk menyetujui atau menolak berbagi layar dengan orang tua.")
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID_START_STREAM, notification)
        }.onFailure {
            Log.w(TAG, "Gagal menampilkan notifikasi permintaan layar", it)
        }
    }

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            "Permintaan & peringatan",
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = "Notifikasi permintaan berbagi layar dan peringatan penting"
        }
        manager.createNotificationChannel(channel)
    }

    companion object {
        private const val TAG = "FamilyMessagingService"
        const val CHANNEL_ID = "familyguard_alerts"
        const val ACTION_START_STREAM = "start_stream"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val REQUEST_CODE_START_STREAM = 4001
        private const val NOTIFICATION_ID_START_STREAM = 4001
    }
}
