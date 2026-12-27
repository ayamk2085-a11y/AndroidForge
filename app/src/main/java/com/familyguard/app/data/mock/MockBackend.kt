package com.familyguard.app.data.mock

import com.familyguard.app.data.model.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/** Backend tiruan untuk mode uji tanpa Firebase. Data tetap di memori. */
object MockBackend {
    private val status = MutableStateFlow(
        ChildStatus("child-mock", "com.google.android.youtube", "YouTube", ScreenState.ACTIVE, 78, System.currentTimeMillis())
    )
    private val codes = mutableMapOf<String, PairingCode>()
    private val threads = MutableStateFlow(
        listOf(
            ChatThread("t1", "WhatsApp", "Bunda", "Jangan lupa pulang jam 5 ya", System.currentTimeMillis(), false),
            ChatThread("t2", "Telegram", "Kelas 9B", "PR matematika dikumpulkan besok", System.currentTimeMillis() - 3_600_000, true)
        )
    )

    fun statusFlow(): Flow<ChildStatus> = status.asStateFlow()
    fun threadsFlow(): Flow<List<ChatThread>> = threads.asStateFlow()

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
