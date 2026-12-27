package com.familyguard.app.webrtc

import android.content.Context
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.os.Build
import android.util.DisplayMetrics
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import com.familyguard.app.data.model.IceCandidate as AppIceCandidate
import com.familyguard.app.data.model.IceSide
import org.webrtc.CapturerObserver
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate as WebRtcIceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceTextureHelper
import org.webrtc.VideoCapturer
import org.webrtc.VideoSource
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.min

/**
 * Mengelola sesi WebRTC satu arah (video layar perangkat anak -> orang tua).
 * MediaProjection harus sudah memiliki Callback terdaftar SEBELUM [start] dipanggil.
 */
class ScreenStreamController(
    context: Context,
    private val sessionId: String,
    private val onLocalOffer: (String) -> Unit,
    private val onLocalAnswer: (String) -> Unit,
    private val onLocalIceCandidate: (AppIceCandidate) -> Unit,
    private val onConnectionStateChanged: (PeerConnection.IceConnectionState) -> Unit
) {
    private val appContext = context.applicationContext
    private val disposed = AtomicBoolean(false)
    private val remoteAnswerApplied = AtomicBoolean(false)
    private val addedRemoteCandidateIds = mutableSetOf<String>()

    private var eglBase: EglBase? = null
    private var factory: PeerConnectionFactory? = null
    private var surfaceTextureHelper: SurfaceTextureHelper? = null
    private var videoCapturer: MediaProjectionVideoCapturer? = null
    private var videoSource: VideoSource? = null
    private var videoTrack: VideoTrack? = null
    private var peerConnection: PeerConnection? = null

    fun start(mediaProjection: MediaProjection, remoteOfferSdp: String? = null) {
        if (disposed.get()) return
        ensureFactoryInitialized(appContext)

        val egl = EglBase.create()
        eglBase = egl

        val encoderFactory = DefaultVideoEncoderFactory(egl.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(egl.eglBaseContext)
        val pcFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        factory = pcFactory

        val helper = SurfaceTextureHelper.create("FamilyGuardScreenThread", egl.eglBaseContext)
        surfaceTextureHelper = helper

        val (width, height, densityDpi) = computeCaptureSpec(appContext)
        val source = pcFactory.createVideoSource(true)
        videoSource = source

        val capturer = MediaProjectionVideoCapturer(mediaProjection, densityDpi)
        videoCapturer = capturer
        capturer.initialize(helper, appContext, source.capturerObserver)
        capturer.startCapture(width, height, MAX_FPS)

        val track = pcFactory.createVideoTrack("fg_screen_track", source)
        track.setEnabled(true)
        videoTrack = track

        val rtcConfig = PeerConnection.RTCConfiguration(WebRtcConfig.iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val pc = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (newState != null && !disposed.get()) {
                    onConnectionStateChanged(newState)
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

            override fun onIceCandidate(candidate: WebRtcIceCandidate?) {
                if (candidate == null || disposed.get()) return
                onLocalIceCandidate(
                    AppIceCandidate(
                        side = IceSide.CHILD,
                        sessionId = sessionId,
                        sdpMid = candidate.sdpMid,
                        sdpMLineIndex = candidate.sdpMLineIndex,
                        candidate = candidate.sdp
                    )
                )
            }

            override fun onIceCandidatesRemoved(candidates: Array<out WebRtcIceCandidate>?) = Unit
            override fun onAddStream(stream: MediaStream?) = Unit
            override fun onRemoveStream(stream: MediaStream?) = Unit
            override fun onDataChannel(dataChannel: DataChannel?) = Unit
            override fun onRenegotiationNeeded() = Unit
            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) = Unit
        }) ?: error("Gagal membuat PeerConnection")

        peerConnection = pc
        pc.addTrack(track, listOf("fg_screen_stream"))

        if (!remoteOfferSdp.isNullOrBlank()) {
            answerRemoteOffer(pc, remoteOfferSdp)
        } else {
            createLocalOffer(pc)
        }
    }

    fun applyRemoteAnswer(answerSdp: String) {
        if (disposed.get() || answerSdp.isBlank()) return
        if (!remoteAnswerApplied.compareAndSet(false, true)) return
        val pc = peerConnection ?: return
        val description = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(SimpleSdpObserver("setRemoteAnswer"), description)
    }

    fun addRemoteIceCandidate(candidate: AppIceCandidate) {
        if (disposed.get()) return
        if (candidate.sessionId != sessionId) return
        val key = candidate.id.ifBlank { "${candidate.sdpMid}|${candidate.sdpMLineIndex}|${candidate.candidate}" }
        synchronized(addedRemoteCandidateIds) {
            if (!addedRemoteCandidateIds.add(key)) return
        }
        val pc = peerConnection ?: return
        pc.addIceCandidate(
            WebRtcIceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.candidate)
        )
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return

        runCatching { videoTrack?.setEnabled(false) }
        runCatching { videoCapturer?.stopCapture() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null

        runCatching { videoTrack?.dispose() }
        videoTrack = null

        runCatching { videoCapturer?.dispose() }
        videoCapturer = null

        runCatching { videoSource?.dispose() }
        videoSource = null

        runCatching { surfaceTextureHelper?.dispose() }
        surfaceTextureHelper = null

        runCatching { factory?.dispose() }
        factory = null

        runCatching { eglBase?.release() }
        eglBase = null
    }

    private fun createLocalOffer(pc: PeerConnection) {
        val constraints = MediaConstraints()
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null || disposed.get()) return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(p0: SessionDescription?) = Unit
                    override fun onSetSuccess() {
                        if (!disposed.get()) onLocalOffer(desc.description)
                    }
                    override fun onCreateFailure(error: String?) {
                        Log.w(TAG, "createLocalOffer nested failure: $error")
                    }
                    override fun onSetFailure(error: String?) {
                        Log.w(TAG, "setLocalDescription(offer) gagal: $error")
                    }
                }, desc)
            }

            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String?) {
                Log.w(TAG, "createOffer gagal: $error")
            }
            override fun onSetFailure(error: String?) = Unit
        }, constraints)
    }

    private fun answerRemoteOffer(pc: PeerConnection, offerSdp: String) {
        val offerDesc = SessionDescription(SessionDescription.Type.OFFER, offerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onSetSuccess() {
                if (disposed.get()) return
                pc.createAnswer(object : SdpObserver {
                    override fun onCreateSuccess(answerDesc: SessionDescription?) {
                        if (answerDesc == null || disposed.get()) return
                        pc.setLocalDescription(object : SdpObserver {
                            override fun onCreateSuccess(p0: SessionDescription?) = Unit
                            override fun onSetSuccess() {
                                if (!disposed.get()) onLocalAnswer(answerDesc.description)
                            }
                            override fun onCreateFailure(error: String?) = Unit
                            override fun onSetFailure(error: String?) {
                                Log.w(TAG, "setLocalDescription(answer) gagal: $error")
                            }
                        }, answerDesc)
                    }

                    override fun onSetSuccess() = Unit
                    override fun onCreateFailure(error: String?) {
                        Log.w(TAG, "createAnswer gagal: $error")
                    }
                    override fun onSetFailure(error: String?) = Unit
                }, MediaConstraints())
            }

            override fun onCreateFailure(error: String?) = Unit
            override fun onSetFailure(error: String?) {
                Log.w(TAG, "setRemoteDescription(offer) gagal: $error")
            }
        }, offerDesc)
    }

    private fun computeCaptureSpec(context: Context): Triple<Int, Int, Int> {
        val wm = context.getSystemService(WindowManager::class.java)
        val densityDpi = context.resources.displayMetrics.densityDpi
        val rawW: Int
        val rawH: Int

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = wm.currentWindowMetrics.bounds
            rawW = bounds.width()
            rawH = bounds.height()
        } else {
            val metrics = DisplayMetrics()
            @Suppress("DEPRECATION")
            wm.defaultDisplay.getRealMetrics(metrics)
            rawW = metrics.widthPixels
            rawH = metrics.heightPixels
        }

        val scale = if (rawW >= rawH) {
            min(1f, min(MAX_LONG_SIDE.toFloat() / rawW, MAX_SHORT_SIDE.toFloat() / rawH))
        } else {
            min(1f, min(MAX_SHORT_SIDE.toFloat() / rawW, MAX_LONG_SIDE.toFloat() / rawH))
        }

        // Pastikan genap agar aman bagi encoder hardware H.264/VP8
        val width = ((rawW * scale).toInt().coerceAtLeast(2)) and 1.inv()
        val height = ((rawH * scale).toInt().coerceAtLeast(2)) and 1.inv()
        return Triple(width, height, densityDpi)
    }

    private class SimpleSdpObserver(private val tag: String) : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) = Unit
        override fun onSetSuccess() = Unit
        override fun onCreateFailure(error: String?) {
            Log.w(TAG, "$tag create failure: $error")
        }
        override fun onSetFailure(error: String?) {
            Log.w(TAG, "$tag set failure: $error")
        }
    }

    /**
     * VideoCapturer kustom berbasis instance MediaProjection tunggal (tidak memanggil
     * getMediaProjection() dua kali sehingga aman untuk kebijakan single-use Android 14+).
     */
    private class MediaProjectionVideoCapturer(
        private val mediaProjection: MediaProjection,
        private val densityDpi: Int
    ) : VideoCapturer {

        private var helper: SurfaceTextureHelper? = null
        private var observer: CapturerObserver? = null
        private var surface: Surface? = null
        private var virtualDisplay: VirtualDisplay? = null

        override fun initialize(
            surfaceTextureHelper: SurfaceTextureHelper?,
            applicationContext: Context?,
            capturerObserver: CapturerObserver?
        ) {
            helper = surfaceTextureHelper
            observer = capturerObserver
        }

        override fun startCapture(width: Int, height: Int, framerate: Int) {
            val sth = helper ?: return
            val obs = observer ?: return
            sth.setTextureSize(width, height)
            val displaySurface = Surface(sth.surfaceTexture)
            surface = displaySurface

            virtualDisplay = mediaProjection.createVirtualDisplay(
                "FamilyGuardScreen",
                width,
                height,
                densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                displaySurface,
                null,
                sth.handler
            )
            obs.onCapturerStarted(true)
            sth.startListening { frame -> obs.onFrameCaptured(frame) }
        }

        override fun stopCapture() {
            runCatching { helper?.stopListening() }
            runCatching { virtualDisplay?.release() }
            virtualDisplay = null
            runCatching { surface?.release() }
            surface = null
            runCatching { observer?.onCapturerStopped() }
        }

        override fun changeCaptureFormat(width: Int, height: Int, framerate: Int) {
            helper?.setTextureSize(width, height)
            virtualDisplay?.resize(width, height, densityDpi)
        }

        override fun dispose() {
            stopCapture()
            helper = null
            observer = null
        }

        override fun isScreencast(): Boolean = true
    }

    companion object {
        private const val TAG = "ScreenStreamCtrl"
        private const val MAX_SHORT_SIDE = 720
        private const val MAX_LONG_SIDE = 1280
        private const val MAX_FPS = 15

        private val factoryInitialized = AtomicBoolean(false)

        private fun ensureFactoryInitialized(context: Context) {
            if (!factoryInitialized.compareAndSet(false, true)) return
            val options = PeerConnectionFactory.InitializationOptions.builder(context)
                .setEnableInternalTracer(false)
                .createInitializationOptions()
            PeerConnectionFactory.initialize(options)
        }
    }
}
