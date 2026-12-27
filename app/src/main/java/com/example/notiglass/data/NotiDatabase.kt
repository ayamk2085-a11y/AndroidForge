package com.example.notiglass.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [NotificationLogEntity::class, AppFilterEntity::class],
    version = 1,
    exportSchema = false
)
abstract class NotiDatabase : RoomDatabase() {

    abstract fun dao(): NotiDao

    companion object {
        @Volatile
        private var instance: NotiDatabase? = null

        fun get(context: Context): NotiDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    NotiDatabase::class.java,
                    "notiglass.db"
                ).build().also { instance = it }
            }
    }
}
