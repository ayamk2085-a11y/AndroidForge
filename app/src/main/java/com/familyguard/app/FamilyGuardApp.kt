package com.familyguard.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.familyguard.app.data.AppContainer
import com.google.firebase.FirebaseApp

class FamilyGuardApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        if (!BuildConfigHelper.mockMode) {
            FirebaseApp.initializeApp(this)
        }
        container = AppContainer(this)
        createChannels()
    }

    private fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                "familyguard_monitor",
                "Monitoring aktif",
                NotificationManager.IMPORTANCE_LOW
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "familyguard_alerts",
                "Permintaan & peringatan",
                NotificationManager.IMPORTANCE_HIGH
            )
        )
    }
}
