package com.virgo.chat

import android.content.Context
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CallEnd
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MicOff
import androidx.compose.material.icons.filled.VolumeUp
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
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.delay

class VirgoCallActivity : ComponentActivity() {
    companion object {
        var activeInstance: VirgoCallActivity? = null
        var onAcceptCallback: ((String, String) -> Unit)? = null
        var onEndCallback: ((String, String) -> Unit)? = null
    }

    private var ringPlayer: MediaPlayer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        activeInstance = this

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        } else {
            @Suppress("DEPRECATION")
            window.addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
            )
        }

        val peerId = intent.getStringExtra("peerId") ?: "Unknown"
        val callId = intent.getStringExtra("callId") ?: ""
        val callType = intent.getStringExtra("callType") ?: "audio"
        val isIncoming = intent.getBooleanExtra("isIncoming", false)

        VirgoForegroundService.isCallActive = true
        NotificationHelper.cancelCallNotification(this)

        if (isIncoming) {
            runCatching {
                ringPlayer = MediaPlayer.create(this, R.raw.virgo_chime)?.apply {
                    isLooping = true
                    start()
                }
            }
        }

        setContent {
            VirgoTheme {
                var connected by remember { mutableStateOf(!isIncoming) }
                var seconds by remember { mutableIntStateOf(0) }
                var muted by remember { mutableStateOf(false) }
                var speaker by remember { mutableStateOf(false) }

                LaunchedEffect(connected) {
                    if (connected) {
                        while (true) {
                            delay(1000)
                            seconds++
                        }
                    }
                }

                val timerText = remember(seconds, connected, isIncoming) {
                    if (!connected) {
                        if (isIncoming) "Incoming ${callType.replaceFirstChar { it.uppercase() }} Call..."
                        else "Ringing..."
                    } else {
                        String.format("%02d:%02d", seconds / 60, seconds % 60)
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF0D1528), VirgoBg)))
                        .systemBarsPadding()
                        .padding(28.dp)
                ) {
                    Column(
                        modifier = Modifier.align(Alignment.TopCenter).padding(top = 48.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Box(
                            modifier = Modifier
                                .size(110.dp)
                                .clip(CircleShape)
                                .background(VirgoSurfaceElevated)
                                .border(2.dp, VirgoGold, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = peerId.firstOrNull()?.uppercaseChar()?.toString() ?: "V",
                                color = VirgoGold,
                                fontSize = 42.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Spacer(Modifier.height(20.dp))
                        Text(peerId, color = VirgoText, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        Text(timerText, color = VirgoGold, fontSize = 15.sp)
                    }

                    Row(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .padding(bottom = 36.dp)
                            .fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!connected && isIncoming) {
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
                                    connected = true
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
                                onClick = { muted = !muted },
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(if (muted) VirgoGold else VirgoSurfaceElevated)
                            ) {
                                Icon(
                                    imageVector = if (muted) Icons.Default.MicOff else Icons.Default.Mic,
                                    contentDescription = "Mute",
                                    tint = if (muted) VirgoBg else VirgoText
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
                                modifier = Modifier.size(68.dp)
                            ) {
                                Icon(Icons.Default.CallEnd, contentDescription = "End Call", modifier = Modifier.size(30.dp))
                            }
                            IconButton(
                                onClick = {
                                    speaker = !speaker
                                    val am = getSystemService(Context.AUDIO_SERVICE) as? AudioManager
                                    @Suppress("DEPRECATION")
                                    am?.isSpeakerphoneOn = speaker
                                },
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(if (speaker) VirgoGold else VirgoSurfaceElevated)
                            ) {
                                Icon(Icons.Default.VolumeUp, contentDescription = "Speaker", tint = if (speaker) VirgoBg else VirgoText)
                            }
                        }
                    }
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
        VirgoForegroundService.isCallActive = false
        if (activeInstance === this) activeInstance = null
        super.onDestroy()
    }
}
