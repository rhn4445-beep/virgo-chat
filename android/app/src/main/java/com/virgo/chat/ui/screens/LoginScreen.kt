package com.virgo.chat.ui.screens

import android.app.Activity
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.firebase.FirebaseException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.PhoneAuthCredential
import com.google.firebase.auth.PhoneAuthOptions
import com.google.firebase.auth.PhoneAuthProvider
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit

@Composable
fun LoginScreen(onLoginSuccess: (userId: String, token: String) -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val scope = rememberCoroutineScope()

    var authMode by remember { mutableIntStateOf(0) } // 0=Phone SMS, 1=ID+PIN, 2=Email OTP
    var countryCode by remember { mutableStateOf("+91") }
    var showCountryPicker by remember { mutableStateOf(false) }
    var phoneInput by remember { mutableStateOf("") }
    var verificationId by remember { mutableStateOf("") }
    var smsOtpCode by remember { mutableStateOf("") }

    var userIdInput by remember { mutableStateOf("") }
    var pinInput by remember { mutableStateOf("") }
    var emailOtpSent by remember { mutableStateOf(false) }
    var emailOtpCode by remember { mutableStateOf("") }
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

    fun signInWithFirebaseCredential(credential: PhoneAuthCredential, fullPhone: String) {
        FirebaseAuth.getInstance().signInWithCredential(credential)
            .addOnCompleteListener { task ->
                if (task.isSuccessful) {
                    val uid = task.result?.user?.uid ?: fullPhone
                    val verifiedPhone = task.result?.user?.phoneNumber ?: fullPhone
                    scope.launch {
                        val res = VirgoApiClient.loginWithVerifiedPhone(verifiedPhone, uid)
                        loading = false
                        if (res.ok) onLoginSuccess(res.userId, res.token)
                        else errorText = res.error
                    }
                } else {
                    loading = false
                    errorText = task.exception?.localizedMessage ?: "Invalid OTP code"
                }
            }
    }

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
                    text = "Verify your phone number to continue",
                    color = VirgoMuted,
                    fontSize = 13.sp
                )
                Spacer(Modifier.height(22.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(VirgoBg)
                        .padding(4.dp)
                ) {
                    listOf(0 to "Phone", 1 to "ID + PIN", 2 to "Email").forEach { (idx, title) ->
                        val active = authMode == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (active) VirgoGold else Color.Transparent)
                                .clickable { authMode = idx; errorText = "" }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = title,
                                color = if (active) VirgoBg else VirgoMuted,
                                fontWeight = FontWeight.Bold,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                Spacer(Modifier.height(18.dp))

                when (authMode) {
                    0 -> {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box {
                                Surface(
                                    color = VirgoSurfaceElevated,
                                    shape = RoundedCornerShape(16.dp),
                                    modifier = Modifier
                                        .height(56.dp)
                                        .clickable { showCountryPicker = true }
                                        .padding(horizontal = 16.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(countryCode, color = VirgoGold, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                    }
                                }
                                DropdownMenu(
                                    expanded = showCountryPicker,
                                    onDismissRequest = { showCountryPicker = false },
                                    containerColor = VirgoSurface
                                ) {
                                    listOf(
                                        "+91" to "🇮🇳 India (+91)",
                                        "+1" to "🇺🇸 USA/Canada (+1)",
                                        "+44" to "🇬🇧 UK (+44)",
                                        "+971" to "🇦🇪 UAE (+971)",
                                        "+61" to "🇦🇺 Australia (+61)"
                                    ).forEach { (code, label) ->
                                        DropdownMenuItem(
                                            text = { Text(label, color = VirgoText) },
                                            onClick = { countryCode = code; showCountryPicker = false }
                                        )
                                    }
                                }
                            }
                            TextField(
                                value = phoneInput,
                                onValueChange = { phoneInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Phone Number") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                shape = RoundedCornerShape(16.dp),
                                colors = fieldColors,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        if (verificationId.isNotBlank()) {
                            Spacer(Modifier.height(12.dp))
                            TextField(
                                value = smsOtpCode,
                                onValueChange = { if (it.length <= 6) smsOtpCode = it.filter { ch -> ch.isDigit() } },
                                label = { Text("6-Digit SMS OTP") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(16.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                    1 -> {
                        TextField(
                            value = userIdInput,
                            onValueChange = { userIdInput = it },
                            label = { Text("Username or Email") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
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
                    }
                    2 -> {
                        TextField(
                            value = userIdInput,
                            onValueChange = { userIdInput = it },
                            label = { Text("Email Address") },
                            singleLine = true,
                            shape = RoundedCornerShape(16.dp),
                            colors = fieldColors,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (emailOtpSent) {
                            Spacer(Modifier.height(12.dp))
                            TextField(
                                value = emailOtpCode,
                                onValueChange = { emailOtpCode = it },
                                label = { Text("6-Digit Email OTP") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                shape = RoundedCornerShape(16.dp),
                                colors = fieldColors,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

                if (errorText.isNotBlank()) {
                    Spacer(Modifier.height(10.dp))
                    Text(text = errorText, color = VirgoDangerRed, fontSize = 13.sp)
                }

                Spacer(Modifier.height(22.dp))

                Button(
                    onClick = {
                        errorText = ""
                        when (authMode) {
                            0 -> {
                                val cleanDigits = phoneInput.trim()
                                if (cleanDigits.length < 7) {
                                    errorText = "Enter a valid phone number"
                                    return@Button
                                }
                                val fullPhone = "$countryCode$cleanDigits"
                                if (verificationId.isBlank()) {
                                    if (activity == null) {
                                        errorText = "Activity unavailable"
                                        return@Button
                                    }
                                    loading = true
                                    val callbacks = object : PhoneAuthProvider.OnVerificationStateChangedCallbacks() {
                                        override fun onVerificationCompleted(cred: PhoneAuthCredential) {
                                            signInWithFirebaseCredential(cred, fullPhone)
                                        }
                                        override fun onVerificationFailed(e: FirebaseException) {
                                            loading = false
                                            errorText = e.localizedMessage ?: "SMS verification failed"
                                        }
                                        override fun onCodeSent(vid: String, token: PhoneAuthProvider.ForceResendingToken) {
                                            loading = false
                                            verificationId = vid
                                        }
                                    }
                                    val options = PhoneAuthOptions.newBuilder(FirebaseAuth.getInstance())
                                        .setPhoneNumber(fullPhone)
                                        .setTimeout(60L, TimeUnit.SECONDS)
                                        .setActivity(activity)
                                        .setCallbacks(callbacks)
                                        .build()
                                    PhoneAuthProvider.verifyPhoneNumber(options)
                                } else {
                                    if (smsOtpCode.length < 6) {
                                        errorText = "Enter the 6-digit SMS code"
                                        return@Button
                                    }
                                    loading = true
                                    val cred = PhoneAuthProvider.getCredential(verificationId, smsOtpCode)
                                    signInWithFirebaseCredential(cred, fullPhone)
                                }
                            }
                            1 -> {
                                if (userIdInput.isBlank() || pinInput.length < 4) {
                                    errorText = "Enter User ID and at least 4-digit PIN"
                                    return@Button
                                }
                                loading = true
                                scope.launch {
                                    val res = VirgoApiClient.loginWithPin(userIdInput, pinInput)
                                    loading = false
                                    if (res.ok) onLoginSuccess(res.userId, res.token)
                                    else errorText = res.error
                                }
                            }
                            2 -> {
                                if (userIdInput.isBlank()) {
                                    errorText = "Enter your Email Address"
                                    return@Button
                                }
                                loading = true
                                scope.launch {
                                    if (!emailOtpSent) {
                                        val (ok, msg) = VirgoApiClient.sendEmailOtp(userIdInput)
                                        loading = false
                                        if (ok) emailOtpSent = true else errorText = msg
                                    } else {
                                        val res = VirgoApiClient.verifyEmailOtp(userIdInput, emailOtpCode)
                                        loading = false
                                        if (res.ok) onLoginSuccess(res.userId, res.token)
                                        else errorText = res.error
                                    }
                                }
                            }
                        }
                    },
                    enabled = !loading,
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().height(52.dp)
                ) {
                    if (loading) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = VirgoBg, strokeWidth = 2.dp)
                    } else {
                        Text(
                            text = when (authMode) {
                                0 -> if (verificationId.isBlank()) "Send SMS Code" else "Verify & Continue"
                                1 -> "Continue to Virgo"
                                else -> if (!emailOtpSent) "Send Email OTP" else "Verify & Sign In"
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
