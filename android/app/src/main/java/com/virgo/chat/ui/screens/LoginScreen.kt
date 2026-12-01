package com.virgo.chat.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(VirgoBg)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            color = VirgoSurface,
            shape = RoundedCornerShape(24.dp),
            tonalElevation = 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "✦ VIRGO",
                    color = VirgoGold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 2.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Native Android Messenger",
                    color = VirgoMuted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(24.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = !modeOtp,
                        onClick = { modeOtp = false; errorText = "" },
                        label = { Text("User ID + PIN") },
                        modifier = Modifier.weight(1f)
                    )
                    FilterChip(
                        selected = modeOtp,
                        onClick = { modeOtp = true; errorText = "" },
                        label = { Text("Email OTP") },
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(16.dp))

                OutlinedTextField(
                    value = userIdInput,
                    onValueChange = { userIdInput = it },
                    label = { Text(if (modeOtp) "Email Address" else "Username or Email") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(12.dp))

                if (!modeOtp) {
                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = { pinInput = it },
                        label = { Text("4-6 Digit PIN") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (otpSent) {
                    OutlinedTextField(
                        value = otpCode,
                        onValueChange = { otpCode = it },
                        label = { Text("Enter OTP Code") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (errorText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = errorText, color = VirgoDangerRed, fontSize = 13.sp)
                }

                Spacer(Modifier.height(20.dp))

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
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = VirgoBg, strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = when {
                                !modeOtp -> "Sign In / Register"
                                !otpSent -> "Send OTP"
                                else -> "Verify & Sign In"
                            },
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}
