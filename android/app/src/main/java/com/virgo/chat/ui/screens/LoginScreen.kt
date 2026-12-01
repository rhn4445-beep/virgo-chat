package com.virgo.chat.ui.screens

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.os.Message
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.virgo.chat.data.network.VirgoApiClient
import com.virgo.chat.ui.theme.*
import kotlinx.coroutines.launch
import java.util.UUID

private const val PHONE_EMAIL_CLIENT_ID = "11897989926807155147"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onLoginSuccess: (userId: String, token: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var showPhoneAuthWebView by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }
    val deviceId = remember { UUID.randomUUID().toString() }

    fun handleUrlIfAuthComplete(url: String): Boolean {
        if (url.startsWith("virgo://auth-success")) {
            val uri = Uri.parse(url)
            val uid = uri.getQueryParameter("userId").orEmpty()
            val tok = uri.getQueryParameter("token").orEmpty()
            showPhoneAuthWebView = false
            if (uid.isNotBlank()) {
                onLoginSuccess(uid, tok)
            } else {
                errorText = "Verification did not return a phone number"
            }
            return true
        }
        val uri = runCatching { Uri.parse(url) }.getOrNull() ?: return false
        val accessToken = uri.getQueryParameter("access_token")
        if (!accessToken.isNullOrBlank()) {
            showPhoneAuthWebView = false
            verifying = true
            scope.launch {
                val res = VirgoApiClient.loginWithPhoneEmailToken(accessToken)
                verifying = false
                if (res.ok && res.userId.isNotBlank()) {
                    onLoginSuccess(res.userId, res.token)
                } else {
                    errorText = res.error.ifBlank { "Phone verification failed" }
                }
            }
            return true
        }
        return false
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF0A1020), VirgoBg)))
            .systemBarsPadding()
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
                modifier = Modifier.padding(28.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(Brush.linearGradient(listOf(VirgoGold, VirgoGoldDim))),
                    contentAlignment = Alignment.Center
                ) {
                    Text("✦", color = VirgoBg, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = "VIRGO",
                    color = VirgoGold,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = 4.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "Verify your mobile number to get started",
                    color = VirgoMuted,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center
                )

                if (errorText.isNotBlank()) {
                    Spacer(Modifier.height(14.dp))
                    Text(text = errorText, color = VirgoDangerRed, fontSize = 13.sp, textAlign = TextAlign.Center)
                }

                Spacer(Modifier.height(28.dp))

                Button(
                    onClick = {
                        errorText = ""
                        showPhoneAuthWebView = true
                    },
                    enabled = !verifying,
                    colors = ButtonDefaults.buttonColors(containerColor = VirgoGold, contentColor = VirgoBg),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    if (verifying) {
                        CircularProgressIndicator(modifier = Modifier.size(22.dp), color = VirgoBg, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Phone, contentDescription = null)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = "Continue with Phone Number",
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp
                        )
                    }
                }
            }
        }
    }

    if (showPhoneAuthWebView) {
        val redirectUrl = "${VirgoApiClient.BASE_URL}/api/auth/phone-email-callback"
        val authUrl = "https://auth.phone.email/log-in?client_id=$PHONE_EMAIL_CLIENT_ID&auth_type=4&device=${Uri.encode(deviceId)}&redirect_url=${Uri.encode(redirectUrl)}"

        Dialog(
            onDismissRequest = { showPhoneAuthWebView = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(VirgoBg)
                    .systemBarsPadding()
            ) {
                AndroidView(
                    factory = { ctx ->
                        WebView(ctx).apply {
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(true)
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    val temp = WebView(ctx)
                                    temp.webViewClient = object : WebViewClient() {
                                        override fun shouldOverrideUrlLoading(v: WebView?, req: WebResourceRequest?): Boolean {
                                            val u = req?.url?.toString() ?: return false
                                            if (!handleUrlIfAuthComplete(u)) {
                                                view?.loadUrl(u)
                                            }
                                            return true
                                        }
                                    }
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    transport.webView = temp
                                    resultMsg.sendToTarget()
                                    return true
                                }
                            }
                            webViewClient = object : WebViewClient() {
                                override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                    if (url != null) handleUrlIfAuthComplete(url)
                                }

                                override fun shouldOverrideUrlLoading(
                                    view: WebView?,
                                    request: WebResourceRequest?
                                ): Boolean {
                                    val url = request?.url?.toString() ?: return false
                                    return handleUrlIfAuthComplete(url)
                                }
                            }
                            loadUrl(authUrl)
                        }
                    },
                    modifier = Modifier.fillMaxSize()
                )

                IconButton(
                    onClick = { showPhoneAuthWebView = false },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                        .clip(CircleShape)
                        .background(VirgoSurfaceElevated)
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close", tint = VirgoText)
                }
            }
        }
    }
}
