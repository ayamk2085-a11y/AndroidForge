package com.familyguard.app.data.repository

import com.familyguard.app.data.model.*
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date

class FirebaseFamilyRepository(
    private val db: FirebaseFirestore,
    private val auth: FirebaseAuth
) : FamilyRepository {

    private fun familyRef(familyId: String) =
        db.collection("families").document(familyId)

    private fun childRef(familyId: String, childId: String) =
        familyRef(familyId).collection("children").document(childId)

    private fun streamSessionRef(familyId: String, childId: String) =
        childRef(familyId, childId).collection("stream").document("session")

    private suspend fun ensureAuth(): String =
        auth.currentUser?.uid ?: auth.signInAnonymously().await().user!!.uid

    override suspend fun createFamily(): Result<Family> = runCatching {
        val uid = ensureAuth()
        val doc = db.collection("families").document()
        val now = System.currentTimeMillis()
        doc.set(mapOf("createdAt" to now, "ownerUid" to uid)).await()
        doc.collection("members").document(uid).set(mapOf("role" to "parent")).await()
        Family(doc.id, now)
    }

    override suspend fun createPairingCode(familyId: String): Result<PairingCode> = runCatching {
        val chars = ('A'..'Z') + ('0'..'9')
        val code = (1..8).map { chars.random() }.joinToString("")
        val expiresAt = System.currentTimeMillis() + 10 * 60_000L
        familyRef(familyId).collection("pairingCodes").document(code)
            .set(mapOf("familyId" to familyId, "expiresAt" to Timestamp(Date(expiresAt)))).await()
        PairingCode(code, familyId, expiresAt)
    }

    override suspend fun redeemPairingCode(familyId: String, code: String): Result<PairingCode> = runCatching {
        ensureAuth()
        val doc = try {
            familyRef(familyId).collection("pairingCodes").document(code).get().await()
        } catch (e: FirebaseFirestoreException) {
            // Rules menolak get() pada dokumen yang tidak ada atau sudah kedaluwarsa
            if (e.code == FirebaseFirestoreException.Code.PERMISSION_DENIED) {
                throw IllegalStateException("Kode tidak ditemukan atau sudah kedaluwarsa", e)
            }
            throw e
        }
        check(doc.exists()) { "Kode tidak ditemukan atau sudah kedaluwarsa" }
        val expiresAt = doc.getTimestamp("expiresAt")?.toDate()?.time ?: 0L
        check(expiresAt > System.currentTimeMillis()) { "Kode tidak ditemukan atau sudah kedaluwarsa" }
        PairingCode(code, familyId, expiresAt)
    }

    override suspend fun registerChild(
        familyId: String,
        pairingCode: String,
        childName: String
    ): Result<String> = runCatching {
        val uid = ensureAuth()
        val childDoc = familyRef(familyId).collection("children").document()
        // Urutan penting: members/{uid} lebih dulu agar rules isChildDevice lolos saat menulis children/{childId}
        familyRef(familyId).collection("members").document(uid)
            .set(mapOf("role" to "child", "childId" to childDoc.id, "pairingCode" to pairingCode)).await()
        childDoc.set(mapOf("name" to childName, "registeredAt" to System.currentTimeMillis())).await()
        childDoc.id
    }

    override fun observeChildren(familyId: String): Flow<List<ChildProfile>> = callbackFlow {
        val reg = familyRef(familyId).collection("children")
            .orderBy("registeredAt", Query.Direction.ASCENDING)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.map { d ->
                    ChildProfile(
                        childId = d.id,
                        name = d.getString("name").orEmpty().ifBlank { "Perangkat Anak" },
                        registeredAt = d.getLong("registeredAt") ?: 0L
                    )
                }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    override fun observeChildStatus(familyId: String, childId: String): Flow<ChildStatus?> = callbackFlow {
        val reg = childRef(familyId, childId).collection("status").document("current")
            .addSnapshotListener { snap, _ ->
                trySend(snap?.takeIf { it.exists() }?.let {
                    ChildStatus(
                        childId = childId,
                        appPackage = it.getString("appPackage"),
                        appName = it.getString("appName"),
                        screenState = runCatching { ScreenState.valueOf(it.getString("screenState") ?: "ACTIVE") }
                            .getOrDefault(ScreenState.ACTIVE),
                        batteryPercent = it.getLong("batteryPercent")?.toInt() ?: 0,
                        updatedAt = it.getLong("updatedAt") ?: 0L
                    )
                })
            }
        awaitClose { reg.remove() }
    }

    override fun observeActivityLog(familyId: String, childId: String): Flow<List<ActivityLogEntry>> = callbackFlow {
        val reg = childRef(familyId, childId).collection("activityLogs")
            .orderBy("startedAt", Query.Direction.DESCENDING)
            .limit(200)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.map {
                    ActivityLogEntry(
                        id = it.id,
                        packageName = it.getString("packageName") ?: "",
                        appName = it.getString("appName") ?: "",
                        startedAt = it.getLong("startedAt") ?: 0L,
                        endedAt = it.getLong("endedAt")
                    )
                }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    override fun observeChatThreads(familyId: String, childId: String): Flow<List<ChatThread>> = callbackFlow {
        val reg = childRef(familyId, childId).collection("chats")
            .orderBy("lastTimestamp", Query.Direction.DESCENDING)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.map {
                    ChatThread(
                        threadId = it.id,
                        app = it.getString("app") ?: "",
                        contactName = it.getString("contactName") ?: "",
                        lastMessage = it.getString("lastMessage") ?: "",
                        lastTimestamp = it.getLong("lastTimestamp") ?: 0L,
                        isGroup = it.getBoolean("isGroup") ?: false
                    )
                }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    override fun observeMessages(
        familyId: String,
        childId: String,
        threadId: String
    ): Flow<List<ChatMessage>> = callbackFlow {
        val reg = childRef(familyId, childId).collection("chats").document(threadId).collection("messages")
            .orderBy("timestamp", Query.Direction.ASCENDING)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.map {
                    ChatMessage(
                        msgId = it.id,
                        sender = it.getString("sender") ?: "",
                        text = it.getString("text") ?: "",
                        timestamp = it.getLong("timestamp") ?: 0L
                    )
                }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    override fun observeStream(familyId: String, childId: String): Flow<StreamSession?> = callbackFlow {
        val reg = streamSessionRef(familyId, childId).addSnapshotListener { snap, _ ->
            trySend(snap?.takeIf { it.exists() }?.let {
                StreamSession(
                    status = runCatching { StreamStatus.valueOf(it.getString("status") ?: "STOPPED") }
                        .getOrDefault(StreamStatus.STOPPED),
                    sessionId = it.getString("sessionId") ?: "",
                    offerSdp = it.getString("offerSdp"),
                    answerSdp = it.getString("answerSdp")
                )
            })
        }
        awaitClose { reg.remove() }
    }

    override fun observeIceCandidates(
        familyId: String,
        childId: String,
        sessionId: String
    ): Flow<List<IceCandidate>> = callbackFlow {
        val reg = streamSessionRef(familyId, childId).collection("candidates")
            .whereEqualTo("sessionId", sessionId)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { d ->
                    val side = when (d.getString("from")) {
                        IceSide.PARENT.wire -> IceSide.PARENT
                        IceSide.CHILD.wire -> IceSide.CHILD
                        else -> return@mapNotNull null
                    }
                    IceCandidate(
                        id = d.id,
                        side = side,
                        sessionId = d.getString("sessionId") ?: "",
                        sdpMid = d.getString("sdpMid"),
                        sdpMLineIndex = d.getLong("sdpMLineIndex")?.toInt() ?: 0,
                        candidate = d.getString("candidate") ?: return@mapNotNull null
                    )
                }.orEmpty())
            }
        awaitClose { reg.remove() }
    }

    override suspend fun pushStatus(familyId: String, childId: String, status: ChildStatus): Result<Unit> = runCatching {
        childRef(familyId, childId).collection("status").document("current").set(
            mapOf(
                "appPackage" to status.appPackage,
                "appName" to status.appName,
                "screenState" to status.screenState.name,
                "batteryPercent" to status.batteryPercent,
                "updatedAt" to status.updatedAt
            )
        ).await()
        Unit
    }

    override suspend fun appendActivity(
        familyId: String,
        childId: String,
        entry: ActivityLogEntry
    ): Result<String> = runCatching {
        childRef(familyId, childId).collection("activityLogs").add(
            mapOf(
                "packageName" to entry.packageName,
                "appName" to entry.appName,
                "startedAt" to entry.startedAt,
                "endedAt" to entry.endedAt
            )
        ).await().id
    }

    override suspend fun closeActivity(
        familyId: String,
        childId: String,
        logId: String,
        endedAt: Long
    ): Result<Unit> = runCatching {
        childRef(familyId, childId).collection("activityLogs").document(logId)
            .update("endedAt", endedAt).await()
        Unit
    }

    override suspend fun upsertChatThread(
        familyId: String,
        childId: String,
        thread: ChatThread
    ): Result<Unit> = runCatching {
        childRef(familyId, childId).collection("chats").document(thread.threadId).set(
            mapOf(
                "app" to thread.app,
                "contactName" to thread.contactName,
                "lastMessage" to thread.lastMessage,
                "lastTimestamp" to thread.lastTimestamp,
                "isGroup" to thread.isGroup
            ),
            SetOptions.merge()
        ).await()
        Unit
    }

    override suspend fun appendMessage(
        familyId: String,
        childId: String,
        threadId: String,
        msg: ChatMessage
    ): Result<Unit> = runCatching {
        childRef(familyId, childId).collection("chats").document(threadId)
            .collection("messages").document(msg.msgId).set(
                mapOf("sender" to msg.sender, "text" to msg.text, "timestamp" to msg.timestamp)
            ).await()
        Unit
    }

    override suspend fun resetStream(
        familyId: String,
        childId: String,
        sessionId: String,
        status: StreamStatus
    ): Result<Unit> = runCatching {
        // Tanpa merge: offer/answer dari sesi sebelumnya ikut terhapus
        streamSessionRef(familyId, childId).set(
            mapOf("sessionId" to sessionId, "status" to status.name)
        ).await()
        Unit
    }

    override suspend fun updateStream(
        familyId: String,
        childId: String,
        session: StreamSession
    ): Result<Unit> = runCatching {
        val data = mutableMapOf<String, Any>("status" to session.status.name)
        if (session.sessionId.isNotBlank()) data["sessionId"] = session.sessionId
        session.offerSdp?.let { data["offerSdp"] = it }
        session.answerSdp?.let { data["answerSdp"] = it }
        streamSessionRef(familyId, childId).set(data, SetOptions.merge()).await()
        Unit
    }

    override suspend fun addIceCandidate(
        familyId: String,
        childId: String,
        candidate: IceCandidate
    ): Result<Unit> = runCatching {
        streamSessionRef(familyId, childId).collection("candidates").add(
            mapOf(
                "from" to candidate.side.wire,
                "sessionId" to candidate.sessionId,
                "sdpMid" to candidate.sdpMid,
                "sdpMLineIndex" to candidate.sdpMLineIndex,
                "candidate" to candidate.candidate
            )
        ).await()
        Unit
    }
}
