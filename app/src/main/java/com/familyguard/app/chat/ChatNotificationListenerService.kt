package com.familyguard.app.chat

import android.app.Notification
import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationCompat
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.data.model.ChatMessage
import com.familyguard.app.data.model.ChatThread
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.security.MessageDigest
import java.util.Locale

class ChatNotificationListenerService : NotificationListenerService() {

    private data class AppSpec(val key: String, val label: String)

    private data class ParsedMessage(
        val sender: String,
        val text: String,
        val timestamp: Long
    )

    private data class ParsedNotification(
        val appLabel: String,
        val threadId: String,
        val contactName: String,
        val isGroup: Boolean,
        val messages: List<ParsedMessage>
    )

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)

    private val seenLock = Any()
    private val seenMessageKeys = object : LinkedHashMap<String, Boolean>(
        MAX_DEDUP_ENTRIES + 1,
        0.75f,
        true
    ) {
        override fun removeEldestEntry(
            eldest: MutableMap.MutableEntry<String, Boolean>?
        ): Boolean = size > MAX_DEDUP_ENTRIES
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        val posted = sbn ?: return
        val spec = MONITORED_PACKAGES[posted.packageName] ?: return
        val notification = posted.notification ?: return

        // Abaikan summary grup dan notifikasi ongoing (mis. sinkronisasi atau panggilan)
        if ((notification.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((notification.flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val app = application as? FamilyGuardApp ?: return
        val parsed = extractNotification(posted, notification, spec) ?: return

        serviceScope.launch {
            val container = app.container
            if (container.prefs.mode.first() != AppMode.CHILD) return@launch
            val familyId = container.prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: return@launch
            val childId = container.prefs.childId.first()?.takeIf { it.isNotBlank() } ?: return@launch

            // Saring hanya pesan yang belum pernah diproses di cache LRU
            val queued = parsed.messages.mapNotNull { message ->
                val msgHash = buildMessageId(
                    packageName = posted.packageName,
                    threadId = parsed.threadId,
                    sender = message.sender,
                    text = message.text,
                    timestamp = message.timestamp
                )
                if (markIfNew(msgHash)) msgHash to message else null
            }
            if (queued.isEmpty()) return@launch

            val latest = parsed.messages.maxByOrNull { it.timestamp } ?: return@launch
            val thread = ChatThread(
                threadId = parsed.threadId,
                app = parsed.appLabel,
                contactName = parsed.contactName,
                lastMessage = latest.text,
                lastTimestamp = latest.timestamp,
                isGroup = parsed.isGroup
            )

            container.repo.upsertChatThread(familyId, childId, thread)
                .onFailure { Log.w(TAG, "Gagal menyimpan thread chat ${thread.threadId}", it) }

            for ((msgId, item) in queued) {
                val chatMessage = ChatMessage(
                    msgId = msgId,
                    sender = item.sender,
                    text = item.text,
                    timestamp = item.timestamp
                )
                container.repo.appendMessage(familyId, childId, parsed.threadId, chatMessage)
                    .onFailure { err ->
                        val alreadyExists = err is FirebaseFirestoreException &&
                            err.code == FirebaseFirestoreException.Code.PERMISSION_DENIED
                        // Jangan hapus dari cache jika ditolak karena dokumen sudah ada (allow create only)
                        if (!alreadyExists) {
                            removeSeenKey(msgId)
                        }
                        Log.w(TAG, "Gagal menyimpan pesan $msgId", err)
                    }
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun extractNotification(
        sbn: StatusBarNotification,
        notification: Notification,
        spec: AppSpec
    ): ParsedNotification? {
        val extras = notification.extras ?: return null
        val fallbackTimestamp = notification.`when`.takeIf { it > 0L } ?: sbn.postTime
        val extraTitle = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val conversationTitle = extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)
            ?.toString()?.trim().orEmpty()
        val extraIsGroup = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            extras.getBoolean(Notification.EXTRA_IS_GROUP_CONVERSATION, false)
        } else {
            false
        }

        val messagingStyle = NotificationCompat.MessagingStyle
            .extractMessagingStyleFromNotification(notification)

        if (messagingStyle != null) {
            val isGroup = messagingStyle.isGroupConversation || extraIsGroup || conversationTitle.isNotBlank()
            val styleTitle = messagingStyle.conversationTitle?.toString()?.trim().orEmpty()
            val contactName = styleTitle
                .ifEmpty { conversationTitle }
                .ifEmpty { extraTitle }
                .ifEmpty { spec.label }
            val selfName = messagingStyle.user.name?.toString()?.trim().orEmpty()
                .ifEmpty { "Anak" }

            val extracted = messagingStyle.messages.mapNotNull { msg ->
                val text = msg.text?.toString()?.trim().orEmpty()
                if (text.isEmpty()) return@mapNotNull null

                val sender = msg.person?.name?.toString()?.trim()
                    ?.takeIf { it.isNotEmpty() }
                    ?: if (msg.person == null) selfName else contactName
                val timestamp = msg.timestamp.takeIf { it > 0L } ?: fallbackTimestamp

                ParsedMessage(sender = sender, text = text, timestamp = timestamp)
            }.sortedBy { it.timestamp }

            if (extracted.isNotEmpty()) {
                return ParsedNotification(
                    appLabel = spec.label,
                    threadId = buildThreadId(spec.key, contactName, isGroup),
                    contactName = contactName,
                    isGroup = isGroup,
                    messages = extracted
                )
            }
        }

        // Fallback untuk notifikasi tanpa MessagingStyle
        val rawText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.trim()
                ?.takeIf { it.isNotEmpty() }
            ?: return null

        val isGroup = extraIsGroup || conversationTitle.isNotBlank()
        val contactName = conversationTitle
            .ifEmpty { extraTitle }
            .ifEmpty { spec.label }
        val sender = extraTitle.ifEmpty { contactName }

        return ParsedNotification(
            appLabel = spec.label,
            threadId = buildThreadId(spec.key, contactName, isGroup),
            contactName = contactName,
            isGroup = isGroup,
            messages = listOf(
                ParsedMessage(sender = sender, text = rawText, timestamp = fallbackTimestamp)
            )
        )
    }

    private fun markIfNew(key: String): Boolean = synchronized(seenLock) {
        seenMessageKeys.put(key, true) == null
    }

    private fun removeSeenKey(key: String) {
        synchronized(seenLock) {
            seenMessageKeys.remove(key)
        }
    }

    private fun buildThreadId(appKey: String, contactName: String, isGroup: Boolean): String {
        val kind = if (isGroup) "grp" else "dm"
        val slug = contactName
            .lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9_-]+"), "_")
            .trim('_')
            .take(40)
            .ifEmpty { "chat" }
        val digest = sha256Hex("$appKey|$kind|$contactName").take(16)
        // Hanya mengandung [a-z0-9_-], tanpa "/", dan aman sebagai Firestore document ID
        return "${appKey}_${kind}_${slug}_$digest"
    }

    private fun buildMessageId(
        packageName: String,
        threadId: String,
        sender: String,
        text: String,
        timestamp: Long
    ): String = sha256Hex("$packageName|$threadId|$sender|$text|$timestamp").take(32)

    private fun sha256Hex(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return bytes.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val TAG = "ChatNotifListener"
        private const val MAX_DEDUP_ENTRIES = 500

        private val MONITORED_PACKAGES = mapOf(
            "com.whatsapp" to AppSpec(key = "wa", label = "WhatsApp"),
            "com.whatsapp.w4b" to AppSpec(key = "wab", label = "WhatsApp Business"),
            "org.telegram.messenger" to AppSpec(key = "tg", label = "Telegram"),
            "com.instagram.android" to AppSpec(key = "ig", label = "Instagram")
        )
    }
}
