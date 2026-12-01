package com.virgo.chat.ui.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.os.Message
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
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

private const val PHONE_EMAIL_CLIENT_ID = "11897989926807155147"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun LoginScreen(onLoginSuccess: (userId: String, token: String) -> Unit) {
    val scope = rememberCoroutineScope()
    var showPhoneAuthWebView by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var errorText by remember { mutableStateOf("") }

    fun completeWithJsonUrl(userJsonUrl: String) {
        showPhoneAuthWebView = false
        verifying = true
        scope.launch {
            val res = VirgoApiClient.loginWithPhoneEmailJson(userJsonUrl)
            verifying = false
            if (res.ok && res.userId.isNotBlank()) {
                onLoginSuccess(res.userId, res.token)
            } else {
                errorText = res.error.ifBlank { "Phone verification failed" }
            }
        }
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
        val wrapperHtml = """
            <!DOCTYPE html>
            <html>
            <head>
              <meta name="viewport" content="width=device-width, initial-scale=1.0">
              <style>
                body { margin:0; background:#070A12; color:#F1F5F9; font-family:sans-serif;
                       display:flex; flex-direction:column; align-items:center; justify-content:center; height:100vh; }
                .hint { margin-bottom:20px; font-size:15px; color:#94A3B8; text-align:center; padding:0 24px; }
              </style>
            </head>
            <body>
              <div class="hint">Tap below to verify your mobile number</div>
              <div class="pe_signin_button" data-client-id="$PHONE_EMAIL_CLIENT_ID"></div>
              <script src="https://www.phone.email/sign_in_button_v1.js" async></script>
              <script>
                function phoneEmailListener(userObj) {
                  if (userObj && userObj.user_json_url && window.VirgoPhoneAuth) {
                    window.VirgoPhoneAuth.onVerified(userObj.user_json_url);
                  }
                }
                window.addEventListener('message', function(e) {
                  if (e && e.data && e.data.flag_phone == "1" && e.data.user_json_url && window.VirgoPhoneAuth) {
                    window.VirgoPhoneAuth.onVerified(e.data.user_json_url);
                  }
                });
              </script>
            </body>
            </html>
        """.trimIndent()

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
                        val container = FrameLayout(ctx).apply {
                            layoutParams = ViewGroup.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.MATCH_PARENT
                            )
                        }
                        val mainWebView = WebView(ctx).apply {
                            layoutParams = FrameLayout.LayoutParams(
                                FrameLayout.LayoutParams.MATCH_PARENT,
                                FrameLayout.LayoutParams.MATCH_PARENT
                            )
                            settings.javaScriptEnabled = true
                            settings.domStorageEnabled = true
                            settings.javaScriptCanOpenWindowsAutomatically = true
                            settings.setSupportMultipleWindows(true)
                            addJavascriptInterface(object {
                                @JavascriptInterface
                                fun onVerified(userJsonUrl: String) {
                                    post { completeWithJsonUrl(userJsonUrl) }
                                }
                            }, "VirgoPhoneAuth")
                            webViewClient = WebViewClient()
                            webChromeClient = object : WebChromeClient() {
                                override fun onCreateWindow(
                                    view: WebView?,
                                    isDialog: Boolean,
                                    isUserGesture: Boolean,
                                    resultMsg: Message?
                                ): Boolean {
                                    val popup = WebView(ctx).apply {
                                        layoutParams = FrameLayout.LayoutParams(
                                            FrameLayout.LayoutParams.MATCH_PARENT,
                                            FrameLayout.LayoutParams.MATCH_PARENT
                                        )
                                        settings.javaScriptEnabled = true
                                        settings.domStorageEnabled = true
                                        settings.javaScriptCanOpenWindowsAutomatically = true
                                        webViewClient = WebViewClient()
                                        webChromeClient = object : WebChromeClient() {
                                            override fun onCloseWindow(window: WebView?) {
                                                container.removeView(window)
                                            }
                                        }
                                    }
                                    container.addView(popup)
                                    val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                                    transport.webView = popup
                                    resultMsg.sendToTarget()
                                    return true
                                }
                            }
                            loadDataWithBaseURL(VirgoApiClient.BASE_URL, wrapperHtml, "text/html", "UTF-8", null)
                        }
                        container.addView(mainWebView)
                        container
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
