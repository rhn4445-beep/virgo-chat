package com.virgo.chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChanged
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.virgo.chat.util.DeviceContactsHelper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.ScreenShare
import androidx.compose.material.icons.filled.StopScreenShare
import androidx.compose.material.icons.filled.PictureInPictureAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.virgo.chat.data.network.VirgoWebRTCClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.delay
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

class VirgoCallActivity : ComponentActivity() {
    companion object {
        var activeInstance: VirgoCallActivity? = null
        var onAcceptCallback: ((String, String) -> Unit)? = null
        var onEndCallback: ((String, String) -> Unit)? = null
        var onSendOfferCallback: ((String, String, String, String) -> Unit)? = null
        var onSendAnswerCallback: ((String, String, String) -> Unit)? = null
        var onSendIceCallback: ((String, String, JSONObject) -> Unit)? = null
    }

    private var ringPlayer: MediaPlayer? = null
    private var rtcClient: VirgoWebRTCClient? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var remoteSecondaryRenderer: SurfaceViewRenderer? = null
    private var remotePrimaryTrack by mutableStateOf<VideoTrack?>(null)
    private var remoteSecondaryTrack by mutableStateOf<VideoTrack?>(null)

    private var peerId: String = ""
    private var callId: String = ""
    private var callType: String = "audio"
    private var isConnectedState by mutableStateOf(false)
    private var inPipMode by mutableStateOf(false)

    private fun enterPipIfSupported() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching {
                val params = android.app.PictureInPictureParams.Builder()
                    .setAspectRatio(android.util.Rational(9, 16))
                    .build()
                enterPictureInPictureMode(params)
            }
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        enterPipIfSupported()
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: android.content.res.Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        inPipMode = isInPictureInPictureMode
    }

    private val permLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { _ -> initWebRtcIfNeeded() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = this

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            )
        }

        peerId = intent.getStringExtra("peerId") ?: "Unknown"
        callId = intent.getStringExtra("callId") ?: ""
        callType = intent.getStringExtra("callType") ?: "audio"
        val isIncoming = intent.getBooleanExtra("isIncoming", false)
        val autoAccept = intent.getBooleanExtra("autoAccept", false)

        VirgoForegroundService.isCallActive = true
        NotificationHelper.cancelCallNotification(this)

        if (isIncoming && !autoAccept) {
            runCatching {
                ringPlayer = MediaPlayer.create(this, R.raw.virgo_chime)?.apply {
                    isLooping = true
                    start()
                }
            }
        } else {
            requestCallPermissions()
            if (isIncoming && autoAccept) {
                onAcceptCallback?.invoke(peerId, callId)
            }
        }

        setContent {
            VirgoTheme {
                var accepted by remember { mutableStateOf(!isIncoming || autoAccept) }
                var seconds by remember { mutableIntStateOf(0) }
                var muted by remember { mutableStateOf(false) }
                var speaker by remember { mutableStateOf(callType == "video") }
                var displayPeerName by remember { mutableStateOf(peerId) }

                LaunchedEffect(peerId) {
                    val contacts = DeviceContactsHelper.loadDeviceContacts(this@VirgoCallActivity)
                    val map = contacts.associate { it.matchKey to it.name }
                    displayPeerName = DeviceContactsHelper.resolveDisplayName(peerId, "", map)
                }

                val pulseTransition = rememberInfiniteTransition(label = "callPulse")
                val pulseScale by pulseTransition.animateFloat(
                    initialValue = 1.0f,
                    targetValue = 1.24f,
                    animationSpec = infiniteRepeatable(
                        animation = tween(durationMillis = 1200),
                        repeatMode = RepeatMode.Reverse
                    ),
                    label = "pulseScale"
                )

                LaunchedEffect(isConnectedState) {
                    if (isConnectedState) {
                        while (true) {
                            delay(1000)
                            seconds++
                        }
                    }
                }

                val statusText = remember(seconds, isConnectedState, accepted, isIncoming) {
                    when {
                        isConnectedState -> String.format("%02d:%02d", seconds / 60, seconds % 60)
                        !accepted && isIncoming -> "Incoming ${callType.replaceFirstChar { it.uppercase() }} Call..."
                        else -> "Connecting..."
                    }
                }

                var selfCorner by remember { mutableStateOf(Alignment.TopEnd) }
                var selfPipScale by remember { mutableFloatStateOf(1f) }
                var remotePipCorner by remember { mutableStateOf(Alignment.TopStart) }
                var remotePipScale by remember { mutableFloatStateOf(1f) }
                var controlsVisible by remember { mutableStateOf(true) }
                var hideTimerKey by remember { mutableIntStateOf(0) }
                var isScreenSharing by remember { mutableStateOf(false) }

                LaunchedEffect(remotePrimaryTrack, remoteSecondaryTrack) {
                    val mainR = remoteRenderer
                    val pipR = remoteSecondaryRenderer
                    val primary = remotePrimaryTrack
                    val secondary = remoteSecondaryTrack
                    mainR?.let { r ->
                        runCatching {
                            primary?.removeSink(r)
                            secondary?.removeSink(r)
                        }
                    }
                    pipR?.let { r ->
                        runCatching {
                            primary?.removeSink(r)
                            secondary?.removeSink(r)
                        }
                    }
                    if (secondary != null) {
                        mainR?.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
                        mainR?.let { runCatching { secondary.addSink(it) } }
                        pipR?.let { runCatching { primary?.addSink(it) } }
                    } else {
                        mainR?.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                        mainR?.let { runCatching { primary?.addSink(it) } }
                    }
                }

                val screenShareLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.StartActivityForResult()
                ) { res ->
                    val data = res.data
                    if (res.resultCode == Activity.RESULT_OK && data != null) {
                        val svc = Intent(this@VirgoCallActivity, VirgoScreenShareService::class.java)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            startForegroundService(svc)
                        } else {
                            startService(svc)
                        }
                        window.decorView.postDelayed({
                            isScreenSharing = true
                            rtcClient?.startScreenShare(
                                permissionData = data,
                                onRenegotiate = { sdp ->
                                    onSendOfferCallback?.invoke(peerId, callId, callType, sdp)
                                },
                                onStopped = {
                                    runOnUiThread {
                                        if (isScreenSharing) {
                                            isScreenSharing = false
                                            stopService(Intent(this@VirgoCallActivity, VirgoScreenShareService::class.java))
                                        }
                                    }
                                }
                            )
                        }, 150)
                    }
                }

                LaunchedEffect(controlsVisible, hideTimerKey, isConnectedState, callType, inPipMode) {
                    if (callType == "video" && isConnectedState && !inPipMode && controlsVisible) {
                        delay(5000)
                        controlsVisible = false
                    } else if (!isConnectedState || callType != "video") {
                        controlsVisible = true
                    }
                }

                VirgoGlassBackdrop {
                BoxWithConstraints(
                    modifier = (if (inPipMode) Modifier.fillMaxSize() else Modifier.fillMaxSize().systemBarsPadding())
                        .pointerInput(callType, isConnectedState, inPipMode) {
                            detectTapGestures(
                                onTap = {
                                    if (callType == "video" && isConnectedState && !inPipMode) {
                                        controlsVisible = !controlsVisible
                                        if (controlsVisible) hideTimerKey++
                                    }
                                }
                            )
                        }
                ) {
                    val boxW = constraints.maxWidth.toFloat()
                    val boxH = constraints.maxHeight.toFloat()
                    if (callType == "video") {
                        AndroidView(
                            factory = { ctx ->
                                SurfaceViewRenderer(ctx).apply {
                                    val isSharing = remoteSecondaryTrack != null
                                    setScalingType(
                                        if (isSharing) RendererCommon.ScalingType.SCALE_ASPECT_FIT
                                        else RendererCommon.ScalingType.SCALE_ASPECT_FILL
                                    )
                                    remoteRenderer = this
                                    rtcClient?.let { init(it.eglContext, null) }
                                    (remoteSecondaryTrack ?: remotePrimaryTrack)?.let { t ->
                                        runCatching { t.addSink(this) }
                                    }
                                }
                            },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (remoteSecondaryTrack != null) {
                            DisposableEffect(Unit) {
                                onDispose {
                                    runCatching { remoteSecondaryRenderer?.release() }
                                    remoteSecondaryRenderer = null
                                }
                            }
                            ResizablePipBox(
                                corner = remotePipCorner,
                                onCornerChange = { remotePipCorner = it },
                                scale = remotePipScale,
                                onScaleChange = { remotePipScale = it },
                                boxW = boxW,
                                boxH = boxH,
                                inPipMode = inPipMode,
                                controlsVisible = controlsVisible,
                                isConnectedState = isConnectedState
                            ) {
                                AndroidView(
                                    factory = { ctx ->
                                        SurfaceViewRenderer(ctx).apply {
                                            setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                            setZOrderMediaOverlay(true)
                                            remoteSecondaryRenderer = this
                                            rtcClient?.let { init(it.eglContext, null) }
                                            remotePrimaryTrack?.let { t -> runCatching { t.addSink(this) } }
                                        }
                                    },
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        ResizablePipBox(
                            corner = selfCorner,
                            onCornerChange = { selfCorner = it },
                            scale = selfPipScale,
                            onScaleChange = { selfPipScale = it },
                            boxW = boxW,
                            boxH = boxH,
                            inPipMode = inPipMode,
                            controlsVisible = controlsVisible,
                            isConnectedState = isConnectedState
                        ) {
                            AndroidView(
                                factory = { ctx ->
                                    SurfaceViewRenderer(ctx).apply {
                                        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                        setMirror(true)
                                        setZOrderMediaOverlay(true)
                                        localRenderer = this
                                        rtcClient?.let {
                                            init(it.eglContext, null)
                                            it.localVideoTrack?.addSink(this)
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }

                    if (!inPipMode) {
                    AnimatedVisibility(
                        visible = controlsVisible || !isConnectedState || callType != "video",
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.TopCenter)
                    ) {
                    Column(
                        modifier = Modifier.padding(top = 44.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Surface(
                            color = Color.Transparent,
                            shape = RoundedCornerShape(20.dp)
                        ) {
                            Text(
                                text = if (callType == "video") "✦ VIRGO VIDEO CALL" else "✦ VIRGO VOICE CALL",
                                color = VirgoGold,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 1.5.sp,
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                        Spacer(Modifier.height(28.dp))
                        if (callType != "video") {
                            Box(contentAlignment = Alignment.Center) {
                                if (!isConnectedState) {
                                    Box(
                                        modifier = Modifier
                                            .size(124.dp)
                                            .scale(pulseScale)
                                            .clip(CircleShape)
                                            .background(VirgoGold.copy(alpha = 0.14f))
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(116.dp)
                                        .clip(CircleShape)
                                        .background(Brush.radialGradient(listOf(VirgoSurfaceElevated, VirgoSurface)))
                                        .border(2.5.dp, Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim)), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = displayPeerName.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                                        color = VirgoGold,
                                        fontSize = 44.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                            Spacer(Modifier.height(22.dp))
                        }
                        Text(displayPeerName, color = VirgoText, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                        if (displayPeerName != peerId) {
                            Spacer(Modifier.height(2.dp))
                            Text(peerId, color = VirgoMuted, fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = statusText,
                            color = if (isConnectedState) VirgoOnlineGreen else VirgoGold,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    }
                    } else if (callType != "video") {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(
                                text = displayPeerName.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                                color = VirgoGold,
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (!inPipMode) {
                    AnimatedVisibility(
                        visible = controlsVisible || !isConnectedState || callType != "video",
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(36.dp),
                        modifier = Modifier
                            .padding(horizontal = 20.dp, vertical = 28.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 14.dp)
                                .fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceEvenly,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                        if (!accepted && isIncoming) {
                            FloatingActionButton(
                                onClick = {
                                    stopRing()
                                    onEndCallback?.invoke(peerId, callId)
                                    finish()
                                },
                                containerColor = VirgoDangerRed,
                                contentColor = Color.White,
                                modifier = Modifier.size(68.dp)
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = "Decline", modifier = Modifier.size(30.dp))
                            }
                            FloatingActionButton(
                                onClick = {
                                    stopRing()
                                    accepted = true
                                    requestCallPermissions()
                                    onAcceptCallback?.invoke(peerId, callId)
                                },
                                containerColor = VirgoOnlineGreen,
                                contentColor = Color.White,
                                modifier = Modifier.size(68.dp)
                            ) {
                                Icon(Icons.Default.Call, contentDescription = "Accept", modifier = Modifier.size(30.dp))
                            }
                        } else {
                            IconButton(
                                onClick = {
                                    muted = !muted
                                    rtcClient?.setMuted(muted)
                                    hideTimerKey++
                                },
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(if (muted) VirgoGold else Color.Black.copy(alpha = 0.32f))
                            ) {
                                Icon(
                                    imageVector = if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = "Mute",
                                    tint = if (muted) VirgoBg else VirgoText
                                )
                            }
                            if (callType == "video") {
                                IconButton(
                                    onClick = {
                                        rtcClient?.switchCamera()
                                        hideTimerKey++
                                    },
                                    modifier = Modifier.size(54.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.32f))
                                ) {
                                    Icon(Icons.Default.Cameraswitch, contentDescription = "Switch Camera", tint = VirgoText)
                                }
                                IconButton(
                                    onClick = {
                                        if (isScreenSharing) {
                                            rtcClient?.stopScreenShare { sdp ->
                                                onSendOfferCallback?.invoke(peerId, callId, callType, sdp)
                                            }
                                            isScreenSharing = false
                                            stopService(Intent(this@VirgoCallActivity, VirgoScreenShareService::class.java))
                                        } else {
                                            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager
                                            if (mpm != null) {
                                                screenShareLauncher.launch(mpm.createScreenCaptureIntent())
                                            }
                                        }
                                        hideTimerKey++
                                    },
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(if (isScreenSharing) VirgoGold else Color.Black.copy(alpha = 0.32f))
                                ) {
                                    Icon(
                                        imageVector = if (isScreenSharing) Icons.Default.StopScreenShare else Icons.Default.ScreenShare,
                                        contentDescription = "Screen Share",
                                        tint = if (isScreenSharing) VirgoBg else VirgoText
                                    )
                                }
                            }
                            FloatingActionButton(
                                onClick = {
                                    stopRing()
                                    onEndCallback?.invoke(peerId, callId)
                                    finish()
                                },
                                containerColor = VirgoDangerRed,
                                contentColor = Color.White,
                                modifier = Modifier.size(66.dp)
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = "End Call", modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = {
                                    speaker = !speaker
                                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                    @Suppress("DEPRECATION")
                                    am?.isSpeakerphoneOn = speaker
                                    hideTimerKey++
                                },
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(if (speaker) VirgoGold else Color.Black.copy(alpha = 0.32f))
                            ) {
                                Icon(Icons.AutoMirrored.Filled.VolumeUp, contentDescription = "Speaker", tint = if (speaker) VirgoBg else VirgoText)
                            }
                        }
                    }
                    }
                    }
                    }
                }
                }
            }
        }
    }

    private fun requestCallPermissions() {
        val needed = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (callType == "video") needed.add(Manifest.permission.CAMERA)
        val missing = needed.filter {
            ContextCompat.checkSelfPermission(this, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isEmpty()) {
            initWebRtcIfNeeded()
        } else {
            permLauncher.launch(missing.toTypedArray())
        }
    }

    private fun initWebRtcIfNeeded() {
        if (rtcClient != null) return
        val client = VirgoWebRTCClient(
            context = this,
            isVideo = (callType == "video"),
            onLocalIceCandidate = { cand -> onSendIceCallback?.invoke(peerId, callId, cand) },
            onRemoteVideoTrack = { track, isSecondary ->
                runOnUiThread {
                    if (isSecondary) {
                        remoteSecondaryTrack = track
                    } else {
                        remotePrimaryTrack = track
                    }
                }
            },
            onRemoteSecondaryTrackRemoved = {
                runOnUiThread {
                    remoteSecondaryTrack = null
                }
            },
            onConnected = {
                runOnUiThread { isConnectedState = true }
            }
        )
        rtcClient = client
        localRenderer?.let { r -> runCatching { r.init(client.eglContext, null) } }
        remoteRenderer?.let { r -> runCatching { r.init(client.eglContext, null) } }
        client.init(localRenderer)
    }

    fun onCallAcceptedByPeer() {
        runOnUiThread {
            initWebRtcIfNeeded()
            rtcClient?.createOffer { sdp ->
                onSendOfferCallback?.invoke(peerId, callId, callType, sdp)
            }
        }
    }

    fun onRemoteOffer(sdp: String) {
        runOnUiThread {
            initWebRtcIfNeeded()
            rtcClient?.handleRemoteOffer(sdp) { answerSdp ->
                onSendAnswerCallback?.invoke(peerId, callId, answerSdp)
            }
        }
    }

    fun onRemoteAnswer(sdp: String) {
        rtcClient?.handleRemoteAnswer(sdp)
    }

    fun onRemoteIce(cand: JSONObject) {
        rtcClient?.addRemoteIceCandidate(cand)
    }

    private fun stopRing() {
        runCatching {
            ringPlayer?.stop()
            ringPlayer?.release()
        }
        ringPlayer = null
    }

    override fun onDestroy() {
        stopRing()
        runCatching { localRenderer?.release() }
        runCatching { remoteRenderer?.release() }
        runCatching { remoteSecondaryRenderer?.release() }
        runCatching { rtcClient?.release() }
        rtcClient = null
        runCatching { stopService(Intent(this, VirgoScreenShareService::class.java)) }
        VirgoForegroundService.isCallActive = false
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }
}

@Composable
private fun BoxScope.ResizablePipBox(
    corner: Alignment,
    onCornerChange: (Alignment) -> Unit,
    scale: Float,
    onScaleChange: (Float) -> Unit,
    boxW: Float,
    boxH: Float,
    inPipMode: Boolean,
    controlsVisible: Boolean,
    isConnectedState: Boolean,
    content: @Composable BoxScope.() -> Unit
) {
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }
    val currentCorner by rememberUpdatedState(corner)
    val currentScale by rememberUpdatedState(scale)
    val isBottomCorner = corner == Alignment.BottomStart || corner == Alignment.BottomEnd

    val boxModifier = if (inPipMode) {
        Modifier
            .align(corner)
            .padding(6.dp)
            .size(42.dp, 58.dp)
    } else {
        Modifier
            .align(corner)
            .offset { IntOffset(dragX.roundToInt(), dragY.roundToInt()) }
            .padding(
                start = 16.dp,
                end = 16.dp,
                top = 16.dp,
                bottom = if (isBottomCorner) (if (controlsVisible || !isConnectedState) 114.dp else 16.dp) else 16.dp
            )
            .size((110f * scale).dp, (155f * scale).dp)
            .pointerInput(boxW, boxH) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    do {
                        val event = awaitPointerEvent()
                        val canceled = event.changes.any { it.isConsumed }
                        if (!canceled) {
                            val zoom = event.calculateZoom()
                            val pan = event.calculatePan()
                            if (zoom != 1f) {
                                onScaleChange((currentScale * zoom).coerceIn(0.65f, 2.6f))
                            }
                            dragX += pan.x
                            dragY += pan.y
                            event.changes.forEach { if (it.positionChanged()) it.consume() }
                        }
                    } while (!canceled && event.changes.any { it.pressed })

                    val c = currentCorner
                    val isBottom = c == Alignment.BottomStart || c == Alignment.BottomEnd
                    val isStart = c == Alignment.TopStart || c == Alignment.BottomStart
                    val centerX = (if (isStart) size.width / 2f else boxW - size.width / 2f) + dragX
                    val centerY = (if (!isBottom) size.height / 2f else boxH - size.height / 2f) + dragY
                    val snapStart = centerX < boxW / 2f
                    val snapTop = centerY < boxH / 2f
                    onCornerChange(
                        when {
                            snapTop && snapStart -> Alignment.TopStart
                            snapTop && !snapStart -> Alignment.TopEnd
                            !snapTop && snapStart -> Alignment.BottomStart
                            else -> Alignment.BottomEnd
                        }
                    )
                    dragX = 0f
                    dragY = 0f
                }
            }
    }

    Box(modifier = boxModifier, content = content)
}
