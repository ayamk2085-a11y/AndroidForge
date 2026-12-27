package com.example.notiglass.data

import android.content.Context
import kotlinx.coroutines.flow.Flow

/** Pengaturan pengguna disimpan lokal di SharedPreferences. */
class NotiSettings(context: Context) {
    private val prefs = context.getSharedPreferences("notiglass_prefs", Context.MODE_PRIVATE)

    var recording: Boolean
        get() = prefs.getBoolean("recording", true)
        set(value) = prefs.edit().putBoolean("recording", value).apply()

    /** 0 = simpan manual (tidak dihapus otomatis), selain itu jumlah hari. */
    var retentionDays: Int
        get() = prefs.getInt("retention_days", 30)
        set(value) = prefs.edit().putInt("retention_days", value).apply()
}

class NotiRepository(private val dao: NotiDao) {

    fun observeLogs(query: String): Flow<List<NotificationLogEntity>> = dao.observeLogs(query)
    fun observeConversation(key: String): Flow<List<NotificationLogEntity>> = dao.observeConversation(key)
    fun observeCount(): Flow<Int> = dao.observeCount()
    fun observeFilters(): Flow<List<AppFilterEntity>> = dao.observeFilters()

    suspend fun enabledPackages(): List<String> = dao.enabledPackages()

    /** Menyimpan satu notifikasi dengan deduplikasi sederhana (teks sama dalam 60 detik). */
    suspend fun record(entity: NotificationLogEntity) {
        val since = entity.timestamp - 60_000L
        if (dao.countRecent(entity.conversationKey, entity.messageText, since) > 0) return
        dao.insert(entity)
    }

    suspend fun setAppEnabled(pkg: String, label: String, enabled: Boolean) =
        dao.upsertFilter(AppFilterEntity(pkg, label, enabled))

    suspend fun deleteConversation(key: String) = dao.deleteConversation(key)
    suspend fun deleteApp(pkg: String) = dao.deleteApp(pkg)
    suspend fun deleteAll() = dao.deleteAll()

    suspend fun pruneByRetention(retentionDays: Int) {
        if (retentionDays <= 0) return
        val cutoff = System.currentTimeMillis() - retentionDays * 24L * 60 * 60 * 1000
        dao.pruneBefore(cutoff)
    }
}
