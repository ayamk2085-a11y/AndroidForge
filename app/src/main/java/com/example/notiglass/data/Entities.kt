package com.example.notiglass.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "notification_log",
    indices = [Index("conversationKey"), Index("timestamp")]
)
data class NotificationLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationKey: String,
    val appPackage: String,
    val appLabel: String,
    val title: String,
    val messageText: String,
    val timestamp: Long
)

@Entity(tableName = "app_filter")
data class AppFilterEntity(
    @PrimaryKey val appPackage: String,
    val appLabel: String,
    val enabled: Boolean
)
