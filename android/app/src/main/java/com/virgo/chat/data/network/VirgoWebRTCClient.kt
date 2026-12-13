package com.virgo.chat.data.network

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.util.Log
import org.json.JSONObject
import org.webrtc.*

class VirgoWebRTCClient(
    private val context: Context,
    private val isVideo: Boolean,
    private val onLocalIceCandidate: (JSONObject) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack) -> Unit,
    private val onConnected: () -> Unit
) {
    private val eglBase: EglBase = EglBase.create()
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    var localVideoTrack: VideoTrack? = null
        private set

    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteDescSet = false

    fun init(localView: SurfaceViewRenderer?) {
        val initOpts = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOpts)

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setVideoEncoderFactory(encoderFactory)
            .setVideoDecoderFactory(decoderFactory)
            .createPeerConnectionFactory()

        val iceServers = listOf(
            PeerConnection.IceServer.builder("stun:stun.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("stun:stun1.l.google.com:19302").createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:80")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer(),
            PeerConnection.IceServer.builder("turn:openrelay.metered.ca:443?transport=tcp")
                .setUsername("openrelayproject")
                .setPassword("openrelayproject")
                .createIceServer()
        )
        val rtcConfig = PeerConnection.RTCConfiguration(iceServers).apply {
            sdpSemantics = PeerConnection.SdpSemantics.UNIFIED_PLAN
            iceTransportsType = PeerConnection.IceTransportsType.ALL
            bundlePolicy = PeerConnection.BundlePolicy.MAXBUNDLE
            rtcpMuxPolicy = PeerConnection.RtcpMuxPolicy.REQUIRE
            continualGatheringPolicy = PeerConnection.ContinualGatheringPolicy.GATHER_CONTINUALLY
        }

        peerConnection = factory?.createPeerConnection(rtcConfig, object : PeerConnection.Observer {
            override fun onSignalingChange(s: PeerConnection.SignalingState?) {}
            override fun onIceConnectionChange(s: PeerConnection.IceConnectionState?) {
                if (s == PeerConnection.IceConnectionState.CONNECTED) onConnected()
            }
            override fun onIceConnectionReceivingChange(b: Boolean) {}
            override fun onIceGatheringChange(s: PeerConnection.IceGatheringState?) {}
            override fun onIceCandidate(c: IceCandidate?) {
                c ?: return
                onLocalIceCandidate(JSONObject().apply {
                    put("candidate", c.sdp)
                    put("sdpMid", c.sdpMid)
                    put("sdpMLineIndex", c.sdpMLineIndex)
                })
            }
            override fun onIceCandidatesRemoved(arr: Array<out IceCandidate>?) {}
            override fun onAddStream(stream: MediaStream?) {
                stream?.videoTracks?.firstOrNull()?.let { onRemoteVideoTrack(it) }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) onRemoteVideoTrack(track)
            }
        })

        // Audio track
        audioSource = factory?.createAudioSource(MediaConstraints())
        localAudioTrack = factory?.createAudioTrack("ARDAMSa0", audioSource)?.apply {
            setEnabled(true)
            peerConnection?.addTrack(this, listOf("ARDAMS"))
        }

        // Video track if video call
        if (isVideo) {
            val enumerator = Camera2Enumerator(context)
            val camName = enumerator.deviceNames.firstOrNull { enumerator.isFrontFacing(it) }
                ?: enumerator.deviceNames.firstOrNull()
            if (camName != null) {
                videoCapturer = enumerator.createCapturer(camName, null)
                surfaceHelper = SurfaceTextureHelper.create("VirgoCapture", eglBase.eglBaseContext)
                videoSource = factory?.createVideoSource(videoCapturer!!.isScreencast)
                videoCapturer?.initialize(surfaceHelper, context.applicationContext, videoSource!!.capturerObserver)
                runCatching { videoCapturer?.startCapture(640, 480, 24) }
                localVideoTrack = factory?.createVideoTrack("ARDAMSv0", videoSource)?.apply {
                    setEnabled(true)
                    if (localView != null) addSink(localView)
                    peerConnection?.addTrack(this, listOf("ARDAMS"))
                }
            }
        }
    }

    fun createOffer(onSdpReady: (String) -> Unit) {
        val constraints = MediaConstraints().apply {
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
            mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
        }
        peerConnection?.createOffer(object : SdpAdapter() {
            override fun onCreateSuccess(sdp: SessionDescription?) {
                sdp ?: return
                peerConnection?.setLocalDescription(SdpAdapter(), sdp)
                onSdpReady(sdp.description)
            }
        }, constraints)
    }

    fun handleRemoteOffer(sdpStr: String, onAnswerReady: (String) -> Unit) {
        val desc = SessionDescription(SessionDescription.Type.OFFER, sdpStr)
        peerConnection?.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                remoteDescSet = true
                flushIce()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                peerConnection?.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(ans: SessionDescription?) {
                        ans ?: return
                        peerConnection?.setLocalDescription(SdpAdapter(), ans)
                        onAnswerReady(ans.description)
                    }
                }, constraints)
            }
        }, desc)
    }

    fun handleRemoteAnswer(sdpStr: String) {
        val desc = SessionDescription(SessionDescription.Type.ANSWER, sdpStr)
        peerConnection?.setRemoteDescription(object : SdpAdapter() {
            override fun onSetSuccess() {
                remoteDescSet = true
                flushIce()
            }
        }, desc)
    }

    fun addRemoteIceCandidate(candJson: JSONObject) {
        val sdp = candJson.optString("candidate", "")
        if (sdp.isBlank()) return
        val mid = candJson.optString("sdpMid", "0")
        val idx = candJson.optInt("sdpMLineIndex", 0)
        val cand = IceCandidate(mid, idx, sdp)
        if (remoteDescSet) {
            peerConnection?.addIceCandidate(cand)
        } else {
            pendingIce.add(cand)
        }
    }

    private fun flushIce() {
        pendingIce.forEach { peerConnection?.addIceCandidate(it) }
        pendingIce.clear()
    }

    fun setMuted(muted: Boolean) {
        localAudioTrack?.setEnabled(!muted)
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    fun startScreenShare(permissionData: Intent, onStopped: () -> Unit) {
        val vs = videoSource ?: return
        val sh = surfaceHelper ?: return
        runCatching { videoCapturer?.stopCapture() }
        runCatching { screenCapturer?.stopCapture() }
        runCatching { screenCapturer?.dispose() }
        val sc = ScreenCapturerAndroid(permissionData, object : MediaProjection.Callback() {
            override fun onStop() {
                onStopped()
            }
        })
        screenCapturer = sc
        runCatching {
            sc.initialize(sh, context.applicationContext, vs.capturerObserver)
            sc.startCapture(720, 1280, 15)
        }.onFailure {
            Log.w("VirgoRTC", "Screen capture failed", it)
            stopScreenShare()
            onStopped()
        }
    }

    fun stopScreenShare() {
        runCatching { screenCapturer?.stopCapture() }
        runCatching { screenCapturer?.dispose() }
        screenCapturer = null
        val vs = videoSource ?: return
        val sh = surfaceHelper ?: return
        runCatching {
            videoCapturer?.initialize(sh, context.applicationContext, vs.capturerObserver)
            videoCapturer?.startCapture(640, 480, 24)
        }
    }

    fun release() {
        runCatching { screenCapturer?.stopCapture() }
        runCatching { screenCapturer?.dispose() }
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { factory?.dispose() }
        runCatching { eglBase.release() }
    }

    private open class SdpAdapter : SdpObserver {
        override fun onCreateSuccess(p0: SessionDescription?) {}
        override fun onSetSuccess() {}
        override fun onCreateFailure(p0: String?) { Log.w("VirgoRTC", "SDP create fail: $p0") }
        override fun onSetFailure(p0: String?) { Log.w("VirgoRTC", "SDP set fail: $p0") }
    }
}
