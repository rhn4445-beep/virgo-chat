package com.virgo.chat.data.network

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioPlaybackCaptureConfiguration
import android.media.AudioRecord
import android.media.projection.MediaProjection
import android.os.Build
import android.os.Process
import android.util.Log
import org.json.JSONObject
import org.webrtc.*
import org.webrtc.audio.AudioRecordDataCallback
import org.webrtc.audio.JavaAudioDeviceModule
import java.nio.ByteBuffer
import java.nio.ByteOrder

class VirgoWebRTCClient(
    private val context: Context,
    private val isVideo: Boolean,
    private val onLocalIceCandidate: (JSONObject) -> Unit,
    private val onRemoteVideoTrack: (VideoTrack, Boolean) -> Unit,
    private val onRemoteSecondaryTrackRemoved: () -> Unit = {},
    private val onConnected: () -> Unit
) {
    private val eglBase: EglBase = EglBase.create()
    val eglContext: EglBase.Context get() = eglBase.eglBaseContext

    private var factory: PeerConnectionFactory? = null
    private var audioDeviceModule: JavaAudioDeviceModule? = null
    private var peerConnection: PeerConnection? = null
    private var audioSource: AudioSource? = null
    private var localAudioTrack: AudioTrack? = null
    private var videoCapturer: CameraVideoCapturer? = null
    private var screenCapturer: ScreenCapturerAndroid? = null
    private var screenSurfaceHelper: SurfaceTextureHelper? = null
    private var screenVideoSource: VideoSource? = null
    private var screenVideoTrack: VideoTrack? = null
    private var screenRtpSender: RtpSender? = null
    private var primaryRemoteVideoTrack: VideoTrack? = null
    private var secondaryRemoteVideoTrack: VideoTrack? = null
    private var surfaceHelper: SurfaceTextureHelper? = null
    private var videoSource: VideoSource? = null
    var localVideoTrack: VideoTrack? = null
        private set

    // Internal device playback audio capture for screen sharing (Android 10+)
    @Volatile private var playbackCaptureRunning = false
    private var playbackProjection: MediaProjection? = null
    private var playbackAudioRecord: AudioRecord? = null
    private var playbackAudioThread: Thread? = null
    private var playbackSampleRate = 48000
    private var playbackChannelCount = 1
    private val audioRingLock = Any()
    private val audioRingBuffer = ShortArray(48000)
    private var ringWritePos = 0
    private var ringReadPos = 0
    private var ringAvailable = 0
    private var mixScratch = ShortArray(2048)

    private val pendingIce = mutableListOf<IceCandidate>()
    private var remoteDescSet = false

    fun init(localView: SurfaceViewRenderer?) {
        val initOpts = PeerConnectionFactory.InitializationOptions.builder(context.applicationContext)
            .createInitializationOptions()
        PeerConnectionFactory.initialize(initOpts)

        val adm = JavaAudioDeviceModule.builder(context.applicationContext)
            .setUseHardwareAcousticEchoCanceler(JavaAudioDeviceModule.isBuiltInAcousticEchoCancelerSupported())
            .setUseHardwareNoiseSuppressor(JavaAudioDeviceModule.isBuiltInNoiseSuppressorSupported())
            .setAudioRecordDataCallback(object : AudioRecordDataCallback {
                override fun onAudioDataRecorded(
                    audioFormat: Int,
                    channelCount: Int,
                    sampleRate: Int,
                    audioBuffer: ByteBuffer
                ) {
                    mixPlaybackAudio(audioFormat, channelCount, sampleRate, audioBuffer)
                }
            })
            .createAudioDeviceModule()
        audioDeviceModule = adm

        val encoderFactory = DefaultVideoEncoderFactory(eglBase.eglBaseContext, true, true)
        val decoderFactory = DefaultVideoDecoderFactory(eglBase.eglBaseContext)
        factory = PeerConnectionFactory.builder()
            .setAudioDeviceModule(adm)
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
                stream?.videoTracks?.forEach { track ->
                    handleIncomingVideoTrack(track)
                }
            }
            override fun onRemoveStream(stream: MediaStream?) {}
            override fun onDataChannel(dc: DataChannel?) {}
            override fun onRenegotiationNeeded() {}
            override fun onRemoveTrack(receiver: RtpReceiver?) {
                val track = receiver?.track()
                if (track != null && track == secondaryRemoteVideoTrack) {
                    secondaryRemoteVideoTrack = null
                    onRemoteSecondaryTrackRemoved()
                }
            }
            override fun onTrack(transceiver: RtpTransceiver?) {
                val track = transceiver?.receiver?.track()
                if (track is VideoTrack) {
                    handleIncomingVideoTrack(track)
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
                checkSecondaryTrackRemoval()
                val constraints = MediaConstraints().apply {
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveAudio", "true"))
                    mandatory.add(MediaConstraints.KeyValuePair("OfferToReceiveVideo", if (isVideo) "true" else "false"))
                }
                peerConnection?.createAnswer(object : SdpAdapter() {
                    override fun onCreateSuccess(ans: SessionDescription?) {
                        ans ?: return
                        peerConnection?.setLocalDescription(object : SdpAdapter() {
                            override fun onSetSuccess() {
                                checkSecondaryTrackRemoval()
                            }
                        }, ans)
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
            sc.startCapture(720, 1280, 24)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                sc.mediaProjection?.let { mp -> startPlaybackAudioCapture(mp, playbackSampleRate, playbackChannelCount) }
            }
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
        stopPlaybackAudioCapture()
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

    private fun handleIncomingVideoTrack(track: VideoTrack) {
        if (primaryRemoteVideoTrack == null || track == primaryRemoteVideoTrack) {
            primaryRemoteVideoTrack = track
            onRemoteVideoTrack(track, false)
        } else {
            secondaryRemoteVideoTrack = track
            onRemoteVideoTrack(track, true)
        }
    }

    private fun checkSecondaryTrackRemoval() {
        val sec = secondaryRemoteVideoTrack ?: return
        val secTransceiver = peerConnection?.transceivers?.firstOrNull { it.receiver?.track() == sec }
        val inactive = secTransceiver == null ||
            secTransceiver.currentDirection == RtpTransceiver.RtpTransceiverDirection.INACTIVE ||
            secTransceiver.currentDirection == RtpTransceiver.RtpTransceiverDirection.SEND_ONLY ||
            sec.state() == MediaStreamTrack.State.ENDED
        if (inactive) {
            secondaryRemoteVideoTrack = null
            onRemoteSecondaryTrackRemoved()
        }
    }

    @SuppressLint("MissingPermission")
    private fun startPlaybackAudioCapture(mp: MediaProjection, sampleRate: Int, channelCount: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return
        stopPlaybackAudioCapture()
        playbackProjection = mp
        playbackSampleRate = sampleRate
        playbackChannelCount = channelCount
        runCatching {
            val channelMask = if (channelCount >= 2) AudioFormat.CHANNEL_IN_STEREO else AudioFormat.CHANNEL_IN_MONO
            val config = AudioPlaybackCaptureConfiguration.Builder(mp)
                .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
                .addMatchingUsage(AudioAttributes.USAGE_GAME)
                .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
                .build()
            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(sampleRate)
                .setChannelMask(channelMask)
                .build()
            val minBuf = AudioRecord.getMinBufferSize(sampleRate, channelMask, AudioFormat.ENCODING_PCM_16BIT)
                .coerceAtLeast(4096)
            val record = AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(config)
                .setAudioFormat(format)
                .setBufferSizeInBytes(minBuf * 2)
                .build()
            if (record.state != AudioRecord.STATE_INITIALIZED) {
                record.release()
                return
            }
            playbackAudioRecord = record
            synchronized(audioRingLock) {
                ringWritePos = 0
                ringReadPos = 0
                ringAvailable = 0
            }
            playbackCaptureRunning = true
            record.startRecording()
            playbackAudioThread = Thread({
                Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
                val readBuf = ShortArray(1024)
                while (playbackCaptureRunning) {
                    val read = record.read(readBuf, 0, readBuf.size)
                    if (read > 0) {
                        synchronized(audioRingLock) {
                            for (i in 0 until read) {
                                audioRingBuffer[ringWritePos] = readBuf[i]
                                ringWritePos = (ringWritePos + 1) % audioRingBuffer.size
                                if (ringAvailable < audioRingBuffer.size) {
                                    ringAvailable++
                                } else {
                                    ringReadPos = (ringReadPos + 1) % audioRingBuffer.size
                                }
                            }
                        }
                    } else if (read < 0) {
                        break
                    }
                }
            }, "VirgoScreenAudio").apply { start() }
        }.onFailure {
            Log.w("VirgoRTC", "Playback audio capture failed", it)
            stopPlaybackAudioCapture()
        }
    }

    private fun stopPlaybackAudioCapture() {
        playbackCaptureRunning = false
        runCatching { playbackAudioRecord?.stop() }
        runCatching { playbackAudioRecord?.release() }
        playbackAudioRecord = null
        runCatching { playbackAudioThread?.join(200) }
        playbackAudioThread = null
        playbackProjection = null
        synchronized(audioRingLock) {
            ringWritePos = 0
            ringReadPos = 0
            ringAvailable = 0
        }
    }

    private fun mixPlaybackAudio(audioFormat: Int, channelCount: Int, sampleRate: Int, audioBuffer: ByteBuffer) {
        if (!playbackCaptureRunning || audioFormat != AudioFormat.ENCODING_PCM_16BIT) return
        val mp = playbackProjection
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && mp != null &&
            (sampleRate != playbackSampleRate || channelCount != playbackChannelCount)
        ) {
            Thread {
                if (playbackCaptureRunning) startPlaybackAudioCapture(mp, sampleRate, channelCount)
            }.start()
            return
        }
        audioBuffer.order(ByteOrder.LITTLE_ENDIAN)
        val shortBuf = audioBuffer.asShortBuffer()
        val count = shortBuf.remaining()
        if (count <= 0) return
        if (mixScratch.size < count) {
            mixScratch = ShortArray(count)
        }
        var readCount = 0
        synchronized(audioRingLock) {
            readCount = minOf(count, ringAvailable)
            for (i in 0 until readCount) {
                mixScratch[i] = audioRingBuffer[ringReadPos]
                ringReadPos = (ringReadPos + 1) % audioRingBuffer.size
            }
            ringAvailable -= readCount
        }
        if (readCount <= 0) return
        for (i in 0 until readCount) {
            val mixed = (shortBuf.get(i).toInt() + mixScratch[i].toInt())
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
                .toShort()
            shortBuf.put(i, mixed)
        }
    }

    fun release() {
        stopScreenShareInternal()
        runCatching { videoCapturer?.stopCapture() }
        runCatching { videoCapturer?.dispose() }
        runCatching { surfaceHelper?.dispose() }
        runCatching { videoSource?.dispose() }
        runCatching { audioSource?.dispose() }
        runCatching { peerConnection?.close() }
        runCatching { peerConnection?.dispose() }
        runCatching { audioDeviceModule?.release() }
        audioDeviceModule = null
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
