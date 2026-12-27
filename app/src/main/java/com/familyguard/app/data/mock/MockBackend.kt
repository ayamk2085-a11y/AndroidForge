package com.familyguard.app.data.mock

import com.familyguard.app.data.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import java.util.UUID

/** Backend tiruan untuk mode uji tanpa Firebase. Data tetap di memori. */
object MockBackend {
    private val now = System.currentTimeMillis()
    private val children = MutableStateFlow(
        listOf(ChildProfile("child-mock", "Perangkat Anak (Demo)", now - 86_400_000L))
    )
    private val status = MutableStateFlow(
        ChildStatus("child-mock", "com.google.android.youtube", "YouTube", ScreenState.ACTIVE, 78, now)
    )
    private val activities = MutableStateFlow(
        listOf(
            ActivityLogEntry("a1", "com.google.android.youtube", "YouTube", now - 900_000L, null),
            ActivityLogEntry("a2", "com.whatsapp", "WhatsApp", now - 3_600_000L, now - 2_700_000L),
            ActivityLogEntry("a3", "org.telegram.messenger", "Telegram", now - 7_200_000L, now - 6_300_000L)
        )
    )
    private val codes = mutableMapOf<String, PairingCode>()
    private val threads = MutableStateFlow(
        listOf(
            ChatThread("t1", "WhatsApp", "Bunda", "Jangan lupa pulang jam 5 ya", now - 120_000L, false),
            ChatThread("t2", "Telegram", "Kelas 9B", "PR matematika dikumpulkan besok", now - 3_600_000L, true)
        )
    )
    private val messages = MutableStateFlow(
        mapOf(
            "t1" to listOf(
                ChatMessage("m1", "Bunda", "Sudah selesai sekolah?", now - 300_000L),
                ChatMessage("m2", "Bunda", "Jangan lupa pulang jam 5 ya", now - 120_000L)
            ),
            "t2" to listOf(
                ChatMessage("m3", "Andi", "Besok ada kuis IPA tidak?", now - 3_900_000L),
                ChatMessage("m4", "Sari", "PR matematika dikumpulkan besok", now - 3_600_000L)
            )
        )
    )
    private val streamSession = MutableStateFlow<StreamSession?>(StreamSession(StreamStatus.STOPPED))

    fun childrenFlow(): Flow<List<ChildProfile>> = children.asStateFlow()
    fun statusFlow(): Flow<ChildStatus> = status.asStateFlow()
    fun activitiesFlow(): Flow<List<ActivityLogEntry>> = activities.asStateFlow()
    fun threadsFlow(): Flow<List<ChatThread>> = threads.asStateFlow()
    fun messagesFlow(threadId: String): Flow<List<ChatMessage>> =
        messages.map { it[threadId].orEmpty() }
    fun streamFlow(): Flow<StreamSession?> = streamSession.asStateFlow()

    fun resetStream(sessionId: String, status: StreamStatus) {
        streamSession.value = StreamSession(status = status, sessionId = sessionId)
    }

    fun updateStream(update: StreamSession) {
        val current = streamSession.value
        streamSession.value = StreamSession(
            status = update.status,
            sessionId = update.sessionId.ifBlank { current?.sessionId.orEmpty() },
            offerSdp = update.offerSdp ?: current?.offerSdp,
            answerSdp = update.answerSdp ?: current?.answerSdp
        )
    }

    suspend fun createPairingCode(familyId: String): PairingCode {
        delay(300)
        val chars = ('A'..'Z') + ('0'..'9')
        val code = (1..8).map { chars.random() }.joinToString("")
        val pc = PairingCode(code, familyId, System.currentTimeMillis() + 10 * 60_000)
        codes[code] = pc
        return pc
    }

    suspend fun redeemPairingCode(code: String): Result<PairingCode> {
        delay(300)
        val pc = codes[code] ?: return Result.failure(IllegalArgumentException("Kode tidak ditemukan"))
        return if (pc.expiresAt < System.currentTimeMillis())
            Result.failure(IllegalStateException("Kode sudah kedaluwarsa"))
        else Result.success(pc)
    }

    fun newId(): String = UUID.randomUUID().toString()
}
