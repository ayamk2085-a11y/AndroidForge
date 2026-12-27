package com.familyguard.app

import com.familyguard.app.BuildConfig

object BuildConfigHelper {
    val turnUrl: String get() = BuildConfig.TURN_URL
    val turnUsername: String get() = BuildConfig.TURN_USERNAME
    val turnCredential: String get() = BuildConfig.TURN_CREDENTIAL
    val mockMode: Boolean get() = BuildConfig.DEBUG_MOCK_MODE
}
