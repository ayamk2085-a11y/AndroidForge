package com.familyguard.app.data.model

enum class AppMode { PARENT, CHILD }
enum class ScreenState { ACTIVE, LOCKED }
enum class StreamStatus { REQUESTED, WAITING_PERMISSION, CONNECTING, LIVE, STOPPED }

/** Sisi pengirim ICE candidate. Nilai wire harus sama dengan field "from" di Firestore. */
enum class IceSide(val wire: String) { PARENT("parent"), CHILD("child") }

data class Family(val familyId: String, val createdAt: Long)

data class ChildProfile(
    val childId: String,
    val name: String,
    val registeredAt: Long
)

data class ChildStatus(
    val childId: String,
    val appPackage: String?,
    val appName: String?,
    val screenState: ScreenState,
    val batteryPercent: Int,
    val updatedAt: Long
)

data class ActivityLogEntry(
    val id: String = "",
    val packageName: String,
    val appName: String,
    val startedAt: Long,
    val endedAt: Long? = null
)

data class ChatThread(
    val threadId: String,
    val app: String,
    val contactName: String,
    val lastMessage: String,
    val lastTimestamp: Long,
    val isGroup: Boolean
)

data class ChatMessage(
    val msgId: String,
    val sender: String,
    val text: String,
    val timestamp: Long
)

data class PairingCode(val code: String, val familyId: String, val expiresAt: Long)

data class StreamSession(
    val status: StreamStatus,
    val sessionId: String = "",
    val offerSdp: String? = null,
    val answerSdp: String? = null
)

data class IceCandidate(
    val id: String = "",
    val side: IceSide,
    val sessionId: String = "",
    val sdpMid: String?,
    val sdpMLineIndex: Int,
    val candidate: String
)
