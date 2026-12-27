package com.familyguard.app.service

import android.app.Activity
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.data.model.StreamSession
import com.familyguard.app.data.model.StreamStatus
import com.familyguard.app.messaging.FamilyMessagingService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Activity transparan untuk menampilkan dialog izin berbagi layar resmi sistem Android.
 * Result Intent hanya diteruskan sekali ke ScreenStreamForegroundService dan tidak disimpan ulang.
 */
class MediaProjectionRequestActivity : ComponentActivity() {

    private var requestedSessionId: String = ""
    private var launched: Boolean = false

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val data = result.data
        if (result.resultCode == Activity.RESULT_OK && data != null) {
            val serviceIntent = Intent(this, ScreenStreamForegroundService::class.java).apply {
                action = ScreenStreamForegroundService.ACTION_START
                putExtra(ScreenStreamForegroundService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenStreamForegroundService.EXTRA_RESULT_DATA, data)
                if (requestedSessionId.isNotBlank()) {
                    putExtra(ScreenStreamForegroundService.EXTRA_SESSION_ID, requestedSessionId)
                }
            }
            runCatching {
                ContextCompat.startForegroundService(this, serviceIntent)
            }.onFailure { err ->
                Log.w(TAG, "Gagal menjalankan ScreenStreamForegroundService", err)
                markStoppedAndFinish()
                return@registerForActivityResult
            }
            finish()
        } else {
            markStoppedAndFinish()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedSessionId = intent?.getStringExtra(FamilyMessagingService.EXTRA_SESSION_ID).orEmpty()
        launched = savedInstanceState?.getBoolean(KEY_LAUNCHED, false) ?: false

        if (launched) return

        lifecycleScope.launch {
            val app = application as? FamilyGuardApp ?: run {
                finish()
                return@launch
            }
            val prefs = app.container.prefs
            val isChild = prefs.mode.first() == AppMode.CHILD
            val linked = !prefs.familyId.first().isNullOrBlank() && !prefs.childId.first().isNullOrBlank()
            if (!isChild || !linked) {
                finish()
                return@launch
            }

            val mpm = getSystemService(MediaProjectionManager::class.java)
            if (mpm == null) {
                markStoppedAndFinish()
                return@launch
            }

            launched = true
            runCatching {
                screenCaptureLauncher.launch(mpm.createScreenCaptureIntent())
            }.onFailure { err ->
                Log.w(TAG, "Gagal membuka dialog izin MediaProjection", err)
                markStoppedAndFinish()
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_LAUNCHED, launched)
        super.onSaveInstanceState(outState)
    }

    private fun markStoppedAndFinish() {
        lifecycleScope.launch {
            withTimeoutOrNull(3_000L) {
                withContext(Dispatchers.IO) {
                    val app = application as? FamilyGuardApp ?: return@withContext
                    val prefs = app.container.prefs
                    val fid = prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: return@withContext
                    val cid = prefs.childId.first()?.takeIf { it.isNotBlank() } ?: return@withContext
                    app.container.repo.updateStream(
                        fid,
                        cid,
                        StreamSession(status = StreamStatus.STOPPED, sessionId = requestedSessionId)
                    )
                }
            }
            finish()
        }
    }

    companion object {
        private const val TAG = "MediaProjectionReqAct"
        private const val KEY_LAUNCHED = "key_launched"
    }
}
