package com.familyguard.app.data.repository

import com.familyguard.app.data.model.*
import kotlinx.coroutines.flow.Flow

/** Kontrak data utama. Implementasi Firebase dan Mock memakai kontrak yang sama. */
interface FamilyRepository {
    suspend fun createFamily(): Result<Family>
    suspend fun createPairingCode(familyId: String): Result<PairingCode>
    suspend fun redeemPairingCode(familyId: String, code: String): Result<PairingCode>
    suspend fun registerChild(familyId: String, pairingCode: String, childName: String): Result<String>

    fun observeChildren(familyId: String): Flow<List<ChildProfile>>
    fun observeChildStatus(familyId: String, childId: String): Flow<ChildStatus?>
    fun observeActivityLog(familyId: String, childId: String): Flow<List<ActivityLogEntry>>
    fun observeChatThreads(familyId: String, childId: String): Flow<List<ChatThread>>
    fun observeMessages(familyId: String, childId: String, threadId: String): Flow<List<ChatMessage>>
    fun observeStream(familyId: String, childId: String): Flow<StreamSession?>
    fun observeIceCandidates(familyId: String, childId: String, sessionId: String): Flow<List<IceCandidate>>

    suspend fun pushStatus(familyId: String, childId: String, status: ChildStatus): Result<Unit>
    suspend fun appendActivity(familyId: String, childId: String, entry: ActivityLogEntry): Result<String>
    suspend fun closeActivity(familyId: String, childId: String, logId: String, endedAt: Long): Result<Unit>
    suspend fun upsertChatThread(familyId: String, childId: String, thread: ChatThread): Result<Unit>
    suspend fun appendMessage(familyId: String, childId: String, threadId: String, msg: ChatMessage): Result<Unit>

    /** Memulai sesi baru: menimpa seluruh dokumen session (offer/answer lama dihapus). */
    suspend fun resetStream(familyId: String, childId: String, sessionId: String, status: StreamStatus): Result<Unit>

    /** Memperbarui sesi berjalan: hanya field non-null (dan sessionId non-blank) yang ditulis. */
    suspend fun updateStream(familyId: String, childId: String, session: StreamSession): Result<Unit>
    suspend fun addIceCandidate(familyId: String, childId: String, candidate: IceCandidate): Result<Unit>
}
