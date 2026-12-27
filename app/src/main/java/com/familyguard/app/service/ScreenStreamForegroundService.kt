package com.familyguard.app.service

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import com.familyguard.app.FamilyGuardApp
import com.familyguard.app.data.model.AppMode
import com.familyguard.app.data.model.IceSide
import com.familyguard.app.data.model.StreamSession
import com.familyguard.app.data.model.StreamStatus
import com.familyguard.app.webrtc.ScreenStreamController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.webrtc.PeerConnection
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Foreground service berbagi layar (MediaProjection + WebRTC).
 * - Wajib memanggil startForeground(..., FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION) sebelum getMediaProjection().
 * - Wajib mendaftarkan MediaProjection.Callback() sebelum createVirtualDisplay() (API 34+).
 * - Intent hasil izin tidak pernah disimpan atau dipakai ulang pada sesi baru.
 */
class ScreenStreamForegroundService : Service() {

    private val serviceJob = SupervisorJob()
    private val serviceScope = CoroutineScope(serviceJob + Dispatchers.IO)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val stopping = AtomicBoolean(false)

    private var mediaProjection: MediaProjection? = null
    private var projectionCallback: MediaProjection.Callback? = null
    private var streamController: ScreenStreamController? = null
    private var observeStreamJob: Job? = null
    private var observeCandidatesJob: Job? = null

    private var activeFamilyId: String = ""
    private var activeChildId: String = ""
    private var activeSessionId: String = ""

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopStreamAndSelf(notifyBackendStopped = true)
            return START_NOT_STICKY
        }

        // Langkah 1 (wajib API 29+/34+): masuk foreground bertipe mediaProjection SEBELUM getMediaProjection()
        startInForeground()

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val resultData: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }
        val extraSessionId = intent?.getStringExtra(EXTRA_SESSION_ID).orEmpty()

        // Bersihkan ekstra agar Intent izin tidak tersimpan ulang
        intent?.removeExtra(EXTRA_RESULT_DATA)

        if (resultCode != Activity.RESULT_OK || resultData == null) {
            Log.w(TAG, "Hasil izin MediaProjection tidak valid")
            stopStreamAndSelf(notifyBackendStopped = false)
            return START_NOT_STICKY
        }

        // Pastikan sesi lama dibersihkan sebelum membuat sesi baru
        releaseSessionResources()
        stopping.set(false)

        val mpm = getSystemService(MediaProjectionManager::class.java)
        val projection = runCatching {
            mpm?.getMediaProjection(resultCode, resultData)
        }.onFailure {
            Log.e(TAG, "Gagal memanggil getMediaProjection()", it)
        }.getOrNull()

        if (projection == null) {
            stopStreamAndSelf(notifyBackendStopped = true)
            return START_NOT_STICKY
        }

        // Langkah 2 (wajib API 34+): daftarkan Callback SEBELUM createVirtualDisplay()
        val callback = object : MediaProjection.Callback() {
            override fun onStop() {
                Log.i(TAG, "MediaProjection dihentikan oleh sistem/pengguna")
                stopStreamAndSelf(notifyBackendStopped = true)
            }
        }
        projection.registerCallback(callback, mainHandler)
        mediaProjection = projection
        projectionCallback = callback

        startSignalingSession(projection, extraSessionId)
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        releaseSessionResources()
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startInForeground() {
        val stopIntent = Intent(this, ScreenStreamForegroundService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPendingIntent = PendingIntent.getService(
            this,
            REQUEST_CODE_STOP,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setContentTitle("Berbagi Layar Live Aktif")
            .setContentText("Layar perangkat sedang dibagikan ke orang tua.")
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Hentikan", stopPendingIntent)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun startSignalingSession(projection: MediaProjection, extraSessionId: String) {
        serviceScope.launch {
            val app = application as? FamilyGuardApp ?: run {
                stopStreamAndSelf(notifyBackendStopped = false)
                return@launch
            }
            val prefs = app.container.prefs
            val repo = app.container.repo

            if (prefs.mode.first() != AppMode.CHILD) {
                stopStreamAndSelf(notifyBackendStopped = false)
                return@launch
            }
            val familyId = prefs.familyId.first()?.takeIf { it.isNotBlank() } ?: run {
                stopStreamAndSelf(notifyBackendStopped = false)
                return@launch
            }
            val childId = prefs.childId.first()?.takeIf { it.isNotBlank() } ?: run {
                stopStreamAndSelf(notifyBackendStopped = false)
                return@launch
            }

            activeFamilyId = familyId
            activeChildId = childId

            val existing = repo.observeStream(familyId, childId).first()
            val reuseParentOffer = extraSessionId.isNotBlank() &&
                existing?.sessionId == extraSessionId &&
                !existing.offerSdp.isNullOrBlank()

            val sessionId = if (extraSessionId.isNotBlank()) {
                extraSessionId
            } else {
                UUID.randomUUID().toString()
            }
            activeSessionId = sessionId

            if (reuseParentOffer) {
                repo.updateStream(
                    familyId,
                    childId,
                    StreamSession(status = StreamStatus.CONNECTING, sessionId = sessionId)
                )
            } else {
                // Wajib reset sesi sebelum ICE candidate pertama agar firestore.rules lolos
                repo.resetStream(familyId, childId, sessionId, StreamStatus.CONNECTING)
            }

            val controller = ScreenStreamController(
                context = applicationContext,
                sessionId = sessionId,
                onLocalOffer = { offerSdp ->
                    serviceScope.launch {
                        repo.updateStream(
                            familyId,
                            childId,
                            StreamSession(
                                status = StreamStatus.CONNECTING,
                                sessionId = sessionId,
                                offerSdp = offerSdp
                            )
                        )
                    }
                },
                onLocalAnswer = { answerSdp ->
                    serviceScope.launch {
                        repo.updateStream(
                            familyId,
                            childId,
                            StreamSession(
                                status = StreamStatus.CONNECTING,
                                sessionId = sessionId,
                                answerSdp = answerSdp
                            )
                        )
                    }
                },
                onLocalIceCandidate = { candidate ->
                    serviceScope.launch {
                        repo.addIceCandidate(familyId, childId, candidate)
                    }
                },
                onConnectionStateChanged = { iceState ->
                    when (iceState) {
                        PeerConnection.IceConnectionState.CONNECTED,
                        PeerConnection.IceConnectionState.COMPLETED -> {
                            serviceScope.launch {
                                repo.updateStream(
                                    familyId,
                                    childId,
                                    StreamSession(status = StreamStatus.LIVE, sessionId = sessionId)
                                )
                            }
                        }
                        PeerConnection.IceConnectionState.FAILED,
                        PeerConnection.IceConnectionState.CLOSED -> {
                            stopStreamAndSelf(notifyBackendStopped = true)
                        }
                        else -> Unit
                    }
                }
            )
            streamController = controller

            runCatching {
                controller.start(
                    mediaProjection = projection,
                    remoteOfferSdp = if (reuseParentOffer) existing?.offerSdp else null
                )
            }.onFailure { err ->
                Log.e(TAG, "Gagal memulai ScreenStreamController", err)
                stopStreamAndSelf(notifyBackendStopped = true)
                return@launch
            }

            observeStreamJob = serviceScope.launch {
                repo.observeStream(familyId, childId).collect { session ->
                    if (session == null || stopping.get()) return@collect
                    if (session.sessionId.isNotBlank() && session.sessionId != sessionId) return@collect

                    if (session.status == StreamStatus.STOPPED) {
                        stopStreamAndSelf(notifyBackendStopped = false)
                        return@collect
                    }
                    if (!reuseParentOffer && !session.answerSdp.isNullOrBlank()) {
                        controller.applyRemoteAnswer(session.answerSdp)
                    }
                }
            }

            observeCandidatesJob = serviceScope.launch {
                repo.observeIceCandidates(familyId, childId, sessionId).collect { candidates ->
                    if (stopping.get()) return@collect
                    candidates
                        .filter { it.side == IceSide.PARENT }
                        .forEach { controller.addRemoteIceCandidate(it) }
                }
            }
        }
    }

    private fun stopStreamAndSelf(notifyBackendStopped: Boolean) {
        if (!stopping.compareAndSet(false, true)) return

        val fid = activeFamilyId
        val cid = activeChildId
        val sid = activeSessionId

        releaseSessionResources()

        serviceScope.launch {
            if (notifyBackendStopped && fid.isNotBlank() && cid.isNotBlank()) {
                withContext(NonCancellable) {
                    val app = application as? FamilyGuardApp
                    app?.container?.repo?.updateStream(
                        fid,
                        cid,
                        StreamSession(status = StreamStatus.STOPPED, sessionId = sid)
                    )
                }
            }
            mainHandler.post {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun releaseSessionResources() {
        observeStreamJob?.cancel()
        observeStreamJob = null
        observeCandidatesJob?.cancel()
        observeCandidatesJob = null

        streamController?.dispose()
        streamController = null

        val proj = mediaProjection
        val cb = projectionCallback
        mediaProjection = null
        projectionCallback = null

        if (proj != null) {
            if (cb != null) runCatching { proj.unregisterCallback(cb) }
            runCatching { proj.stop() }
        }
    }

    private fun ensureChannel() {
        val nm = getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "Monitoring aktif",
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    companion object {
        private const val TAG = "ScreenStreamService"
        const val CHANNEL_ID = "familyguard_monitor"
        const val ACTION_START = "com.familyguard.app.action.START_STREAM"
        const val ACTION_STOP = "com.familyguard.app.action.STOP_STREAM"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        const val EXTRA_SESSION_ID = "extra_session_id"
        private const val NOTIFICATION_ID = 1002
        private const val REQUEST_CODE_STOP = 1002
    }
}
