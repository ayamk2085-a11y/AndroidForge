package com.familyguard.app.data.repository

import com.familyguard.app.data.mock.MockBackend
import com.familyguard.app.data.model.*
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

class MockFamilyRepository : FamilyRepository {

    override suspend fun createFamily(): Result<Family> =
        Result.success(Family(MockBackend.newId(), System.currentTimeMillis()))

    override suspend fun createPairingCode(familyId: String): Result<PairingCode> =
        runCatching { MockBackend.createPairingCode(familyId) }

    override suspend fun redeemPairingCode(familyId: String, code: String): Result<PairingCode> =
        MockBackend.redeemPairingCode(code)

    override suspend fun registerChild(
        familyId: String,
        pairingCode: String,
        childName: String
    ): Result<String> = Result.success(MockBackend.newId())

    override fun observeChildren(familyId: String): Flow<List<ChildProfile>> =
        MockBackend.childrenFlow()

    override fun observeChildStatus(familyId: String, childId: String): Flow<ChildStatus?> =
        MockBackend.statusFlow()

    override fun observeActivityLog(familyId: String, childId: String): Flow<List<ActivityLogEntry>> =
        MockBackend.activitiesFlow()

    override fun observeChatThreads(familyId: String, childId: String): Flow<List<ChatThread>> =
        MockBackend.threadsFlow()

    override fun observeMessages(
        familyId: String,
        childId: String,
        threadId: String
    ): Flow<List<ChatMessage>> = MockBackend.messagesFlow(threadId)

    override fun observeStream(familyId: String, childId: String): Flow<StreamSession?> =
        MockBackend.streamFlow()

    override fun observeIceCandidates(
        familyId: String,
        childId: String,
        sessionId: String
    ): Flow<List<IceCandidate>> = flowOf(emptyList())

    override suspend fun pushStatus(familyId: String, childId: String, status: ChildStatus): Result<Unit> =
        Result.success(Unit)

    override suspend fun appendActivity(
        familyId: String,
        childId: String,
        entry: ActivityLogEntry
    ): Result<String> = Result.success(MockBackend.newId())

    override suspend fun closeActivity(
        familyId: String,
        childId: String,
        logId: String,
        endedAt: Long
    ): Result<Unit> = Result.success(Unit)

    override suspend fun upsertChatThread(
        familyId: String,
        childId: String,
        thread: ChatThread
    ): Result<Unit> = Result.success(Unit)

    override suspend fun appendMessage(
        familyId: String,
        childId: String,
        threadId: String,
        msg: ChatMessage
    ): Result<Unit> = Result.success(Unit)

    override suspend fun resetStream(
        familyId: String,
        childId: String,
        sessionId: String,
        status: StreamStatus
    ): Result<Unit> = Result.success(MockBackend.resetStream(sessionId, status))

    override suspend fun updateStream(
        familyId: String,
        childId: String,
        session: StreamSession
    ): Result<Unit> = Result.success(MockBackend.updateStream(session))

    override suspend fun addIceCandidate(
        familyId: String,
        childId: String,
        candidate: IceCandidate
    ): Result<Unit> = Result.success(Unit)
}
