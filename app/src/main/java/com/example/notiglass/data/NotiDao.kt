package com.example.notiglass.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface NotiDao {

    @Insert
    suspend fun insert(entity: NotificationLogEntity): Long

    @Query(
        "SELECT COUNT(*) FROM notification_log " +
            "WHERE conversationKey = :key AND messageText = :text AND timestamp >= :since"
    )
    suspend fun countRecent(key: String, text: String, since: Long): Int

    @Query(
        "SELECT * FROM notification_log " +
            "WHERE :q = '' OR messageText LIKE '%' || :q || '%' OR title LIKE '%' || :q || '%' " +
            "ORDER BY timestamp DESC"
    )
    fun observeLogs(q: String): Flow<List<NotificationLogEntity>>

    @Query("SELECT * FROM notification_log WHERE conversationKey = :key ORDER BY timestamp ASC")
    fun observeConversation(key: String): Flow<List<NotificationLogEntity>>

    @Query("SELECT COUNT(*) FROM notification_log")
    fun observeCount(): Flow<Int>

    @Query("DELETE FROM notification_log WHERE conversationKey = :key")
    suspend fun deleteConversation(key: String)

    @Query("DELETE FROM notification_log WHERE appPackage = :pkg")
    suspend fun deleteApp(pkg: String)

    @Query("DELETE FROM notification_log")
    suspend fun deleteAll()

    @Query("DELETE FROM notification_log WHERE timestamp < :cutoff")
    suspend fun pruneBefore(cutoff: Long)

    @Query("SELECT * FROM app_filter ORDER BY appLabel ASC")
    fun observeFilters(): Flow<List<AppFilterEntity>>

    @Query("SELECT appPackage FROM app_filter WHERE enabled = 1")
    suspend fun enabledPackages(): List<String>

    @Upsert
    suspend fun upsertFilter(filter: AppFilterEntity)
}
