package com.familyguard.app.data

import android.content.Context
import com.familyguard.app.BuildConfigHelper
import com.familyguard.app.data.prefs.AppPrefs
import com.familyguard.app.data.repository.FamilyRepository
import com.familyguard.app.data.repository.FirebaseFamilyRepository
import com.familyguard.app.data.repository.MockFamilyRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

/** Wiring dependensi sederhana. Firebase hanya diinisialisasi saat mode mock nonaktif. */
class AppContainer(context: Context) {
    val prefs = AppPrefs(context)

    val repo: FamilyRepository by lazy {
        if (BuildConfigHelper.mockMode) MockFamilyRepository()
        else FirebaseFamilyRepository(FirebaseFirestore.getInstance(), FirebaseAuth.getInstance())
    }
}
