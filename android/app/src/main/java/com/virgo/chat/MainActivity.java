package com.virgo.chat;

import android.Manifest;
import android.app.DownloadManager;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.MediaScannerConnection;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.content.ContentValues;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import android.webkit.MimeTypeMap;
import android.webkit.URLUtil;
import android.util.Base64;
import android.util.Log;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import android.content.SharedPreferences;
import android.media.AudioManager;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.FileProvider;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;

public class MainActivity extends BridgeActivity {
    private static final String TAG = "VirgoNative";
    private static final String CHANNEL_ID = "virgo_chat_messages";
    private static final int PERMISSION_REQ_CODE = 101;
    private static final int FILE_CHOOSER_REQ_CODE = 2001;
    private static final int CAMERA_PERMISSION_REQ_CODE = 2002;
    public static volatile boolean isAppInForeground = false;
    public static volatile String currentOpenChat = "";

    private ValueCallback<Uri[]> mFilePathCallback;
    private Uri mCameraPhotoUri;
    private boolean isWebChromeClientAttached = false;
    private Ringtone mCurrentRingtone = null;
    private PermissionRequest mPendingPermissionRequest = null;
    private volatile String pendingCallUser = "";
    private volatile String pendingCallType = "audio";
    private volatile String pendingCallId = "";

    // Proximity Sensor & Audio Management for Voice Calls (WhatsApp style)
    private SensorManager mSensorManager = null;
    private Sensor mProximitySensor = null;
    private SensorEventListener mProximityListener = null;
    private PowerManager.WakeLock mProximityWakeLock = null;
    private AudioManager mAudioManager = null;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
        } else {
            getWindow().addFlags(
                android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED
                | android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON
            );
        }
        createNotificationChannel();
        setupWebViewAndBridge();
        requestAppPermissions();
        startVirgoBackgroundService();
        syncUserIdFromWebView();
        handleIncomingIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIncomingIntent(intent);
    }

    private void handleIncomingIntent(Intent intent) {
        if (intent == null) return;
        try {
            String openUser = intent.getStringExtra("open_chat_user");
            if (openUser == null || openUser.trim().isEmpty()) {
                openUser = intent.getStringExtra("caller");
            }
            boolean isIncomingCall = intent.getBooleanExtra("incoming_call", false)
                || "incoming_call".equals(intent.getStringExtra("action"))
                || intent.hasExtra("callId");
            String callType = intent.getStringExtra("call_type");
            if (callType == null || callType.trim().isEmpty()) {
                callType = "audio";
            }
            String callId = intent.getStringExtra("callId");
            int notifId = intent.getIntExtra("notif_id", -1);
            String notifTag = intent.getStringExtra("notif_tag");
            // Consume intent extras so onResume never re-triggers the same incoming call/chat intent
            setIntent(new Intent(this, MainActivity.class));
            if (notifId != -1) {
                NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    if (notifTag != null) nm.cancel(notifTag, notifId);
                    nm.cancel(notifId);
                }
            }
            if (isIncomingCall && openUser != null && !openUser.trim().isEmpty()) {
                NotificationHelper.cancelCallNotification(this);
                pendingCallUser = openUser.trim();
                pendingCallType = (callType != null && callType.equals("video")) ? "video" : "audio";
                pendingCallId = (callId != null) ? callId : "";
                if (bridge != null && bridge.getWebView() != null) {
                    String safeUser = openUser.replace("'", "\\'");
                    String safeType = pendingCallType;
                    String safeCallId = pendingCallId.replace("'", "\\'");
                    String js = "if (typeof handleNativeCallNotificationTap === 'function') { if (window.AndroidNative && window.AndroidNative.consumePendingCall) window.AndroidNative.consumePendingCall(); handleNativeCallNotificationTap('" + safeUser + "', '" + safeType + "', '" + safeCallId + "'); }";
                    bridge.getWebView().evaluateJavascript(js, null);
                }
            } else if (openUser != null && !openUser.trim().isEmpty()) {
                currentOpenChat = openUser.trim().toLowerCase();
                NotificationHelper.cancelNotificationsForSender(this, currentOpenChat);
                if (bridge != null && bridge.getWebView() != null) {
                    String safeUser = openUser.replace("'", "\\'");
                    bridge.getWebView().evaluateJavascript("if (typeof selectContact === 'function') selectContact('" + safeUser + "');", null);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error in handleIncomingIntent: " + e.getMessage());
        }
    }

    @Override
    public void onStart() {
        super.onStart();
        setupWebViewAndBridge();
        startVirgoBackgroundService();
        syncUserIdFromWebView();
    }

    @Override
    public void onResume() {
        super.onResume();
        isAppInForeground = true;
        VirgoForegroundService.isActivityInForeground = true;
        NotificationHelper.cancelCallNotification(this);
        if (currentOpenChat != null && !currentOpenChat.trim().isEmpty()) {
            NotificationHelper.cancelNotificationsForSender(this, currentOpenChat);
        }
        handleIncomingIntent(getIntent());
        setupWebViewAndBridge();
        requestAppPermissions();
        startVirgoBackgroundService();
        syncUserIdFromWebView();
        sendNativePresenceOnline();
        try {
            if (this.bridge != null && this.bridge.getWebView() != null) {
                this.bridge.getWebView().resumeTimers();
                this.bridge.getWebView().evaluateJavascript("if (window.onVirgoResume) window.onVirgoResume();", null);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onPause() {
        super.onPause();
        isAppInForeground = false;
        VirgoForegroundService.isActivityInForeground = false;
        sendNativePresenceOffline();
        try {
            android.webkit.CookieManager.getInstance().flush();
        } catch (Exception ignored) {}
        try {
            if (this.bridge != null && this.bridge.getWebView() != null) {
                this.bridge.getWebView().resumeTimers();
                this.bridge.getWebView().evaluateJavascript("if (window.onVirgoPause) window.onVirgoPause();", null);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onStop() {
        super.onStop();
        sendNativePresenceOffline();
        try {
            if (this.bridge != null && this.bridge.getWebView() != null) {
                this.bridge.getWebView().evaluateJavascript("if (window.onVirgoPause) window.onVirgoPause();", null);
            }
        } catch (Exception ignored) {}
    }

    private void sendNativePresenceOffline() {
        try {
            SharedPreferences prefs = getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE);
            String activeUserId = prefs.getString("active_user_id", "");
            if (activeUserId == null || activeUserId.trim().isEmpty()) {
                return;
            }
            final String uid = activeUserId.trim();
            new Thread(() -> {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("https://virgo-chat.onrender.com/api/presence/offline?userId=" + URLEncoder.encode(uid, "UTF-8") + "&t=" + System.currentTimeMillis());
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(2500);
                    conn.setReadTimeout(2500);
                    conn.setDoOutput(true);
                    conn.getOutputStream().close();
                    int code = conn.getResponseCode();
                    Log.d(TAG, "⚡ Sent native presence offline for " + uid + " -> " + code);
                } catch (Exception e) {
                    Log.e(TAG, "Failed sending native presence offline: " + e.getMessage());
                } finally {
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Exception ignored) {}
                    }
                }
            }, "VirgoOfflineNotifier").start();
        } catch (Exception ignored) {}
    }

    private void sendNativePresenceOnline() {
        try {
            SharedPreferences prefs = getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE);
            String activeUserId = prefs.getString("active_user_id", "");
            if (activeUserId == null || activeUserId.trim().isEmpty()) {
                return;
            }
            final String uid = activeUserId.trim();
            new Thread(() -> {
                HttpURLConnection conn = null;
                try {
                    URL url = new URL("https://virgo-chat.onrender.com/api/presence/online?userId=" + URLEncoder.encode(uid, "UTF-8") + "&t=" + System.currentTimeMillis());
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("POST");
                    conn.setConnectTimeout(2500);
                    conn.setReadTimeout(2500);
                    conn.setDoOutput(true);
                    conn.getOutputStream().close();
                    int code = conn.getResponseCode();
                    Log.d(TAG, "⚡ Sent native presence online for " + uid + " -> " + code);
                } catch (Exception e) {
                    Log.e(TAG, "Failed sending native presence online: " + e.getMessage());
                } finally {
                    if (conn != null) {
                        try { conn.disconnect(); } catch (Exception ignored) {}
                    }
                }
            }, "VirgoOnlineNotifier").start();
        } catch (Exception ignored) {}
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        disableProximityAndAudioRouting();
        NotificationHelper.cancelCallNotification(this);
        try {
            if (mCurrentRingtone != null && mCurrentRingtone.isPlaying()) {
                mCurrentRingtone.stop();
            }
            mCurrentRingtone = null;
        } catch (Exception ignored) {}
    }

    private void enableProximityAndAudioRouting(boolean isVideoCall) {
        try {
            if (mAudioManager == null) {
                mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
            }
            if (mAudioManager != null) {
                mAudioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
                // Video call -> speakerphone on; Audio call -> earpiece speaker by default (WhatsApp behavior)
                mAudioManager.setSpeakerphoneOn(isVideoCall);
            }

            // Proximity sensor: turn screen off when phone held to ear during voice calls
            if (!isVideoCall) {
                if (mSensorManager == null) {
                    mSensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);
                }
                if (mProximityWakeLock == null) {
                    PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                    int proximityWakeLockFlag = 32; // PowerManager.PROXIMITY_SCREEN_OFF_WAKE_LOCK
                    try {
                        proximityWakeLockFlag = PowerManager.class.getField("PROXIMITY_SCREEN_OFF_WAKE_LOCK").getInt(null);
                    } catch (Throwable ignored) {}

                    if (pm != null && pm.isWakeLockLevelSupported(proximityWakeLockFlag)) {
                        mProximityWakeLock = pm.newWakeLock(proximityWakeLockFlag, "Virgo:InCallProximity");
                    }
                }
                if (mProximityWakeLock != null && !mProximityWakeLock.isHeld()) {
                    mProximityWakeLock.acquire();
                    Log.d(TAG, "In-call proximity wake lock acquired (screen turns off at ear)");
                }

                // In addition, attach proximity sensor to toggle speaker vs earpiece dynamically
                if (mSensorManager != null && mProximitySensor == null) {
                    mProximitySensor = mSensorManager.getDefaultSensor(Sensor.TYPE_PROXIMITY);
                }
                if (mSensorManager != null && mProximitySensor != null && mProximityListener == null) {
                    mProximityListener = new SensorEventListener() {
                        @Override
                        public void onSensorChanged(SensorEvent event) {
                            if (event.values != null && event.values.length > 0) {
                                float distance = event.values[0];
                                boolean isNear = distance < mProximitySensor.getMaximumRange() && distance < 5.0f;
                                if (mAudioManager != null && mAudioManager.getMode() == AudioManager.MODE_IN_COMMUNICATION) {
                                    // When near ear, enforce earpiece (speakerphone off)
                                    mAudioManager.setSpeakerphoneOn(!isNear);
                                }
                            }
                        }

                        @Override
                        public void onAccuracyChanged(Sensor sensor, int accuracy) {}
                    };
                    mSensorManager.registerListener(mProximityListener, mProximitySensor, SensorManager.SENSOR_DELAY_NORMAL);
                }
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error enabling proximity & audio routing: " + t.getMessage());
        }
    }

    private void disableProximityAndAudioRouting() {
        try {
            if (mProximityWakeLock != null && mProximityWakeLock.isHeld()) {
                mProximityWakeLock.release();
                mProximityWakeLock = null;
                Log.d(TAG, "In-call proximity wake lock released");
            }
            if (mSensorManager != null && mProximityListener != null) {
                mSensorManager.unregisterListener(mProximityListener);
                mProximityListener = null;
            }
            if (mAudioManager != null) {
                mAudioManager.setSpeakerphoneOn(false);
                mAudioManager.setMode(AudioManager.MODE_NORMAL);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error disabling proximity & audio routing: " + t.getMessage());
        }
    }

    private void syncUserIdFromWebView() {
        runOnUiThread(() -> {
            try {
                if (this.bridge != null && this.bridge.getWebView() != null) {
                    this.bridge.getWebView().evaluateJavascript(
                        "(function() { try { return localStorage.getItem('virgo_auth_user') || window.myId || ''; } catch(e){ return ''; } })();",
                        value -> {
                            if (value != null && !value.equals("null") && !value.equals("\"\"")) {
                                String clean = value.replace("\"", "").trim().toLowerCase();
                                if (!clean.isEmpty()) {
                                    getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                        .edit()
                                        .putString("active_user_id", clean)
                                        .apply();
                                    Log.d(TAG, "Successfully synced user ID from WebView: " + clean);
                                    startVirgoBackgroundService();
                                }
                            }
                        }
                    );
                }
            } catch (Exception ignored) {}
        });
    }

    private void startVirgoBackgroundService() {
        try {
            Intent serviceIntent = new Intent(this, VirgoForegroundService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
            Log.d(TAG, "VirgoForegroundService started");
        } catch (Exception e) {
            Log.e(TAG, "Failed starting VirgoForegroundService: " + e.getMessage());
        }
    }

    private Intent createCameraIntent() {
        try {
            Intent takePictureIntent = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
            File photoFile = null;
            try {
                File storageDir = getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                if (storageDir == null) {
                    storageDir = getCacheDir();
                }
                if (!storageDir.exists()) {
                    storageDir.mkdirs();
                }
                photoFile = File.createTempFile("VIRGO_CAM_" + System.currentTimeMillis() + "_", ".jpg", storageDir);
            } catch (Exception e) {
                Log.e(TAG, "Failed creating photo file in external dir: " + e.getMessage());
                try {
                    photoFile = File.createTempFile("VIRGO_CAM_" + System.currentTimeMillis() + "_", ".jpg", getCacheDir());
                } catch (Exception ex) {
                    Log.e(TAG, "Failed creating photo file in cache dir: " + ex.getMessage());
                }
            }

            if (photoFile != null) {
                mCameraPhotoUri = FileProvider.getUriForFile(
                    this,
                    getPackageName() + ".fileprovider",
                    photoFile
                );
                takePictureIntent.putExtra(MediaStore.EXTRA_OUTPUT, mCameraPhotoUri);
                takePictureIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                return takePictureIntent;
            }
        } catch (Exception e) {
            Log.e(TAG, "Failed creating camera intent: " + e.getMessage(), e);
        }
        return null;
    }

    @Override
    public void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == FILE_CHOOSER_REQ_CODE) {
            if (mFilePathCallback != null) {
                Uri[] results = null;
                if (resultCode == RESULT_OK) {
                    if (data != null && data.getData() != null) {
                        results = new Uri[]{ data.getData() };
                    } else if (data != null && data.getClipData() != null) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (mCameraPhotoUri != null) {
                        results = new Uri[]{ mCameraPhotoUri };
                    }
                }
                mFilePathCallback.onReceiveValue(results);
                mFilePathCallback = null;
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    private void setupWebViewAndBridge() {
        runOnUiThread(() -> {
            try {
                if (this.bridge != null && this.bridge.getWebView() != null) {
                    WebView webView = this.bridge.getWebView();
                    WebSettings settings = webView.getSettings();
                    settings.setJavaScriptEnabled(true);
                    settings.setDomStorageEnabled(true);
                    settings.setDatabaseEnabled(true);
                    settings.setMediaPlaybackRequiresUserGesture(false);
                    settings.setJavaScriptCanOpenWindowsAutomatically(true);
                    settings.setSupportMultipleWindows(true);
                    settings.setAllowFileAccess(true);
                    settings.setAllowContentAccess(true);
                    settings.setCacheMode(WebSettings.LOAD_DEFAULT);

                    android.content.SharedPreferences sp = getSharedPreferences("virgo_prefs", MODE_PRIVATE);
                    String lastVer = sp.getString("last_apk_version", "");
                    String currentVer = "v2.15.0";
                    if (!currentVer.equals(lastVer)) {
                        webView.clearCache(true);
                        sp.edit().putString("last_apk_version", currentVer).apply();
                    }

                    webView.setDownloadListener((url, userAgent, contentDisposition, mimetype, contentLength) -> {
                        try {
                            String fileName = URLUtil.guessFileName(url, contentDisposition, mimetype);
                            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(url));
                            request.setMimeType(mimetype);
                            request.addRequestHeader("User-Agent", userAgent);
                            request.setTitle(fileName);
                            request.setDescription("Downloading file...");
                            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                            request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName);
                            DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                            if (dm != null) {
                                dm.enqueue(request);
                                Toast.makeText(getApplicationContext(), "Downloading: " + fileName, Toast.LENGTH_SHORT).show();
                            }
                        } catch (Exception e) {
                            Log.e(TAG, "WebView DownloadListener fallback: " + e.getMessage());
                            try {
                                Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(i);
                            } catch (Exception ignored) {}
                        }
                    });

                    String ua = settings.getUserAgentString();
                    if (ua != null && ua.contains("; wv")) {
                        settings.setUserAgentString(ua.replace("; wv", ""));
                    }

                    if (!isWebChromeClientAttached) {
                        webView.setWebChromeClient(new BridgeWebChromeClient(this.bridge) {
                            @Override
                            public void onPermissionRequest(final PermissionRequest request) {
                                runOnUiThread(() -> {
                                    try {
                                        Log.d(TAG, "WebView requested WebRTC permissions: " + java.util.Arrays.toString(request.getResources()));
                                        List<String> needed = new ArrayList<>();
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                                                needed.add(Manifest.permission.RECORD_AUDIO);
                                            }
                                            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                                needed.add(Manifest.permission.CAMERA);
                                            }
                                        }
                                        if (!needed.isEmpty() && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                            mPendingPermissionRequest = request;
                                            requestPermissions(needed.toArray(new String[0]), CAMERA_PERMISSION_REQ_CODE);
                                        } else {
                                            request.grant(request.getResources());
                                        }
                                    } catch (Exception e) {
                                        Log.e(TAG, "Error in onPermissionRequest grant: " + e.getMessage());
                                        try {
                                            super.onPermissionRequest(request);
                                        } catch (Exception ignored) {}
                                    }
                                });
                            }

                            @Override
                            public boolean onShowFileChooser(WebView webView, ValueCallback<Uri[]> filePathCallback, FileChooserParams fileChooserParams) {
                                Log.d(TAG, "onShowFileChooser triggered. Capture: " + (fileChooserParams != null ? fileChooserParams.isCaptureEnabled() : false));
                                if (mFilePathCallback != null) {
                                    mFilePathCallback.onReceiveValue(null);
                                    mFilePathCallback = null;
                                }
                                mFilePathCallback = filePathCallback;

                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                                        requestPermissions(new String[]{Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO}, CAMERA_PERMISSION_REQ_CODE);
                                    }
                                }

                                Intent takePictureIntent = createCameraIntent();
                                boolean isCapture = fileChooserParams != null && fileChooserParams.isCaptureEnabled();

                                if (isCapture && takePictureIntent != null) {
                                    try {
                                        startActivityForResult(takePictureIntent, FILE_CHOOSER_REQ_CODE);
                                        return true;
                                    } catch (Exception e) {
                                        Log.e(TAG, "Direct camera launch failed, falling back to chooser: " + e.getMessage());
                                    }
                                }

                                Intent contentSelectionIntent = null;
                                if (fileChooserParams != null) {
                                    try {
                                        contentSelectionIntent = fileChooserParams.createIntent();
                                    } catch (Exception ignored) {}
                                }
                                if (contentSelectionIntent == null) {
                                    contentSelectionIntent = new Intent(Intent.ACTION_GET_CONTENT);
                                    contentSelectionIntent.addCategory(Intent.CATEGORY_OPENABLE);
                                    contentSelectionIntent.setType("*/*");
                                }

                                Intent chooserIntent = new Intent(Intent.ACTION_CHOOSER);
                                chooserIntent.putExtra(Intent.EXTRA_INTENT, contentSelectionIntent);
                                chooserIntent.putExtra(Intent.EXTRA_TITLE, "Select Photo or Open Camera");

                                if (takePictureIntent != null) {
                                    chooserIntent.putExtra(Intent.EXTRA_INITIAL_INTENTS, new Intent[]{takePictureIntent});
                                }

                                try {
                                    startActivityForResult(chooserIntent, FILE_CHOOSER_REQ_CODE);
                                    return true;
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed launching chooser: " + e.getMessage(), e);
                                    if (mFilePathCallback != null) {
                                        mFilePathCallback.onReceiveValue(null);
                                        mFilePathCallback = null;
                                    }
                                    return false;
                                }
                            }
                        });
                        isWebChromeClientAttached = true;
                        Log.d(TAG, "Virgo WebChromeClient successfully attached to WebView");
                    }

                    webView.addJavascriptInterface(new Object() {
                        @JavascriptInterface
                        public void showNotification(String title, String message, String msgId) {
                            Log.d(TAG, "showNotification requested from JS: " + title + " - " + message + " (id=" + msgId + ")");
                            NotificationHelper.postMessageNotification(MainActivity.this, msgId, title, message);
                        }

                        @JavascriptInterface
                        public void showNotification(String title, String message) {
                            showNotification(title, message, null);
                        }

                        @JavascriptInterface
                        public void requestPermission() {
                            runOnUiThread(() -> requestAppPermissions());
                        }

                        @JavascriptInterface
                        public boolean areNotificationsEnabled() {
                            NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
                            if (nm == null) return false;
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                                return nm.areNotificationsEnabled();
                            }
                            return true;
                        }

                        @JavascriptInterface
                        public void setUserId(String userId) {
                            if (userId != null && !userId.trim().isEmpty()) {
                                getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                    .edit()
                                    .putString("active_user_id", userId.trim().toLowerCase())
                                    .apply();
                                Log.d(TAG, "Saved active_user_id for background service: " + userId);
                                startVirgoBackgroundService();
                            }
                        }

                        @JavascriptInterface
                        public String getUserId() {
                            try {
                                String u = getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                    .getString("active_user_id", "");
                                return u != null ? u : "";
                            } catch (Exception e) {
                                return "";
                            }
                        }

                        @JavascriptInterface
                        public void clearUserId() {
                            try {
                                getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                    .edit()
                                    .remove("active_user_id")
                                    .apply();
                                Log.d(TAG, "Cleared active_user_id from native preferences");
                            } catch (Exception ignored) {}
                        }

                        @JavascriptInterface
                        public void markOffline() {
                            sendNativePresenceOffline();
                        }

                        @JavascriptInterface
                        public void markOnline() {
                            sendNativePresenceOnline();
                        }

                        @JavascriptInterface
                        public void setActiveChat(String peerId) {
                            currentOpenChat = peerId != null ? peerId.trim().toLowerCase() : "";
                            Log.d(TAG, "Current active chat updated: " + currentOpenChat);
                            if (!currentOpenChat.isEmpty()) {
                                NotificationHelper.cancelNotificationsForSender(MainActivity.this, currentOpenChat);
                            }
                        }

                        @JavascriptInterface
                        public void clearNotificationsForContact(String peerId) {
                            if (peerId != null && !peerId.trim().isEmpty()) {
                                NotificationHelper.cancelNotificationsForSender(MainActivity.this, peerId.trim());
                            }
                        }

                        @JavascriptInterface
                        public void clearNotification(String msgId) {
                            if (msgId != null && !msgId.trim().isEmpty()) {
                                NotificationHelper.cancelNotificationById(MainActivity.this, msgId.trim());
                            }
                        }

                        @JavascriptInterface
                        public void clearAllNotifications() {
                            NotificationHelper.cancelAllMessageNotifications(MainActivity.this);
                        }

                        @JavascriptInterface
                        public String getApkVersion() {
                            return "v2.15.0";
                        }

                        @JavascriptInterface
                        public void cancelCallRingtone() {
                            NotificationHelper.cancelCallNotification(MainActivity.this);
                            stopRingtone();
                        }

                        @JavascriptInterface
                        public void setCallActive(boolean active) {
                            setCallActive(active, "audio");
                        }

                        @JavascriptInterface
                        public void setCallActive(boolean active, String callType) {
                            VirgoForegroundService.isCallActive = active;
                            if (active) {
                                NotificationHelper.cancelCallNotification(MainActivity.this);
                                stopRingtone();
                                runOnUiThread(() -> enableProximityAndAudioRouting("video".equalsIgnoreCase(callType)));
                            } else {
                                runOnUiThread(() -> disableProximityAndAudioRouting());
                            }
                        }

                        @JavascriptInterface
                        public String consumePendingCall() {
                            if (pendingCallUser == null || pendingCallUser.isEmpty()) return "";
                            try {
                                org.json.JSONObject obj = new org.json.JSONObject();
                                obj.put("callerId", pendingCallUser);
                                obj.put("callType", pendingCallType);
                                obj.put("callId", pendingCallId);
                                pendingCallUser = "";
                                pendingCallType = "audio";
                                pendingCallId = "";
                                return obj.toString();
                            } catch (Exception e) {
                                pendingCallUser = "";
                                return "";
                            }
                        }

                        @JavascriptInterface
                        public boolean isForeground() {
                            return isAppInForeground;
                        }

                        @JavascriptInterface
                        public boolean toggleSpeakerphone() {
                            try {
                                if (mAudioManager == null) {
                                    mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                }
                                if (mAudioManager != null) {
                                    boolean newState = !mAudioManager.isSpeakerphoneOn();
                                    mAudioManager.setSpeakerphoneOn(newState);
                                    Log.d(TAG, "Speakerphone toggled -> " + newState);
                                    return newState;
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "toggleSpeakerphone error: " + e.getMessage());
                            }
                            return false;
                        }

                        @JavascriptInterface
                        public boolean isSpeakerphoneOn() {
                            try {
                                if (mAudioManager == null) {
                                    mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                }
                                return mAudioManager != null && mAudioManager.isSpeakerphoneOn();
                            } catch (Exception e) {
                                return false;
                            }
                        }

                        @JavascriptInterface
                        public void setSpeakerphone(boolean on) {
                            try {
                                if (mAudioManager == null) {
                                    mAudioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
                                }
                                if (mAudioManager != null) {
                                    mAudioManager.setSpeakerphoneOn(on);
                                }
                            } catch (Exception ignored) {}
                        }

                        @JavascriptInterface
                        public boolean hasCameraHardware() {
                            return getPackageManager().hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY);
                        }

                        @JavascriptInterface
                        public void reloadWithCleanCache() {
                            runOnUiThread(() -> {
                                try {
                                    if (bridge != null && bridge.getWebView() != null) {
                                        bridge.getWebView().clearCache(true);
                                        bridge.getWebView().reload();
                                    }
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed reloadWithCleanCache: " + e.getMessage());
                                }
                            });
                        }

                        @JavascriptInterface
                        public void downloadAndInstallUpdate(String url) {
                            runOnUiThread(() -> {
                                try {
                                    DownloadManager dm = (DownloadManager) getSystemService(Context.DOWNLOAD_SERVICE);
                                    File dlDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                                    if (dm != null && dlDir != null) {
                                        File apkFile = new File(dlDir, "virgo_update.apk");
                                        if (apkFile.exists()) apkFile.delete();

                                        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
                                        req.setTitle("Virgo Update");
                                        req.setDescription("Downloading latest Virgo APK...");
                                        req.setMimeType("application/vnd.android.package-archive");
                                        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
                                        req.setDestinationUri(Uri.fromFile(apkFile));

                                        final long downloadId = dm.enqueue(req);
                                        Toast.makeText(getApplicationContext(), "Downloading Virgo update...", Toast.LENGTH_LONG).show();

                                        BroadcastReceiver onComplete = new BroadcastReceiver() {
                                            @Override
                                            public void onReceive(Context ctx, Intent intent) {
                                                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                                                if (id != downloadId) return;
                                                try {
                                                    unregisterReceiver(this);
                                                } catch (Exception ignored) {}
                                                try {
                                                    if (apkFile.exists() && apkFile.length() > 100000) {
                                                        Uri contentUri = FileProvider.getUriForFile(ctx, ctx.getPackageName() + ".fileprovider", apkFile);
                                                        Intent install = new Intent(Intent.ACTION_VIEW);
                                                        install.setDataAndType(contentUri, "application/vnd.android.package-archive");
                                                        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                                                        startActivity(install);
                                                    } else {
                                                        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                                        browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                                        startActivity(browserIntent);
                                                    }
                                                } catch (Exception ex) {
                                                    Log.e(TAG, "Failed launching APK installer: " + ex.getMessage(), ex);
                                                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                                    browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                                    startActivity(browserIntent);
                                                }
                                            }
                                        };
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                            registerReceiver(onComplete, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED);
                                        } else {
                                            registerReceiver(onComplete, new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE));
                                        }
                                        return;
                                    }
                                    Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                    browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    startActivity(browserIntent);
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed downloading/opening update url: " + e.getMessage());
                                    try {
                                        Intent browserIntent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                                        browserIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                        startActivity(browserIntent);
                                    } catch (Exception ignored) {}
                                }
                            });
                        }

                        @JavascriptInterface
                        public void vibrate(long ms) {
                            try {
                                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                                if (v != null && v.hasVibrator()) {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        v.vibrate(VibrationEffect.createOneShot(ms > 0 ? ms : 250, VibrationEffect.DEFAULT_AMPLITUDE));
                                    } else {
                                        v.vibrate(ms > 0 ? ms : 250);
                                    }
                                }
                            } catch (Exception ignored) {}
                        }

                        @JavascriptInterface
                        public void playChime() {
                            try {
                                Uri sound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                                Ringtone r = RingtoneManager.getRingtone(getApplicationContext(), sound);
                                if (r != null) r.play();
                            } catch (Exception ignored) {}
                        }

                        @JavascriptInterface
                        public void startRingtone() {
                            // Play repeating vibration pattern for incoming call ringing.
                            // We use vibration only (no TYPE_RINGTONE which causes OEM continuous-vibration bugs).
                            if (VirgoForegroundService.isCallActive) return;
                            try {
                                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                                if (v != null && v.hasVibrator()) {
                                    v.cancel();
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                        // pattern: wait 0ms, vibrate 500ms, pause 800ms — repeat index 0
                                        v.vibrate(VibrationEffect.createWaveform(new long[]{0, 500, 800}, 0));
                                    } else {
                                        v.vibrate(new long[]{0, 500, 800}, 0);
                                    }
                                }
                            } catch (Exception ignored) {}
                        }

                        @JavascriptInterface
                        public void stopRingtone() {
                            NotificationHelper.cancelCallNotification(MainActivity.this);
                            try {
                                Vibrator v = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
                                if (v != null) v.cancel();
                            } catch (Exception ignored) {}
                            runOnUiThread(() -> {
                                try {
                                    if (mCurrentRingtone != null && mCurrentRingtone.isPlaying()) {
                                        mCurrentRingtone.stop();
                                    }
                                    mCurrentRingtone = null;
                                } catch (Exception ignored) {}
                            });
                        }

                        @JavascriptInterface
                        public void requestBatteryOptimization() {
                            runOnUiThread(() -> {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    try {
                                        PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
                                        if (pm != null && !pm.isIgnoringBatteryOptimizations(getPackageName())) {
                                            Intent intent = new Intent(android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS);
                                            intent.setData(Uri.parse("package:" + getPackageName()));
                                            startActivity(intent);
                                        }
                                    } catch (Exception ignored) {}
                                }
                            });
                        }

                        @JavascriptInterface
                        public void downloadUrlToDownloads(String fileUrl, String fileName, String mimeType) {
                            new Thread(() -> {
                                try {
                                    if (fileUrl == null || fileUrl.trim().isEmpty()) {
                                        throw new Exception("Empty URL");
                                    }
                                    runOnUiThread(() -> Toast.makeText(getApplicationContext(), "Downloading file...", Toast.LENGTH_SHORT).show());
                                    URL url = new URL(fileUrl);
                                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                                    conn.setConnectTimeout(15000);
                                    conn.setReadTimeout(30000);
                                    conn.setInstanceFollowRedirects(true);
                                    conn.connect();
                                    int code = conn.getResponseCode();
                                    if (code < 200 || code >= 300) {
                                        throw new Exception("HTTP " + code);
                                    }
                                    String serverMime = conn.getContentType();
                                    ByteArrayOutputStream baos = new ByteArrayOutputStream();
                                    try (InputStream is = conn.getInputStream()) {
                                        byte[] buf = new byte[16384];
                                        int len;
                                        while ((len = is.read(buf)) != -1) {
                                            baos.write(buf, 0, len);
                                        }
                                    }
                                    conn.disconnect();
                                    String effectiveMime = (mimeType != null && !mimeType.trim().isEmpty() && !mimeType.equals("application/octet-stream"))
                                        ? mimeType
                                        : (serverMime != null ? serverMime.split(";")[0].trim() : "application/octet-stream");
                                    saveBytesToDevice(baos.toByteArray(), fileName, effectiveMime);
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed downloading URL: " + e.getMessage(), e);
                                    final String errMsg = "Failed saving file: " + e.getMessage();
                                    runOnUiThread(() -> Toast.makeText(getApplicationContext(), errMsg, Toast.LENGTH_LONG).show());
                                }
                            }).start();
                        }

                        @JavascriptInterface
                        public void saveFileToDownloads(String fileName, String base64Data, String mimeType) {
                            new Thread(() -> {
                                try {
                                    if (base64Data == null || base64Data.trim().isEmpty()) {
                                        throw new Exception("Empty file data");
                                    }
                                    String cleanB64 = base64Data;
                                    int commaIdx = cleanB64.indexOf(',');
                                    if (commaIdx >= 0 && cleanB64.substring(0, commaIdx).contains("base64")) {
                                        cleanB64 = cleanB64.substring(commaIdx + 1);
                                    }
                                    byte[] bytes = Base64.decode(cleanB64, Base64.DEFAULT);
                                    saveBytesToDevice(bytes, fileName, mimeType);
                                } catch (Exception e) {
                                    Log.e(TAG, "Failed saving file to downloads: " + e.getMessage(), e);
                                    final String errMsg = "Failed saving file: " + e.getMessage();
                                    runOnUiThread(() -> Toast.makeText(getApplicationContext(), errMsg, Toast.LENGTH_LONG).show());
                                }
                            }).start();
                        }

                        private void saveBytesToDevice(byte[] bytes, String fileName, String mimeType) throws Exception {
                            String rawName = (fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : ("virgo_" + System.currentTimeMillis());
                            String safeName = rawName.replaceAll("[\\\\/:*?\"<>|\\s]+", "_");
                            String finalMime = (mimeType != null && !mimeType.trim().isEmpty() && !mimeType.equals("application/octet-stream"))
                                ? mimeType
                                : getMimeTypeFromFileName(safeName);
                            if (finalMime == null || finalMime.isEmpty()) {
                                finalMime = "application/octet-stream";
                            }
                            if (!safeName.contains(".")) {
                                String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(finalMime);
                                if (ext != null && !ext.isEmpty()) {
                                    safeName = safeName + "." + ext;
                                }
                            }

                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                        Uri itemUri = null;
                                        Uri collection;
                                        String relPath;
                                        if (finalMime.startsWith("image/")) {
                                            collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI;
                                            relPath = Environment.DIRECTORY_PICTURES + "/Virgo";
                                        } else if (finalMime.startsWith("video/")) {
                                            collection = MediaStore.Video.Media.EXTERNAL_CONTENT_URI;
                                            relPath = Environment.DIRECTORY_MOVIES + "/Virgo";
                                        } else {
                                            collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI;
                                            relPath = Environment.DIRECTORY_DOWNLOADS + "/Virgo";
                                        }

                                        String uniqueName = safeName;
                                        try {
                                            ContentValues values = new ContentValues();
                                            values.put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName);
                                            values.put(MediaStore.MediaColumns.MIME_TYPE, finalMime);
                                            values.put(MediaStore.MediaColumns.RELATIVE_PATH, relPath);
                                            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
                                            itemUri = getContentResolver().insert(collection, values);
                                            if (itemUri != null) {
                                                try (OutputStream os = getContentResolver().openOutputStream(itemUri)) {
                                                    if (os != null) {
                                                        os.write(bytes);
                                                        os.flush();
                                                    }
                                                }
                                                values.clear();
                                                values.put(MediaStore.MediaColumns.IS_PENDING, 0);
                                                getContentResolver().update(itemUri, values, null, null);
                                            }
                                        } catch (Exception primaryEx) {
                                            Log.w(TAG, "Primary MediaStore insert failed, retrying fallback: " + primaryEx.getMessage());
                                            itemUri = null;
                                        }

                                        if (itemUri == null) {
                                            // Fallback: MediaStore.Downloads with unique timestamped name & root Downloads
                                            uniqueName = System.currentTimeMillis() + "_" + safeName;
                                            ContentValues fbValues = new ContentValues();
                                            fbValues.put(MediaStore.MediaColumns.DISPLAY_NAME, uniqueName);
                                            fbValues.put(MediaStore.MediaColumns.MIME_TYPE, finalMime);
                                            fbValues.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);
                                            itemUri = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, fbValues);
                                            if (itemUri != null) {
                                                try (OutputStream os = getContentResolver().openOutputStream(itemUri)) {
                                                    if (os != null) {
                                                        os.write(bytes);
                                                        os.flush();
                                                    }
                                                }
                                            }
                                        }

                                        if (itemUri != null) {
                                            final String msg = "Saved: " + uniqueName;
                                            runOnUiThread(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
                                            Log.d(TAG, "File successfully saved via MediaStore: " + itemUri);
                                            return;
                                        }
                                    }

                                    // Legacy Android 9 and below (or ultimate fallback to app external Downloads dir)
                                    File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
                                    File virgoDir = new File(dir, "Virgo");
                                    if (!virgoDir.exists() && !virgoDir.mkdirs()) {
                                        virgoDir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
                                        if (virgoDir != null && !virgoDir.exists()) virgoDir.mkdirs();
                                    }
                                    if (virgoDir == null) {
                                        virgoDir = getFilesDir();
                                    }
                                    File destFile = new File(virgoDir, safeName);
                                    int count = 1;
                                    while (destFile.exists()) {
                                        String nameNoExt = safeName;
                                        String ext = "";
                                        int dotIdx = safeName.lastIndexOf('.');
                                        if (dotIdx > 0) {
                                            nameNoExt = safeName.substring(0, dotIdx);
                                            ext = safeName.substring(dotIdx);
                                        }
                                        destFile = new File(virgoDir, nameNoExt + "_" + count + ext);
                                        count++;
                                    }
                                    try (FileOutputStream fos = new FileOutputStream(destFile)) {
                                        fos.write(bytes);
                                        fos.flush();
                                    }
                                    MediaScannerConnection.scanFile(getApplicationContext(), new String[]{destFile.getAbsolutePath()}, new String[]{finalMime}, null);
                                    final String msg = "Saved: " + destFile.getName();
                                    runOnUiThread(() -> Toast.makeText(getApplicationContext(), msg, Toast.LENGTH_LONG).show());
                                    Log.d(TAG, "File saved to: " + destFile.getAbsolutePath());
                        }

                        @JavascriptInterface
                        public void openFileNative(String fileName, String base64Data, String mimeType) {
                            runOnUiThread(() -> {
                                try {
                                    byte[] bytes = Base64.decode(base64Data, Base64.DEFAULT);
                                    File sharedDir = new File(getCacheDir(), "shared_files");
                                    if (!sharedDir.exists()) sharedDir.mkdirs();
                                    String safeName = (fileName != null && !fileName.trim().isEmpty()) ? fileName.trim() : "virgo_file";
                                    File targetFile = new File(sharedDir, safeName);
                                    try (FileOutputStream fos = new FileOutputStream(targetFile)) {
                                        fos.write(bytes);
                                        fos.flush();
                                    }

                                    Uri uri = FileProvider.getUriForFile(getApplicationContext(), getPackageName() + ".fileprovider", targetFile);
                                    String finalMime = (mimeType != null && !mimeType.trim().isEmpty() && !mimeType.equals("application/octet-stream"))
                                        ? mimeType
                                        : getMimeTypeFromFileName(safeName);

                                    Intent intent = new Intent(Intent.ACTION_VIEW);
                                    intent.setDataAndType(uri, finalMime);
                                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                                    Intent chooser = Intent.createChooser(intent, "Open " + safeName);
                                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                    startActivity(chooser);
                                    Log.d(TAG, "Opened file via FileProvider intent: " + targetFile.getAbsolutePath() + " (" + finalMime + ")");
                                } catch (Exception e) {
                                    Log.e(TAG, "openFileNative error: " + e.getMessage(), e);
                                    Toast.makeText(getApplicationContext(), "Cannot open file: " + e.getMessage(), Toast.LENGTH_SHORT).show();
                                }
                            });
                        }

                        @JavascriptInterface
                        public void saveProfileNative(String profileJson) {
                            try {
                                getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                    .edit()
                                    .putString("native_saved_profile", profileJson)
                                    .apply();
                                Log.d(TAG, "Saved profile to native SharedPreferences successfully");
                            } catch (Exception e) {
                                Log.e(TAG, "saveProfileNative error: " + e.getMessage());
                            }
                        }

                        @JavascriptInterface
                        public String getProfileNative() {
                            try {
                                return getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE)
                                    .getString("native_saved_profile", "");
                            } catch (Exception e) {
                                Log.e(TAG, "getProfileNative error: " + e.getMessage());
                                return "";
                            }
                        }
                    }, "AndroidNative");
                    Log.d(TAG, "AndroidNative interface successfully attached to WebView");
                }
            } catch (Exception e) {
                Log.e(TAG, "Error in setupWebViewAndBridge: " + e.getMessage(), e);
            }
        });
    }

    private static String getMimeTypeFromFileName(String fileName) {
        if (fileName == null) return "*/*";
        String ext = MimeTypeMap.getFileExtensionFromUrl(fileName);
        if (ext == null || ext.isEmpty()) {
            int dot = fileName.lastIndexOf('.');
            if (dot >= 0) ext = fileName.substring(dot + 1).toLowerCase();
        }
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext != null ? ext.toLowerCase() : "");
        return (type != null && !type.trim().isEmpty()) ? type : "*/*";
    }

    private void requestAppPermissions() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            List<String> list = new ArrayList<>();
            if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.CAMERA);
            }
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                list.add(Manifest.permission.RECORD_AUDIO);
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    list.add(Manifest.permission.POST_NOTIFICATIONS);
                }
                if (checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) != PackageManager.PERMISSION_GRANTED) {
                    list.add(Manifest.permission.READ_MEDIA_IMAGES);
                }
                if (checkSelfPermission(Manifest.permission.READ_MEDIA_VIDEO) != PackageManager.PERMISSION_GRANTED) {
                    list.add(Manifest.permission.READ_MEDIA_VIDEO);
                }
                if (checkSelfPermission(Manifest.permission.READ_MEDIA_AUDIO) != PackageManager.PERMISSION_GRANTED) {
                    list.add(Manifest.permission.READ_MEDIA_AUDIO);
                }
            } else {
                if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
                    list.add(Manifest.permission.READ_EXTERNAL_STORAGE);
                }
            }
            if (!list.isEmpty()) {
                requestPermissions(list.toArray(new String[0]), PERMISSION_REQ_CODE);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PERMISSION_REQ_CODE || requestCode == CAMERA_PERMISSION_REQ_CODE) {
            Log.d(TAG, "Permission result received for request code: " + requestCode);
            createNotificationChannel();
            startVirgoBackgroundService();
            if (mPendingPermissionRequest != null) {
                try {
                    mPendingPermissionRequest.grant(mPendingPermissionRequest.getResources());
                } catch (Exception e) {
                    Log.e(TAG, "Failed granting pending permission request: " + e.getMessage());
                }
                mPendingPermissionRequest = null;
            }
        }
    }

    private void createNotificationChannel() {
        NotificationHelper.createNotificationChannel(this);
    }

    private void displayNativeNotification(String title, String message) {
        NotificationHelper.postMessageNotification(this, null, title, message);
    }
}
