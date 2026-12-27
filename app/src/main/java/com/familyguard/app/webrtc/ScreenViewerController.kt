package com.familyguard.app.webrtc

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.familyguard.app.data.model.IceCandidate as AppIceCandidate
import com.familyguard.app.data.model.IceSide
import org.webrtc.DataChannel
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.IceCandidate as WebRtcIceCandidate
import org.webrtc.MediaConstraints
import org.webrtc.MediaStream
import org.webrtc.MediaStreamTrack
import org.webrtc.PeerConnection
import org.webrtc.PeerConnectionFactory
import org.webrtc.RtpReceiver
import org.webrtc.RtpTransceiver
import org.webrtc.SdpObserver
import org.webrtc.SessionDescription
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Penerima WebRTC satu arah (Mode Orang Tua) untuk menampilkan live screen perangkat anak.
 * Mendukung mode offerer (orang tua meminta layar lebih dulu) maupun answerer.
 */
class ScreenViewerController(
    context: Context,
    private val sessionId: String,
    private val onLocalOffer: (String) -> Unit,
    private val onLocalAnswer: (String) -> Unit,
    private val onLocalIceCandidate: (AppIceCandidate) -> Unit,
    private val onConnectionStateChanged: (PeerConnection.IceConnectionState) -> Unit,
    private val onRemoteVideoStateChanged: (Boolean) -> Unit
) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val disposed = AtomicBoolean(false)
    private val remoteAnswerApplied = AtomicBoolean(false)
    private val addedRemoteCandidateIds = mutableSetOf<String>()

    private val eglBase: EglBase = EglBase.create()
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var remoteVideoTrack: VideoTrack? = null
    private var attachedRenderer: SurfaceViewRenderer? = null

    private fun ensurePeerConnection(): PeerConnection {
        peerConnection?.let { return it }
        WebRtcConfig.ensureInitialized(appContext)

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        val pcFactory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()
        factory = pcFactory

        val rtcConfig = PeerConnection.RTCConfiguration(WebRtcConfig.iceServers()).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
        }

        val pc = pcFactory.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(newState: PeerConnection.SignalingState?) = Unit

            override fun onIceConnectionChange(newState: PeerConnection.IceConnectionState?) {
                if (newState != null && !disposed.get()) {
                    mainHandler.post {
                        if (!disposed.get()) onConnectionStateChanged(newState)
                    }
                }
            }

            override fun onIceConnectionReceivingChange(receiving: Boolean) = Unit
            override fun onIceGatheringChange(newState: PeerConnection.IceGatheringState?) = Unit

            override fun onIceCandidate(candidate: WebRtcIceCandidate?) {
                if (candidate == null || disposed.get()) return
                onLocalIceCandidate(
                    AppIceCandidate(
                        side = IceSide.PARENT,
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

            override fun onAddTrack(receiver: RtpReceiver?, mediaStreams: Array<out MediaStream>?) {
                val track = receiver?.track() as? VideoTrack ?: return
                mainHandler.post {
                    if (disposed.get()) return@post
                    remoteVideoTrack?.let { old ->
                        attachedRenderer?.let { r -> runCatching { old.removeSink(r) } }
                    }
                    track.setEnabled(true)
                    remoteVideoTrack = track
                    attachedRenderer?.let { r -> runCatching { track.addSink(r) } }
                    onRemoteVideoStateChanged(true)
                }
            }
        }) ?: error("Gagal membuat PeerConnection viewer")

        peerConnection = pc
        return pc
    }

    fun startAsOfferer() {
        if (disposed.get()) return
        val pc = ensurePeerConnection()
        pc.addTransceiver(
            MediaStreamTrack.MediaType.MEDIA_TYPE_VIDEO,
            RtpTransceiver.RtpTransceiverInit(RtpTransceiver.RtpTransceiverDirection.RECV_ONLY)
        )
        pc.createOffer(object : SdpObserver {
            override fun onCreateSuccess(desc: SessionDescription?) {
                if (desc == null || disposed.get()) return
                pc.setLocalDescription(object : SdpObserver {
                    override fun onCreateSuccess(p0: SessionDescription?) = Unit
                    override fun onSetSuccess() {
                        if (!disposed.get()) onLocalOffer(desc.description)
                    }
                    override fun onCreateFailure(error: String?) = Unit
                    override fun onSetFailure(error: String?) {
                        Log.w(TAG, "setLocalDescription(offer) gagal: $error")
                    }
                }, desc)
            }
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String?) {
                Log.w(TAG, "createOffer viewer gagal: $error")
            }
            override fun onSetFailure(error: String?) = Unit
        }, MediaConstraints())
    }

    fun startAsAnswerer(remoteOfferSdp: String) {
        if (disposed.get() || remoteOfferSdp.isBlank()) return
        val pc = ensurePeerConnection()
        val offerDesc = SessionDescription(SessionDescription.Type.OFFER, remoteOfferSdp)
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
                        Log.w(TAG, "createAnswer viewer gagal: $error")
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

    fun applyRemoteAnswer(answerSdp: String) {
        if (disposed.get() || answerSdp.isBlank()) return
        if (!remoteAnswerApplied.compareAndSet(false, true)) return
        val pc = peerConnection ?: return
        val desc = SessionDescription(SessionDescription.Type.ANSWER, answerSdp)
        pc.setRemoteDescription(object : SdpObserver {
            override fun onCreateSuccess(p0: SessionDescription?) = Unit
            override fun onSetSuccess() = Unit
            override fun onCreateFailure(error: String?) = Unit
            override fun onSetFailure(error: String?) {
                Log.w(TAG, "setRemoteDescription(answer) gagal: $error")
            }
        }, desc)
    }

    fun addRemoteIceCandidate(candidate: AppIceCandidate) {
        if (disposed.get()) return
        if (candidate.sessionId != sessionId) return
        val key = candidate.id.ifBlank { "${candidate.sdpMid}|${candidate.sdpMLineIndex}|${candidate.candidate}" }
        synchronized(addedRemoteCandidateIds) {
            if (!addedRemoteCandidateIds.add(key)) return
        }
        peerConnection?.addIceCandidate(
            WebRtcIceCandidate(candidate.sdpMid, candidate.sdpMLineIndex, candidate.candidate)
        )
    }

    fun attachRenderer(renderer: SurfaceViewRenderer) {
        mainHandler.post {
            if (disposed.get()) return@post
            if (attachedRenderer === renderer) return@post
            remoteVideoTrack?.let { track ->
                attachedRenderer?.let { old -> runCatching { track.removeSink(old) } }
                runCatching { track.addSink(renderer) }
            }
            attachedRenderer = renderer
        }
    }

    fun detachRenderer(renderer: SurfaceViewRenderer) {
        if (attachedRenderer === renderer) {
            remoteVideoTrack?.let { runCatching { it.removeSink(renderer) } }
            attachedRenderer = null
        }
    }

    fun dispose() {
        if (!disposed.compareAndSet(false, true)) return
        mainHandler.removeCallbacksAndMessages(null)
        val renderer = attachedRenderer
        attachedRenderer = null
        remoteVideoTrack?.let { track ->
            if (renderer != null) runCatching { track.removeSink(renderer) }
        }
        remoteVideoTrack = null

        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        peerConnection = null

        runCatching { factory?.dispose() }
        factory = null

        runCatching { eglBase.release() }
    }

    companion object {
        private const val TAG = "ScreenViewerCtrl"
    }
}
