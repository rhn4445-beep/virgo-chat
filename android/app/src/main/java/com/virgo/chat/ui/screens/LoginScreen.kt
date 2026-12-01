package com.virgo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun LoginScreen(onLoginSuccess: (userId: String, token: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var modeOtp by remember { mutableStateOf(false) }
    var userIdInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var otpSent by remember { mutableStateOf(false) }
    var otpCode by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }

    val fieldColors = TextFieldDefaults.colors(
        focusedContainerColor = VirgoSurfaceElevated,
        unfocusedContainerColor = VirgoSurfaceElevated,
        focusedIndicatorColor = Color.Transparent,
        unfocusedIndicatorColor = Color.Transparent,
        focusedTextColor = VirgoText,
        unfocusedTextColor = VirgoText,
        focusedLabelColor = VirgoGold,
        unfocusedLabelColor = VirgoMuted
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0A1020), VirgoBg)))
            .systemBarsPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier
                .fillMaxWidth()
                .border(1.dp, VirgoGold.copy(alpha = 0.25f), RoundedCornerShape(28.dp))
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✦", color = VirgoBg, fontSize = 32.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(14.dp))
                Text(
                    text = "VIRGO",
                    color = VirgoGold,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Encrypted Celestial Messenger",
                    color = VirgoMuted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(22.dp))

                // Sleek pill segmented control
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(VirgoBg)
                        .padding(4.dp)
                ) {
                    listOf(false to "ID + PIN", true to "Email OTP").forEach { (isOtp, title) ->
                        val active = modeOtp == isOtp
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) VirgoGold else Color.Transparent)
                                .clickable { modeOtp = isOtp; errorText = "" }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                color = if (active) VirgoBg else VirgoMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                TextField(
                    value = userIdInput,
                    onValueChange = { userIdInput = it },
                    label = { Text(if (modeOtp) "Email Address" else "Username or Email") },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))

                if (!modeOtp) {
                    TextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text("4-6 Digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (otpSent) {
                    TextField(
                        value = otpCode,
                        onValueChange = { otpCode = it },
                        label = { Text("6-Digit OTP Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = errorText, color = VirgoDangerRed, fontSize = 13.sp)
                }

                Spacer(Modifier.height(22.dp))

                Button(
                    onClick = {
                        errorText = ""
                        if (userIdInput.isBlank()) {
                            errorText = "Please enter your User ID or Email"
                            return@Button
                        }
                        loading = true
                        scope.launch {
                            if (!modeOtp) {
                                if (pinInput.length < 4) {
                                    loading = false
                                    errorText = "PIN must be at least 4 digits"
                                    return@launch
                                }
                                val res = VirgoApiClient.loginWithPin(userIdInput, pinInput)
                                loading = false
                                if (res.ok) onLoginSuccess(res.userId, res.token)
                                else errorText = res.error
                            } else if (!otpSent) {
                                val (ok, msg) = VirgoApiClient.sendEmailOtp(userIdInput)
                                loading = false
                                if (ok) otpSent = true else errorText = msg
                            } else {
                                val res = VirgoApiClient.verifyEmailOtp(userIdInput, otpCode)
                                loading = false
                                if (res.ok) onLoginSuccess(res.userId, res.token)
                                else errorText = res.error
                            }
                        }
                    },
                    enabled = !loading,
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = VirgoBg, strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = when {
                                !modeOtp -> "Continue to Virgo"
                                !otpSent -> "Send OTP Code"
                                else -> "Verify & Sign In"
                            },
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }
}
