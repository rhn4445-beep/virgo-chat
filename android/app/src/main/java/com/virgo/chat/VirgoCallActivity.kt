package com.virgo.chat

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.media.MediaPlayer
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.scale
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import com.virgo.chat.util.DeviceContactsHelper
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Cameraswitch
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.EmojiEmotions
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.VideocamOff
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
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.data.network.VirgoWebRTCClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer

class VirgoCallActivity : ComponentActivity() {
    companion object {
        var activeInstance: VirgoCallActivity? = null
        var onAcceptCallback: ((String, String) -> Unit)? = null
        var onEndCallback: ((String, String) -> Unit)? = null
        var onSendOfferCallback: ((String, String, String, String) -> Unit)? = null
        var onSendAnswerCallback: ((String, String, String) -> Unit)? = null
        var onSendIceCallback: ((String, String, JSONObject) -> Unit)? = null
        var onSendWatchTogetherCallback: ((String, String, String, String, Long) -> Unit)? = null
    }

    private var ringPlayer: MediaPlayer? = null
    private var rtcClient: VirgoWebRTCClient? = null
    private var localRenderer: SurfaceViewRenderer? = null
    private var remoteRenderer: SurfaceViewRenderer? = null
    private var remoteSecondaryRenderer: SurfaceViewRenderer? = null
    private var hasSecondaryRemoteTrack by mutableStateOf(false)
    private var pendingSecondaryTrack: org.webrtc.VideoTrack? = null

    private var peerId: String = ""
    private var callId: String = ""
    private var callType: String = "audio"
    private var isConnectedState by mutableStateOf(false)
    private var inPipMode by mutableStateOf(false)
    private var watchUrl by mutableStateOf<String?>(null)
    private var watchPlaying by mutableStateOf(false)
    private var watchSeekTargetMs by mutableStateOf<Long?>(null)
    private var watchSeekVersion by mutableIntStateOf(0)
    private var isPickingWatchVideo = false
    private var p2pTransferProgress by mutableStateOf<Float?>(null)
    private var p2pTransferStatus by mutableStateOf("")
    private val callReactions = mutableStateListOf<Pair<Long, String>>()

    private fun enterPipIfSupported() {
        if (isPickingWatchVideo) return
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

    override fun onResume() {
        super.onResume()
        isPickingWatchVideo = false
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

                var localDragX by remember { mutableFloatStateOf(0f) }
                var localDragY by remember { mutableFloatStateOf(0f) }
                var selfCorner by remember { mutableStateOf(Alignment.TopEnd) }
                var controlsVisible by remember { mutableStateOf(true) }
                var hideTimerKey by remember { mutableIntStateOf(0) }
                var showWatchDialog by remember { mutableStateOf(false) }
                var watchLinkInput by remember { mutableStateOf("") }
                var isUploadingWatchVideo by remember { mutableStateOf(false) }
                var watchFullscreen by remember { mutableStateOf(false) }
                var remoteOnTop by remember { mutableStateOf(true) }
                var remoteOnRight by remember { mutableStateOf(true) }
                var remoteDragX by remember { mutableFloatStateOf(0f) }
                var remoteDragY by remember { mutableFloatStateOf(0f) }
                var videoPaused by remember { mutableStateOf(false) }
                var showReactionBar by remember { mutableStateOf(false) }
                var networkQuality by remember { mutableStateOf("HD") }
                val scope = rememberCoroutineScope()

                LaunchedEffect(isConnectedState) {
                    if (isConnectedState) {
                        while (true) {
                            rtcClient?.queryNetworkQuality { q ->
                                runOnUiThread { networkQuality = q }
                            }
                            delay(3000)
                        }
                    }
                }

                val videoPickerLauncher = rememberLauncherForActivityResult(
                    ActivityResultContracts.GetContent()
                ) { uri ->
                    isPickingWatchVideo = false
                    if (uri != null) {
                        val client = rtcClient
                        if (client != null && client.isDataChannelOpen()) {
                            showWatchDialog = false
                            p2pTransferProgress = 0f
                            p2pTransferStatus = "Sending video P2P (0%)..."
                            client.sendFileOverDataChannel(
                                uri = uri,
                                onProgress = { pct ->
                                    runOnUiThread {
                                        p2pTransferProgress = pct
                                        p2pTransferStatus = "Sending video P2P (${(pct * 100).toInt()}%)..."
                                    }
                                },
                                onComplete = {
                                    runOnUiThread {
                                        p2pTransferProgress = null
                                        p2pTransferStatus = ""
                                        watchUrl = uri.toString()
                                        watchPlaying = true
                                        watchSeekTargetMs = 0L
                                        watchSeekVersion++
                                    }
                                },
                                onError = { err ->
                                    runOnUiThread {
                                        p2pTransferProgress = null
                                        p2pTransferStatus = ""
                                        Toast.makeText(this@VirgoCallActivity, err, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            )
                        } else {
                            Toast.makeText(
                                this@VirgoCallActivity,
                                "Wait for call to connect before sharing a local video",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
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
                    if (callType != "video" && watchUrl != null) {
                        val activeWatchUrl = watchUrl!!
                        WatchTogetherStage(
                            modifier = Modifier.fillMaxSize(),
                            url = activeWatchUrl,
                            isPlaying = watchPlaying,
                            seekTargetMs = watchSeekTargetMs,
                            seekVersion = watchSeekVersion,
                            isFullscreen = true,
                            isLandscape = boxW > boxH,
                            controlsBottomPadding = 104.dp,
                            onSwapPosition = {},
                            onToggleFullscreen = {},
                            onTogglePlay = { posMs ->
                                val next = !watchPlaying
                                watchPlaying = next
                                onSendWatchTogetherCallback?.invoke(
                                    peerId, callId, if (next) "play" else "pause", activeWatchUrl, posMs
                                )
                            },
                            onSeek = { posMs ->
                                watchSeekTargetMs = posMs
                                watchSeekVersion++
                                onSendWatchTogetherCallback?.invoke(peerId, callId, "seek", activeWatchUrl, posMs)
                            },
                            onClose = {
                                watchUrl = null
                                watchPlaying = false
                                onSendWatchTogetherCallback?.invoke(peerId, callId, "stop", "", 0L)
                            }
                        )
                    }
                    if (callType == "video") {
                        val activeWatchUrl = watchUrl
                        val isLandscape = boxW > boxH
                        if (activeWatchUrl != null) {
                            val watchStageModifier = when {
                                watchFullscreen || inPipMode -> Modifier.fillMaxSize()
                                isLandscape && remoteOnRight -> Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.68f)
                                isLandscape && !remoteOnRight -> Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.68f)
                                remoteOnTop -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.56f)
                                else -> Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.56f)
                            }
                            val watchControlsBottomPad = when {
                                !isLandscape && !remoteOnTop && !watchFullscreen -> 12.dp
                                controlsVisible || !isConnectedState -> 104.dp
                                else -> 16.dp
                            }
                            WatchTogetherStage(
                                modifier = watchStageModifier,
                                url = activeWatchUrl,
                                isPlaying = watchPlaying,
                                seekTargetMs = watchSeekTargetMs,
                                seekVersion = watchSeekVersion,
                                isFullscreen = watchFullscreen,
                                isLandscape = isLandscape,
                                controlsBottomPadding = watchControlsBottomPad,
                                onSwapPosition = {
                                    if (isLandscape) remoteOnRight = !remoteOnRight
                                    else remoteOnTop = !remoteOnTop
                                },
                                onToggleFullscreen = { watchFullscreen = !watchFullscreen },
                                onTogglePlay = { posMs ->
                                    val next = !watchPlaying
                                    watchPlaying = next
                                    onSendWatchTogetherCallback?.invoke(
                                        peerId, callId, if (next) "play" else "pause", activeWatchUrl, posMs
                                    )
                                },
                                onSeek = { posMs ->
                                    watchSeekTargetMs = posMs
                                    watchSeekVersion++
                                    onSendWatchTogetherCallback?.invoke(peerId, callId, "seek", activeWatchUrl, posMs)
                                },
                                onClose = {
                                    watchUrl = null
                                    watchPlaying = false
                                    watchFullscreen = false
                                    onSendWatchTogetherCallback?.invoke(peerId, callId, "stop", "", 0L)
                                }
                            )
                        }
                        val baseRemoteModifier = when {
                            activeWatchUrl == null -> Modifier.fillMaxSize()
                            inPipMode -> Modifier.align(Alignment.TopStart).padding(6.dp).size(48.dp, 64.dp)
                            watchFullscreen -> Modifier.align(Alignment.TopStart).padding(16.dp).size(125.dp, 175.dp)
                            isLandscape && remoteOnRight -> Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.32f)
                            isLandscape && !remoteOnRight -> Modifier.align(Alignment.CenterStart).fillMaxHeight().fillMaxWidth(0.32f)
                            remoteOnTop -> Modifier.align(Alignment.TopCenter).fillMaxWidth().fillMaxHeight(0.44f)
                            else -> Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.44f)
                        }
                        val remoteModifier = if (activeWatchUrl != null && !watchFullscreen && !inPipMode) {
                            baseRemoteModifier
                                .offset { IntOffset(remoteDragX.roundToInt(), remoteDragY.roundToInt()) }
                                .pointerInput(activeWatchUrl, watchFullscreen, isLandscape, remoteOnTop, remoteOnRight, boxW, boxH) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            if (isLandscape) {
                                                if (remoteOnRight && remoteDragX < -boxW * 0.12f) remoteOnRight = false
                                                else if (!remoteOnRight && remoteDragX > boxW * 0.12f) remoteOnRight = true
                                            } else {
                                                if (remoteOnTop && remoteDragY > boxH * 0.12f) remoteOnTop = false
                                                else if (!remoteOnTop && remoteDragY < -boxH * 0.12f) remoteOnTop = true
                                            }
                                            remoteDragX = 0f
                                            remoteDragY = 0f
                                        },
                                        onDragCancel = {
                                            remoteDragX = 0f
                                            remoteDragY = 0f
                                        }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        if (isLandscape) remoteDragX += dragAmount.x
                                        else remoteDragY += dragAmount.y
                                    }
                                }
                        } else {
                            baseRemoteModifier
                        }
                        AndroidView(
                            factory = { ctx ->
                                SurfaceViewRenderer(ctx).apply {
                                    setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FILL)
                                    remoteRenderer = this
                                    rtcClient?.let { init(it.eglContext, null) }
                                }
                            },
                            modifier = remoteModifier
                        )
                        val isBottomCorner = selfCorner == Alignment.BottomStart || selfCorner == Alignment.BottomEnd
                        val isStartCorner = selfCorner == Alignment.TopStart || selfCorner == Alignment.BottomStart
                        val localBoxMod = if (inPipMode) {
                            Modifier
                                .align(selfCorner)
                                .padding(6.dp)
                                .size(42.dp, 58.dp)
                        } else {
                            Modifier
                                .align(selfCorner)
                                .offset { IntOffset(localDragX.roundToInt(), localDragY.roundToInt()) }
                                .padding(
                                    start = 16.dp,
                                    end = 16.dp,
                                    top = 16.dp,
                                    bottom = if (isBottomCorner) (if (controlsVisible || !isConnectedState) 114.dp else 16.dp) else 16.dp
                                )
                                .size(110.dp, 155.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(1.2.dp, VirgoGold.copy(alpha = 0.55f), RoundedCornerShape(14.dp))
                                .pointerInput(selfCorner, boxW, boxH) {
                                    detectDragGestures(
                                        onDragEnd = {
                                            val centerX = (if (isStartCorner) size.width / 2f else boxW - size.width / 2f) + localDragX
                                            val centerY = (if (!isBottomCorner) size.height / 2f else boxH - size.height / 2f) + localDragY
                                            val snapStart = centerX < boxW / 2f
                                            val snapTop = centerY < boxH / 2f
                                            selfCorner = when {
                                                snapTop && snapStart -> Alignment.TopStart
                                                snapTop && !snapStart -> Alignment.TopEnd
                                                !snapTop && snapStart -> Alignment.BottomStart
                                                else -> Alignment.BottomEnd
                                            }
                                            localDragX = 0f
                                            localDragY = 0f
                                        },
                                        onDragCancel = {
                                            localDragX = 0f
                                            localDragY = 0f
                                        }
                                    ) { change, dragAmount ->
                                        change.consume()
                                        localDragX += dragAmount.x
                                        localDragY += dragAmount.y
                                    }
                                }
                        }
                        Box(modifier = localBoxMod) {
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
                            if (videoPaused) {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(VirgoSurface.copy(alpha = 0.94f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                        Icon(Icons.Default.VideocamOff, contentDescription = "Camera Off", tint = VirgoGold, modifier = Modifier.size(24.dp))
                                        if (!inPipMode) {
                                            Spacer(Modifier.height(4.dp))
                                            Text("Cam Off", color = VirgoMuted, fontSize = 10.sp, fontWeight = FontWeight.Medium)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    val progressVal = p2pTransferProgress
                    if (progressVal != null && !inPipMode) {
                        Surface(
                            color = VirgoSurfaceElevated.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                                .padding(top = 120.dp, start = 24.dp, end = 24.dp)
                                .fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(p2pTransferStatus, color = VirgoGold, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                LinearProgressIndicator(
                                    progress = { progressVal.coerceIn(0f, 1f) },
                                    color = VirgoGold,
                                    trackColor = VirgoSurface,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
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
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = statusText,
                                color = if (isConnectedState) VirgoOnlineGreen else VirgoGold,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (isConnectedState) {
                                val qColor = when (networkQuality) {
                                    "HD" -> VirgoOnlineGreen
                                    "Fair" -> VirgoGold
                                    else -> VirgoDangerRed
                                }
                                Surface(
                                    color = qColor.copy(alpha = 0.16f),
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.border(0.6.dp, qColor.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
                                ) {
                                    Text(
                                        text = "● $networkQuality",
                                        color = qColor,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                    )
                                }
                            }
                        }
                        if (callType != "video" && isConnectedState) {
                            Spacer(Modifier.height(14.dp))
                            val eqScale by pulseTransition.animateFloat(
                                initialValue = 0.45f,
                                targetValue = 1.25f,
                                animationSpec = infiniteRepeatable(tween(380), RepeatMode.Reverse),
                                label = "audioEq"
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.height(22.dp)
                            ) {
                                listOf(10, 18, 13, 20, 12).forEachIndexed { idx, h ->
                                    val barH = if (idx % 2 == 0) (h * eqScale).coerceIn(6f, 22f)
                                    else (h * (1.7f - eqScale)).coerceIn(6f, 22f)
                                    Box(
                                        modifier = Modifier
                                            .width(3.5.dp)
                                            .height(barH.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(VirgoGold.copy(alpha = 0.85f))
                                    )
                                }
                            }
                        }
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
                        callReactions.forEach { (rid, emoji) ->
                            key(rid) {
                                val riseAnim = remember { Animatable(0f) }
                                LaunchedEffect(rid) {
                                    riseAnim.animateTo(1f, tween(1800))
                                    callReactions.removeAll { it.first == rid }
                                }
                                Text(
                                    text = emoji,
                                    fontSize = 32.sp,
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .padding(bottom = 130.dp)
                                        .offset(
                                            x = (((rid % 5L).toInt() - 2) * 26).dp,
                                            y = (-riseAnim.value * 260f).dp
                                        )
                                        .alpha(1f - riseAnim.value)
                                )
                            }
                        }
                    }

                    if (!inPipMode) {
                    AnimatedVisibility(
                        visible = controlsVisible || !isConnectedState || callType != "video",
                        enter = fadeIn(),
                        exit = fadeOut(),
                        modifier = Modifier.align(Alignment.BottomCenter)
                    ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    if (showReactionBar && isConnectedState) {
                        Surface(
                            color = VirgoSurfaceElevated.copy(alpha = 0.92f),
                            shape = RoundedCornerShape(24.dp),
                            modifier = Modifier
                                .padding(bottom = 4.dp)
                                .border(0.8.dp, VirgoGold.copy(alpha = 0.35f), RoundedCornerShape(24.dp))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                listOf("❤️", "👍", "😂", "🔥", "👏").forEach { emoji ->
                                    Text(
                                        text = emoji,
                                        fontSize = 22.sp,
                                        modifier = Modifier.clickable {
                                            rtcClient?.sendCallReaction(emoji)
                                            callReactions.add(System.currentTimeMillis() to emoji)
                                            showReactionBar = false
                                            hideTimerKey++
                                        }
                                    )
                                }
                            }
                        }
                    }
                    Surface(
                        color = Color.Transparent,
                        shape = RoundedCornerShape(36.dp),
                        modifier = Modifier
                            .padding(horizontal = 14.dp, vertical = 24.dp)
                            .fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .padding(horizontal = 8.dp, vertical = 12.dp)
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
                                        videoPaused = !videoPaused
                                        rtcClient?.setVideoEnabled(!videoPaused)
                                        hideTimerKey++
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (videoPaused) VirgoGold else Color.Black.copy(alpha = 0.32f))
                                ) {
                                    Icon(
                                        imageVector = if (videoPaused) Icons.Default.VideocamOff else Icons.Default.Videocam,
                                        contentDescription = "Camera",
                                        tint = if (videoPaused) VirgoBg else VirgoText
                                    )
                                }
                                IconButton(
                                    onClick = {
                                        rtcClient?.switchCamera()
                                        hideTimerKey++
                                    },
                                    modifier = Modifier.size(48.dp).clip(CircleShape).background(Color.Black.copy(alpha = 0.32f))
                                ) {
                                    Icon(Icons.Default.Cameraswitch, contentDescription = "Switch Camera", tint = VirgoText)
                                }
                            }
                            if (isConnectedState) {
                                IconButton(
                                    onClick = {
                                        showReactionBar = !showReactionBar
                                        hideTimerKey++
                                    },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .clip(CircleShape)
                                        .background(if (showReactionBar) VirgoGold else Color.Black.copy(alpha = 0.32f))
                                ) {
                                    Icon(
                                        Icons.Default.EmojiEmotions,
                                        contentDescription = "Reactions",
                                        tint = if (showReactionBar) VirgoBg else VirgoText
                                    )
                                }
                            }
                            IconButton(
                                onClick = {
                                    if (watchUrl != null) {
                                        watchUrl = null
                                        watchPlaying = false
                                        onSendWatchTogetherCallback?.invoke(peerId, callId, "stop", "", 0L)
                                    } else {
                                        showWatchDialog = true
                                    }
                                    hideTimerKey++
                                },
                                modifier = Modifier
                                    .size(54.dp)
                                    .clip(CircleShape)
                                    .background(if (watchUrl != null) VirgoGold else Color.Black.copy(alpha = 0.32f))
                            ) {
                                Icon(
                                    imageVector = if (watchUrl != null) Icons.Default.Close else Icons.Default.Movie,
                                    contentDescription = "Watch Together",
                                    tint = if (watchUrl != null) VirgoBg else VirgoText
                                )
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
                if (showWatchDialog) {
                    AlertDialog(
                        onDismissRequest = { if (!isUploadingWatchVideo) showWatchDialog = false },
                        containerColor = VirgoSurfaceElevated,
                        title = { Text("Watch Video Together", color = VirgoText, fontWeight = FontWeight.Bold) },
                        text = {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                Button(
                                    onClick = {
                                        isPickingWatchVideo = true
                                        videoPickerLauncher.launch("video/*")
                                    },
                                    enabled = !isUploadingWatchVideo,
                                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    if (isUploadingWatchVideo) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), color = VirgoBg, strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Uploading video...")
                                    } else {
                                        Icon(Icons.Default.VideoLibrary, contentDescription = null)
                                        Spacer(Modifier.width(8.dp))
                                        Text("Pick Video from Device")
                                    }
                                }
                                HorizontalDivider(color = VirgoGold.copy(alpha = 0.25f))
                                OutlinedTextField(
                                    value = watchLinkInput,
                                    onValueChange = { watchLinkInput = it },
                                    label = { Text("Or paste video / YouTube link") },
                                    singleLine = true,
                                    enabled = !isUploadingWatchVideo,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                enabled = !isUploadingWatchVideo && watchLinkInput.trim().isNotBlank(),
                                onClick = {
                                    val cleanUrl = watchLinkInput.trim()
                                    showWatchDialog = false
                                    watchLinkInput = ""
                                    watchUrl = cleanUrl
                                    watchPlaying = true
                                    watchSeekTargetMs = 0L
                                    watchSeekVersion++
                                    onSendWatchTogetherCallback?.invoke(peerId, callId, "load", cleanUrl, 0L)
                                }
                            ) {
                                Text("Watch Link", color = VirgoGold)
                            }
                        },
                        dismissButton = {
                            TextButton(
                                enabled = !isUploadingWatchVideo,
                                onClick = { showWatchDialog = false }
                            ) {
                                Text("Cancel", color = VirgoMuted)
                            }
                        }
                    )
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
                        pendingSecondaryTrack = track
                        hasSecondaryRemoteTrack = true
                        remoteSecondaryRenderer?.let { r ->
                            runCatching { r.init(rtcClient!!.eglContext, null) }
                            track.addSink(r)
                        }
                    } else {
                        remoteRenderer?.let { r ->
                            runCatching { r.init(rtcClient!!.eglContext, null) }
                            track.addSink(r)
                        }
                    }
                }
            },
            onConnected = {
                runOnUiThread { isConnectedState = true }
            },
            onIncomingFileProgress = { pct ->
                runOnUiThread {
                    p2pTransferProgress = pct
                    p2pTransferStatus = "Receiving video P2P (${(pct * 100).toInt()}%)..."
                }
            },
            onIncomingFileReady = { file ->
                runOnUiThread {
                    p2pTransferProgress = null
                    p2pTransferStatus = ""
                    watchUrl = Uri.fromFile(file).toString()
                    watchPlaying = true
                    watchSeekTargetMs = 0L
                    watchSeekVersion++
                }
            },
            onIncomingFileError = { err ->
                runOnUiThread {
                    p2pTransferProgress = null
                    p2pTransferStatus = ""
                    Toast.makeText(this@VirgoCallActivity, err, Toast.LENGTH_SHORT).show()
                }
            },
            onIncomingCallReaction = { emoji ->
                runOnUiThread {
                    callReactions.add(System.currentTimeMillis() to emoji)
                }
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

    fun onRemoteWatchTogether(action: String, url: String, positionMs: Long) {
        runOnUiThread {
            when (action) {
                "load" -> {
                    watchUrl = url.ifBlank { null }
                    watchPlaying = true
                    watchSeekTargetMs = positionMs
                    watchSeekVersion++
                }
                "play" -> {
                    watchPlaying = true
                    watchSeekTargetMs = positionMs
                    watchSeekVersion++
                }
                "pause" -> {
                    watchPlaying = false
                    watchSeekTargetMs = positionMs
                    watchSeekVersion++
                }
                "seek" -> {
                    watchSeekTargetMs = positionMs
                    watchSeekVersion++
                }
                "stop" -> {
                    watchUrl = null
                    watchPlaying = false
                    watchSeekTargetMs = null
                }
            }
        }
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
        runCatching {
            cacheDir.listFiles()?.filter { it.name.startsWith("wt_") && it.name.endsWith(".mp4") }?.forEach { it.delete() }
        }
        VirgoForegroundService.isCallActive = false
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }
}

private fun extractYouTubeVideoId(url: String): String? {
    val trimmed = url.trim()
    val patterns = listOf(
        Regex("""youtu\.be/([A-Za-z0-9_-]{11})"""),
        Regex("""youtube\.com/watch\?.*v=([A-Za-z0-9_-]{11})"""),
        Regex("""youtube\.com/shorts/([A-Za-z0-9_-]{11})"""),
        Regex("""youtube\.com/embed/([A-Za-z0-9_-]{11})""")
    )
    for (p in patterns) {
        val m = p.find(trimmed)
        if (m != null) return m.groupValues[1]
    }
    return null
}

private fun formatMediaTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hrs = totalSec / 3600L
    val mins = (totalSec % 3600L) / 60L
    val secs = totalSec % 60L
    return if (hrs > 0) String.format("%d:%02d:%02d", hrs, mins, secs)
    else String.format("%d:%02d", mins, secs)
}

private class VirgoYtJsBridge(
    private val onReady: () -> Unit,
    private val onProgress: (Long, Long) -> Unit,
    private val onState: (Int) -> Unit
) {
    @JavascriptInterface
    fun notifyReady() = onReady()

    @JavascriptInterface
    fun notifyProgress(posSec: Double, durSec: Double) {
        onProgress((posSec * 1000.0).toLong(), (durSec * 1000.0).toLong())
    }

    @JavascriptInterface
    fun notifyState(state: Int) = onState(state)
}

@Composable
internal fun WatchTogetherStage(
    modifier: Modifier = Modifier,
    url: String,
    isPlaying: Boolean,
    seekTargetMs: Long?,
    seekVersion: Int,
    isFullscreen: Boolean,
    isLandscape: Boolean,
    controlsBottomPadding: androidx.compose.ui.unit.Dp,
    onSwapPosition: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onTogglePlay: (Long) -> Unit,
    onSeek: (Long) -> Unit,
    onClose: () -> Unit
) {
    val ytId = remember(url) { extractYouTubeVideoId(url) }
    var videoViewRef by remember { mutableStateOf<VideoView?>(null) }
    var mediaPlayerRef by remember { mutableStateOf<MediaPlayer?>(null) }
    var ytWebViewRef by remember { mutableStateOf<WebView?>(null) }
    var durationMs by remember { mutableStateOf(0L) }
    var currentPosMs by remember { mutableStateOf(0L) }
    var isBuffering by remember(url) { mutableStateOf(true) }
    var videoMuted by remember { mutableStateOf(false) }
    var controlsVisible by remember { mutableStateOf(true) }
    var interactionKey by remember { mutableIntStateOf(0) }
    var seekFlashText by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(controlsVisible, interactionKey, isPlaying) {
        if (controlsVisible && isPlaying) {
            delay(4000)
            controlsVisible = false
        }
    }

    LaunchedEffect(seekFlashText) {
        if (seekFlashText != null) {
            delay(700)
            seekFlashText = null
        }
    }

    LaunchedEffect(url, isPlaying, videoViewRef, ytWebViewRef) {
        if (ytId != null) {
            val js = if (isPlaying) "window.virgoPlay && window.virgoPlay();" else "window.virgoPause && window.virgoPause();"
            ytWebViewRef?.post { ytWebViewRef?.evaluateJavascript(js, null) }
        } else {
            val vv = videoViewRef ?: return@LaunchedEffect
            if (isPlaying && !vv.isPlaying) {
                runCatching { vv.start() }
            } else if (!isPlaying && vv.isPlaying) {
                runCatching { vv.pause() }
            }
        }
    }

    LaunchedEffect(seekVersion) {
        val target = seekTargetMs ?: return@LaunchedEffect
        if (ytId != null) {
            val sec = target / 1000.0
            ytWebViewRef?.post { ytWebViewRef?.evaluateJavascript("window.virgoSeek && window.virgoSeek($sec);", null) }
        } else {
            val vv = videoViewRef ?: return@LaunchedEffect
            if (kotlin.math.abs(vv.currentPosition - target) > 1200) {
                runCatching { vv.seekTo(target.toInt()) }
            }
        }
    }

    LaunchedEffect(videoMuted, mediaPlayerRef, ytWebViewRef) {
        if (ytId != null) {
            val js = if (videoMuted) "window.virgoMute && window.virgoMute(true);" else "window.virgoMute && window.virgoMute(false);"
            ytWebViewRef?.post { ytWebViewRef?.evaluateJavascript(js, null) }
        } else {
            runCatching {
                val vol = if (videoMuted) 0f else 1f
                mediaPlayerRef?.setVolume(vol, vol)
            }
        }
    }

    LaunchedEffect(videoViewRef, isPlaying) {
        if (ytId != null) return@LaunchedEffect
        while (true) {
            val vv = videoViewRef
            if (vv != null) {
                runCatching {
                    currentPosMs = vv.currentPosition.toLong()
                    if (vv.duration > 0) durationMs = vv.duration.toLong()
                }
            }
            delay(500)
        }
    }

    Box(
        modifier = modifier
            .background(Color.Black)
            .pointerInput(url, durationMs, currentPosMs) {
                detectTapGestures(
                    onTap = {
                        controlsVisible = !controlsVisible
                        if (controlsVisible) interactionKey++
                    },
                    onDoubleTap = { offset ->
                        val isRight = offset.x > size.width / 2f
                        val delta = if (isRight) 10_000L else -10_000L
                        val maxD = if (durationMs > 0L) durationMs else Long.MAX_VALUE
                        val target = (currentPosMs + delta).coerceIn(0L, maxD)
                        currentPosMs = target
                        seekFlashText = if (isRight) "+10s ⏩" else "⏪ -10s"
                        onSeek(target)
                        interactionKey++
                    }
                )
            }
    ) {
        if (ytId != null) {
            val ytHtml = remember(ytId) {
                """
                <!DOCTYPE html>
                <html>
                <head>
                  <meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1,user-scalable=no"/>
                  <style>
                    html,body{margin:0;padding:0;width:100%;height:100%;background:#000;overflow:hidden;}
                    #player{width:100%;height:100%;}
                  </style>
                </head>
                <body>
                  <div id="player"></div>
                  <script src="https://www.youtube.com/iframe_api"></script>
                  <script>
                    var p = null;
                    function onYouTubeIframeAPIReady() {
                      p = new YT.Player('player', {
                        videoId: '$ytId',
                        playerVars: { autoplay: 1, playsinline: 1, rel: 0, controls: 0, modestbranding: 1, enablejsapi: 1 },
                        events: {
                          onReady: function() {
                            if (window.VirgoYt) window.VirgoYt.notifyReady();
                            setInterval(function() {
                              if (p && p.getCurrentTime && p.getDuration && window.VirgoYt) {
                                window.VirgoYt.notifyProgress(p.getCurrentTime() || 0, p.getDuration() || 0);
                              }
                            }, 500);
                          },
                          onStateChange: function(e) {
                            if (window.VirgoYt) window.VirgoYt.notifyState(e.data);
                          }
                        }
                      });
                    }
                    window.virgoPlay = function(){ if(p && p.playVideo) p.playVideo(); };
                    window.virgoPause = function(){ if(p && p.pauseVideo) p.pauseVideo(); };
                    window.virgoSeek = function(sec){ if(p && p.seekTo) p.seekTo(sec, true); };
                    window.virgoMute = function(m){ if(p){ m ? p.mute() : p.unMute(); } };
                  </script>
                </body>
                </html>
                """.trimIndent()
            }
            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        ytWebViewRef = this
                        layoutParams = android.view.ViewGroup.LayoutParams(
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                            android.view.ViewGroup.LayoutParams.MATCH_PARENT
                        )
                        setBackgroundColor(android.graphics.Color.BLACK)
                        setLayerType(android.view.View.LAYER_TYPE_HARDWARE, null)
                        settings.javaScriptEnabled = true
                        settings.mediaPlaybackRequiresUserGesture = false
                        settings.domStorageEnabled = true
                        settings.useWideViewPort = true
                        settings.loadWithOverviewMode = true
                        settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
                        webChromeClient = WebChromeClient()
                        webViewClient = WebViewClient()
                        addJavascriptInterface(
                            VirgoYtJsBridge(
                                onReady = { post { isBuffering = false } },
                                onProgress = { pos, dur ->
                                    post {
                                        currentPosMs = pos
                                        if (dur > 0L) durationMs = dur
                                    }
                                },
                                onState = { st ->
                                    post {
                                        isBuffering = (st == 3)
                                    }
                                }
                            ),
                            "VirgoYt"
                        )
                        tag = ytId
                        loadDataWithBaseURL("https://virgo-chat-n860.onrender.com/", ytHtml, "text/html", "utf-8", null)
                    }
                },
                update = { view ->
                    if (view.tag != ytId) {
                        view.tag = ytId
                        isBuffering = true
                        view.loadDataWithBaseURL("https://virgo-chat-n860.onrender.com/", ytHtml, "text/html", "utf-8", null)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AndroidView(
                factory = { ctx ->
                    VideoView(ctx).apply {
                        videoViewRef = this
                        setVideoURI(Uri.parse(url))
                        setOnPreparedListener { mp ->
                            mediaPlayerRef = mp
                            durationMs = mp.duration.toLong()
                            isBuffering = false
                            val vol = if (videoMuted) 0f else 1f
                            runCatching { mp.setVolume(vol, vol) }
                            if (isPlaying) start()
                        }
                        setOnInfoListener { _, what, _ ->
                            when (what) {
                                MediaPlayer.MEDIA_INFO_BUFFERING_START -> isBuffering = true
                                MediaPlayer.MEDIA_INFO_BUFFERING_END, MediaPlayer.MEDIA_INFO_VIDEO_RENDERING_START -> isBuffering = false
                            }
                            false
                        }
                        setOnErrorListener { _, _, _ ->
                            isBuffering = false
                            Toast.makeText(ctx, "Cannot play this video link", Toast.LENGTH_SHORT).show()
                            true
                        }
                    }
                },
                update = { view ->
                    if (view.tag != url) {
                        view.tag = url
                        isBuffering = true
                        view.setVideoURI(Uri.parse(url))
                    }
                },
                modifier = Modifier.fillMaxSize().align(Alignment.Center)
            )
        }

        if (isBuffering) {
            CircularProgressIndicator(
                color = VirgoGold,
                modifier = Modifier.align(Alignment.Center).size(38.dp),
                strokeWidth = 3.dp
            )
        }

        val flash = seekFlashText
        if (flash != null) {
            Surface(
                color = Color.Black.copy(alpha = 0.72f),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.align(Alignment.Center)
            ) {
                Text(
                    text = flash,
                    color = VirgoGold,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.58f),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text(
                    text = if (isPlaying) "● Synced" else "❚❚ Paused",
                    color = if (isPlaying) VirgoOnlineGreen else VirgoGold,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut(),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = controlsBottomPadding, start = 12.dp, end = 12.dp)
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(Color.Black.copy(alpha = 0.65f))
                .padding(horizontal = 10.dp, vertical = 4.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(
                    onClick = { onTogglePlay(currentPosMs); interactionKey++ },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                        contentDescription = if (isPlaying) "Pause" else "Play",
                        tint = VirgoGold
                    )
                }
                Text(
                    text = formatMediaTime(currentPosMs),
                    color = VirgoText,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
                val maxDur = durationMs.coerceAtLeast(1L).toFloat()
                Slider(
                    value = currentPosMs.toFloat().coerceIn(0f, maxDur),
                    onValueChange = { currentPosMs = it.toLong(); interactionKey++ },
                    onValueChangeFinished = { onSeek(currentPosMs); interactionKey++ },
                    valueRange = 0f..maxDur,
                    modifier = Modifier.weight(1f),
                    colors = SliderDefaults.colors(thumbColor = VirgoGold, activeTrackColor = VirgoGold)
                )
                Text(
                    text = formatMediaTime(durationMs),
                    color = VirgoMuted,
                    fontSize = 11.sp,
                    modifier = Modifier.padding(horizontal = 4.dp)
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { videoMuted = !videoMuted; interactionKey++ },
                    modifier = Modifier.size(34.dp)
                ) {
                    Icon(
                        imageVector = if (videoMuted) Icons.AutoMirrored.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        contentDescription = "Mute Video",
                        tint = if (videoMuted) VirgoGold else VirgoText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                if (!isFullscreen) {
                    IconButton(onClick = { onSwapPosition(); interactionKey++ }, modifier = Modifier.size(34.dp)) {
                        Icon(
                            imageVector = if (isLandscape) Icons.Default.SwapHoriz else Icons.Default.SwapVert,
                            contentDescription = "Swap Video Position",
                            tint = VirgoText,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                IconButton(onClick = { onToggleFullscreen(); interactionKey++ }, modifier = Modifier.size(34.dp)) {
                    Icon(
                        imageVector = if (isFullscreen) Icons.Default.FullscreenExit else Icons.Default.Fullscreen,
                        contentDescription = if (isFullscreen) "Split View" else "Full Screen Video",
                        tint = VirgoText,
                        modifier = Modifier.size(18.dp)
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Default.Close, contentDescription = "Close Watch Together", tint = VirgoDangerRed, modifier = Modifier.size(18.dp))
                }
            }
        }
        }
    }
}
