package com.virgo.chat.data.network

import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjection
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import org.json.JSONObject
import org.webrtc.*
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer

class VirgoWebRTCClient(
    private val context: Context,
    private val isVideo: Boolean,
    private val onLocalIceCandidate: (JSONObject) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack, Boolean) -> Unit,
    private val onConnected: () -> Unit,
    private val onIncomingFileProgress: (Float) -> Unit = {},
    private val onIncomingFileReady: (File) -> Unit = {},
    private val onIncomingFileError: (String) -> Unit = {},
    private val onIncomingCallReaction: (String) -> Unit = {}
) {
    private val eglBase: EglBase = EglBase.create()
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private var factory: PeerConnectionFactory? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var screenSurfaceHelper: SurfaceTextureHelper? = null
    private var screenVideoSource: VideoSource? = null
    private var screenVideoTrack: VideoTrack? = null
    private var screenRtpSender: RtpSender? = null
    private var remoteVideoCount = 0
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    var localVideoTrack: VideoTrack? = null
        private set

    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteDescSet = false

    private var dataChannel: DataChannel? = null
    @Volatile private var sendingFile = false
    private var incomingFile: File? = null
    private var incomingOut: FileOutputStream? = null
    private var incomingExpectedSize = 0L
    private var incomingReceivedSize = 0L
    private var lastIncomingPct = -1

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
                stream?.videoTracks?.forEachIndexed { idx, track ->
                    onRemoteVideoTrack(track, idx > 0)
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {
                if (dc != null) registerDataChannel(dc)
            }
            override fun onRenegotiationNeeded() {}
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    val isSecondary = remoteVideoCount > 0
                    remoteVideoCount++
                    onRemoteVideoTrack(track, isSecondary)
                }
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
        if (dataChannel == null) {
            runCatching {
                val init = DataChannel.Init().apply { ordered = true }
                peerConnection?.createDataChannel("virgo_watch_file", init)?.let { registerDataChannel(it) }
            }
        }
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

    fun setVideoEnabled(enabled: Boolean) {
        localVideoTrack?.setEnabled(enabled)
    }

    fun switchCamera() {
        runCatching { videoCapturer?.switchCamera(null) }
    }

    fun sendCallReaction(emoji: String) {
        val dc = dataChannel ?: return
        if (dc.state() != DataChannel.State.OPEN) return
        val bytes = JSONObject().apply {
            put("type", "call_reaction")
            put("emoji", emoji)
        }.toString().toByteArray(Charsets.UTF_8)
        runCatching { dc.send(DataChannel.Buffer(ByteBuffer.wrap(bytes), false)) }
    }

    fun queryNetworkQuality(onResult: (String) -> Unit) {
        val pc = peerConnection ?: return
        pc.getStats { report ->
            var rttSec: Double? = null
            report.statsMap.values.forEach { stats ->
                if (stats.type == "candidate-pair") {
                    val nominated = stats.members["nominated"] as? Boolean ?: false
                    val state = stats.members["state"] as? String ?: ""
                    if (nominated || state == "succeeded") {
                        val rtt = (stats.members["currentRoundTripTime"] as? Number)?.toDouble()
                        if (rtt != null) rttSec = rtt
                    }
                }
            }
            val label = when {
                rttSec == null -> "HD"
                rttSec!! < 0.16 -> "HD"
                rttSec!! < 0.35 -> "Fair"
                else -> "Weak"
            }
            onResult(label)
        }
    }

    fun startScreenShare(permissionData: Intent, onRenegotiate: (String) -> Unit, onStopped: () -> Unit) {
        val pc = peerConnection ?: return
        val fac = factory ?: return
        stopScreenShareInternal()
        val sc = ScreenCapturerAndroid(permissionData, object : MediaProjection.Callback() {
            override fun onStop() {
                onStopped()
            }
        })
        screenCapturer = sc
        runCatching {
            val sh = SurfaceTextureHelper.create("VirgoScreenCapture", eglBase.eglBaseContext)
            screenSurfaceHelper = sh
            val svs = fac.createVideoSource(true)
            screenVideoSource = svs
            sc.initialize(sh, context.applicationContext, svs.capturerObserver)
            sc.startCapture(720, 1280, 15)
            val svt = fac.createVideoTrack("ARDAMSs0", svs)?.apply { setEnabled(true) }
            screenVideoTrack = svt
            if (svt != null) {
                screenRtpSender = pc.addTrack(svt, listOf("ARDAMS"))
                createOffer(onRenegotiate)
            }
        }.onFailure {
            Log.w("VirgoRTC", "Screen capture failed", it)
            stopScreenShareInternal()
            onStopped()
        }
    }

    private fun stopScreenShareInternal() {
        screenRtpSender?.let { runCatching { peerConnection?.removeTrack(it) } }
        screenRtpSender = null
        runCatching { screenVideoTrack?.setEnabled(false) }
        runCatching { screenVideoTrack?.dispose() }
        screenVideoTrack = null
        runCatching { screenCapturer?.stopCapture() }
        runCatching { screenCapturer?.dispose() }
        screenCapturer = null
        runCatching { screenSurfaceHelper?.dispose() }
        screenSurfaceHelper = null
        runCatching { screenVideoSource?.dispose() }
        screenVideoSource = null
    }

    fun stopScreenShare(onRenegotiate: (String) -> Unit) {
        stopScreenShareInternal()
        createOffer(onRenegotiate)
    }

    fun isDataChannelOpen(): Boolean = dataChannel?.state() == DataChannel.State.OPEN

    private fun registerDataChannel(dc: DataChannel) {
        dataChannel = dc
        dc.registerObserver(object : DataChannel.Observer {
            override fun onBufferedAmountChange(previousAmount: Long) {}
            override fun onStateChange() {
                Log.d("VirgoRTC", "DataChannel state: ${dc.state()}")
            }
            override fun onMessage(buffer: DataChannel.Buffer) {
                handleDataChannelMessage(buffer)
            }
        })
    }

    private fun handleDataChannelMessage(buffer: DataChannel.Buffer) {
        if (!buffer.binary) {
            val bytes = ByteArray(buffer.data.remaining())
            buffer.data.get(bytes)
            val text = String(bytes, Charsets.UTF_8)
            runCatching {
                val json = JSONObject(text)
                when (json.optString("type")) {
                    "wt_file_start" -> {
                        closeIncomingFile(delete = true)
                        incomingExpectedSize = json.optLong("size", 0L)
                        incomingReceivedSize = 0L
                        lastIncomingPct = 0
                        val f = File(context.cacheDir, "wt_${System.currentTimeMillis()}.mp4")
                        incomingFile = f
                        incomingOut = FileOutputStream(f)
                        onIncomingFileProgress(0f)
                    }
                    "wt_file_end" -> {
                        val f = incomingFile
                        runCatching { incomingOut?.flush() }
                        runCatching { incomingOut?.close() }
                        incomingOut = null
                        incomingFile = null
                        if (f != null && f.exists() && f.length() > 0L) {
                            onIncomingFileProgress(1f)
                            onIncomingFileReady(f)
                        } else {
                            onIncomingFileError("Received empty video file")
                        }
                    }
                    "wt_file_cancel" -> {
                        closeIncomingFile(delete = true)
                        onIncomingFileError("Peer cancelled video transfer")
                    }
                    "call_reaction" -> {
                        val emoji = json.optString("emoji", "")
                        if (emoji.isNotBlank()) onIncomingCallReaction(emoji)
                    }
                }
            }.onFailure {
                Log.w("VirgoRTC", "DC text parse error", it)
            }
        } else {
            val out = incomingOut ?: return
            val data = buffer.data
            val len = data.remaining()
            if (len <= 0) return
            val chunk = ByteArray(len)
            data.get(chunk)
            runCatching {
                out.write(chunk)
                incomingReceivedSize += len
                if (incomingExpectedSize > 0L) {
                    val pct = ((incomingReceivedSize * 100L) / incomingExpectedSize).toInt().coerceIn(0, 100)
                    if (pct >= lastIncomingPct + 2 || pct == 100) {
                        lastIncomingPct = pct
                        onIncomingFileProgress(pct / 100f)
                    }
                }
            }.onFailure {
                closeIncomingFile(delete = true)
                onIncomingFileError("Failed saving incoming video")
            }
        }
    }

    private fun closeIncomingFile(delete: Boolean) {
        runCatching { incomingOut?.close() }
        incomingOut = null
        if (delete) {
            runCatching { incomingFile?.delete() }
        }
        incomingFile = null
    }

    fun sendFileOverDataChannel(
        uri: Uri,
        onProgress: (Float) -> Unit,
        onComplete: () -> Unit,
        onError: (String) -> Unit
    ) {
        val dc = dataChannel
        if (dc == null || dc.state() != DataChannel.State.OPEN) {
            onError("Direct P2P channel not ready yet")
            return
        }
        if (sendingFile) {
            onError("Already sending a video")
            return
        }
        sendingFile = true
        Thread({
            try {
                val cr = context.contentResolver
                var fileName = "video.mp4"
                var fileSize = -1L
                cr.query(uri, null, null, null, null)?.use { cursor ->
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (cursor.moveToFirst()) {
                        if (nameIdx >= 0) fileName = cursor.getString(nameIdx) ?: fileName
                        if (sizeIdx >= 0) fileSize = cursor.getLong(sizeIdx)
                    }
                }
                val startJson = JSONObject().apply {
                    put("type", "wt_file_start")
                    put("name", fileName)
                    put("size", fileSize.coerceAtLeast(0L))
                }.toString().toByteArray(Charsets.UTF_8)
                if (!dc.send(DataChannel.Buffer(ByteBuffer.wrap(startJson), false))) {
                    throw IllegalStateException("Failed to start P2P transfer")
                }

                val buf = ByteArray(16384)
                var sentTotal = 0L
                var lastPct = -1
                cr.openInputStream(uri)?.use { input ->
                    var read: Int
                    while (input.read(buf).also { read = it } != -1) {
                        if (!sendingFile || dc.state() != DataChannel.State.OPEN) {
                            throw IllegalStateException("Transfer interrupted")
                        }
                        while (dc.bufferedAmount() > 1_048_576L && dc.state() == DataChannel.State.OPEN && sendingFile) {
                            Thread.sleep(15)
                        }
                        val payload = ByteBuffer.wrap(buf.copyOf(read))
                        if (!dc.send(DataChannel.Buffer(payload, true))) {
                            throw IllegalStateException("P2P send failed")
                        }
                        sentTotal += read
                        if (fileSize > 0L) {
                            val pct = ((sentTotal * 100L) / fileSize).toInt().coerceIn(0, 100)
                            if (pct >= lastPct + 2 || pct == 100) {
                                lastPct = pct
                                onProgress(pct / 100f)
                            }
                        }
                    }
                } ?: throw IllegalStateException("Cannot open selected video")

                val endJson = JSONObject().apply {
                    put("type", "wt_file_end")
                    put("name", fileName)
                    put("size", sentTotal)
                }.toString().toByteArray(Charsets.UTF_8)
                dc.send(DataChannel.Buffer(ByteBuffer.wrap(endJson), false))
                onProgress(1f)
                onComplete()
            } catch (t: Throwable) {
                runCatching {
                    val cancelJson = JSONObject().apply { put("type", "wt_file_cancel") }.toString().toByteArray(Charsets.UTF_8)
                    dc.send(DataChannel.Buffer(ByteBuffer.wrap(cancelJson), false))
                }
                onError(t.message ?: "P2P video transfer failed")
            } finally {
                sendingFile = false
            }
        }, "VirgoP2PFileSend").start()
    }

    fun release() {
        sendingFile = false
        closeIncomingFile(delete = true)
        runCatching { dataChannel?.close() }
        dataChannel = null
        stopScreenShareInternal()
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
