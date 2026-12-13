package com.virgo.chat;

import android.Manifest;
import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.database.Cursor;
import android.graphics.BitmapFactory;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.ContactsContract;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;
import androidx.core.content.ContextCompat;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

public class VirgoForegroundService extends Service {
    private static final String TAG = "VirgoService";
    private static final String SERVICE_CHANNEL_ID = "virgo_background_sync_v3";
    private static final String MSG_CHANNEL_ID = "virgo_chat_messages";
    private static final int SERVICE_NOTIFICATION_ID = 2001;

    public static volatile boolean isActivityInForeground = false;
    public static volatile boolean isCallActive = false;
    private static volatile boolean isPollingRunning = false;
    private static volatile boolean isStoppingForLogout = false;

    private PowerManager.WakeLock wakeLock;
    private WifiManager.WifiLock wifiLock;
    private Thread pollingThread;

    @Override
    public void onCreate() {
        super.onCreate();
        Log.d(TAG, "VirgoForegroundService onCreate");
        createServiceNotificationChannel();
        createMessageNotificationChannel();
        startForegroundServiceWithNotification();
        acquireLocks();
        startPollingLoop();
    }

    private void createServiceNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) {
                    try {
                        manager.deleteNotificationChannel("virgo_background_channel");
                        manager.deleteNotificationChannel("virgo_background_sync_v2");
                    } catch (Exception ignored) {}

                    CharSequence name = "Virgo Background Service";
                    String description = "Keeps Virgo connected for real-time messages and calls when closed";
                    int importance = NotificationManager.IMPORTANCE_LOW;
                    NotificationChannel channel = new NotificationChannel(SERVICE_CHANNEL_ID, name, importance);
                    channel.setDescription(description);
                    channel.setShowBadge(false);
                    channel.setSound(null, null);
                    channel.enableVibration(false);
                    channel.enableLights(false);

                    manager.createNotificationChannel(channel);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error creating service channel: " + e.getMessage());
            }
        }
    }

    private void createMessageNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                CharSequence name = "Virgo Messages";
                String description = "High-priority notifications for incoming Virgo chat messages";
                int importance = NotificationManager.IMPORTANCE_HIGH;
                NotificationChannel channel = new NotificationChannel(MSG_CHANNEL_ID, name, importance);
                channel.setDescription(description);
                channel.enableVibration(true);
                channel.setVibrationPattern(new long[]{0, 250, 150, 250});
                channel.enableLights(true);
                channel.setLightColor(0xFFF5C542); // Golden accent
                channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
                channel.setBypassDnd(true);

                AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .build();
                Uri defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                channel.setSound(defaultSound, audioAttributes);

                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) {
                    manager.createNotificationChannel(channel);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error creating msg channel: " + e.getMessage());
            }
        }
    }

    private void startForegroundServiceWithNotification() {
        try {
            Intent notificationIntent = new Intent(this, MainActivity.class);
            notificationIntent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent pendingIntent = PendingIntent.getActivity(
                this,
                0,
                notificationIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );

            NotificationCompat.Builder builder = new NotificationCompat.Builder(this, SERVICE_CHANNEL_ID)
                .setContentTitle("Virgo Messenger")
                .setContentText("Connected & listening for messages")
                .setSmallIcon(R.drawable.ic_stat_virgo)
                .setColor(0xFFF5C542)
                .setContentIntent(pendingIntent)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setShowWhen(false)
                .setOngoing(true);

            android.graphics.Bitmap logo = NotificationHelper.getVirgoLogoBitmap(this);
            if (logo != null) {
                builder.setLargeIcon(logo);
            }

            Notification notification = builder.build();

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(SERVICE_NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC);
            } else {
                startForeground(SERVICE_NOTIFICATION_ID, notification);
            }
            Log.d(TAG, "VirgoForegroundService running in foreground");
        } catch (Exception e) {
            Log.e(TAG, "Failed starting foreground service: " + e.getMessage(), e);
        }
    }

    private void acquireLocks() {
        try {
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (pm != null && (wakeLock == null || !wakeLock.isHeld())) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Virgo:ServiceWakeLock");
                wakeLock.acquire(24 * 60 * 60 * 1000L); // 24 hours
            }

            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null && (wifiLock == null || !wifiLock.isHeld())) {
                wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "Virgo:WifiLock");
                wifiLock.acquire();
            }
        } catch (Exception e) {
            Log.e(TAG, "Error acquiring locks: " + e.getMessage());
        }
    }

    private String getLoggedInUserId() {
        SharedPreferences nativePrefs = getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE);
        String userId = nativePrefs.getString("userId", "");
        if (userId != null && !userId.trim().isEmpty()) {
            return userId.trim();
        }
        SharedPreferences legacyPrefs = getSharedPreferences("virgo_prefs", Context.MODE_PRIVATE);
        String legacyId = legacyPrefs.getString("active_user_id", "");
        return legacyId != null ? legacyId.trim() : "";
    }

    private String resolveContactName(String senderId) {
        if (senderId == null || senderId.trim().isEmpty()) return "Virgo Contact";
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return senderId;
        }
        String digits = senderId.replaceAll("[^0-9]", "");
        if (digits.length() < 10) return senderId;
        String targetKey = digits.substring(digits.length() - 10);
        Cursor cursor = null;
        try {
            cursor = getContentResolver().query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                new String[]{
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                },
                null,
                null,
                null
            );
            if (cursor != null) {
                int nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME);
                int numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER);
                while (cursor.moveToNext()) {
                    String name = nameIdx >= 0 ? cursor.getString(nameIdx) : null;
                    String num = numIdx >= 0 ? cursor.getString(numIdx) : null;
                    if (name == null || name.trim().isEmpty() || num == null) continue;
                    String cDigits = num.replaceAll("[^0-9]", "");
                    if (cDigits.length() >= 10 && cDigits.substring(cDigits.length() - 10).equals(targetKey)) {
                        return name.trim();
                    }
                }
            }
        } catch (Exception ignored) {
        } finally {
            if (cursor != null) {
                try { cursor.close(); } catch (Exception ignored) {}
            }
        }
        return senderId;
    }

    private synchronized void startPollingLoop() {
        if (isPollingRunning && pollingThread != null && pollingThread.isAlive()) {
            return;
        }

        isPollingRunning = true;
        pollingThread = new Thread(() -> {
            Log.d(TAG, "🚀 Virgo Native Background Poller thread started");
            while (isPollingRunning) {
                HttpURLConnection conn = null;
                try {
                    String userId = getLoggedInUserId();
                    if (userId.isEmpty()) {
                        Thread.sleep(1500);
                        continue;
                    }

                    acquireLocks();

                    String targetUrl = com.virgo.chat.data.network.VirgoApiClient.INSTANCE.getBASE_URL() + "/api/notifications/poll?userId=" + URLEncoder.encode(userId, "UTF-8");
                    URL url = new URL(targetUrl);
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(30000); // 30s timeout matching 25s server hold
                    conn.setRequestProperty("User-Agent", "VirgoNativeClient/2.7.0");

                    int code = conn.getResponseCode();
                    if (code == 200) {
                        BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream()));
                        StringBuilder sb = new StringBuilder();
                        String line;
                        while ((line = reader.readLine()) != null) {
                            sb.append(line);
                        }
                        reader.close();

                        handlePollPayload(sb.toString());
                    } else {
                        Thread.sleep(2000);
                    }
                } catch (Exception e) {
                    try {
                        Thread.sleep(2000);
                    } catch (Exception ignored) {}
                } finally {
                    if (conn != null) {
                        try {
                            conn.disconnect();
                        } catch (Exception ignored) {}
                    }
                }
            }
            Log.d(TAG, "Virgo Native Background Poller thread ended");
        }, "VirgoNotificationPoller");
        pollingThread.start();
    }

    private boolean isSameUserId(String id1, String id2) {
        if (id1 == null || id2 == null) return false;
        String s1 = id1.trim().toLowerCase();
        String s2 = id2.trim().toLowerCase();
        if (s1.equals(s2)) return true;
        String u1 = s1.contains("@") ? s1.split("@")[0] : s1;
        String u2 = s2.contains("@") ? s2.split("@")[0] : s2;
        if (u1.equals(u2)) return true;
        String c1 = s1.replaceAll("[^0-9]", "");
        String c2 = s2.replaceAll("[^0-9]", "");
        if (c1.length() >= 10 && c2.length() >= 10) {
            return c1.substring(c1.length() - 10).equals(c2.substring(c2.length() - 10));
        }
        return false;
    }

    private static final java.util.Map<String, Long> seenCallIds = new java.util.concurrent.ConcurrentHashMap<>();

    private void handlePollPayload(String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) return;
        try {
            JSONObject root = new JSONObject(jsonStr);
            JSONArray msgs = root.optJSONArray("messages");
            if (msgs != null && msgs.length() > 0) {
                for (int i = 0; i < msgs.length(); i++) {
                    JSONObject m = msgs.getJSONObject(i);
                    String msgId = m.optString("id", "");
                    String realCallId = m.optString("callId", "");
                    if (realCallId == null || realCallId.isEmpty()) realCallId = msgId;
                    String from = m.optString("from", "Virgo Contact");
                    String displayFrom = resolveContactName(from);
                    String text = m.optString("text", "New message");
                    String type = m.optString("type", "chat");

                    Log.d(TAG, "📩 Native Poller received message [" + msgId + "] from " + from + ": " + text + " (type=" + type + ")");

                    if ("call_request".equals(type) || (text != null && text.contains("Call..."))) {
                        long now = System.currentTimeMillis();
                        String dedupKey = (realCallId != null && !realCallId.isEmpty()) ? realCallId : (from + "_" + type);
                        Long prev = seenCallIds.get(dedupKey);
                        if (prev != null && (now - prev) < 60000) {
                            Log.d(TAG, "Suppressed duplicate native call_request: " + dedupKey);
                            continue;
                        }
                        seenCallIds.put(dedupKey, now);
                        // High-priority urgent incoming call (only notify natively if app is not in foreground and not already on a call)
                        if (!isActivityInForeground && !isCallActive) {
                            NotificationHelper.postCallNotification(this, realCallId, displayFrom, text);
                        }
                    } else if ("call_ended".equals(type) || "call_rejected".equals(type) || "call_accepted".equals(type)) {
                        if (realCallId != null && !realCallId.isEmpty()) {
                            seenCallIds.put(realCallId, System.currentTimeMillis());
                        }
                        NotificationHelper.cancelCallNotification(this);
                    } else if (text != null && (text.contains("Missed Voice Call") || text.contains("Missed Video Call"))) {
                        // High-priority missed call notification
                        NotificationHelper.cancelCallNotification(this);
                        NotificationHelper.postMissedCallNotification(this, displayFrom, text);
                    } else {
                        // Background poller only posts OS notifications when the app is in the background!
                        // When the app is in foreground, WebSocket handles in-app presentation directly.
                        if (!isActivityInForeground) {
                            NotificationHelper.postMessageNotification(this, msgId, displayFrom, text);
                        }
                    }
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error handling poll payload: " + e.getMessage());
        }
    }

    public void postMessageNotification(String sender, String message) {
        if (!isActivityInForeground) {
            NotificationHelper.postMessageNotification(this, null, sender, message);
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        isStoppingForLogout = false;
        if (intent != null) {
            String action = intent.getAction();
            if ("ACTION_STOP_SERVICE".equals(action)) {
                isStoppingForLogout = true;
                isPollingRunning = false;
                stopForeground(true);
                stopSelf();
                return START_NOT_STICKY;
            }
            if ("ACTION_CANCEL_CALL_NOTIF".equals(action) || "ACTION_DECLINE_CALL".equals(action)) {
                NotificationHelper.cancelCallNotification(this);
                return START_STICKY;
            }
            String extraUserId = intent.getStringExtra("userId");
            if (extraUserId != null && !extraUserId.trim().isEmpty()) {
                SharedPreferences nativePrefs = getSharedPreferences("virgo_native_auth", Context.MODE_PRIVATE);
                if (nativePrefs.getString("userId", "").trim().isEmpty()) {
                    nativePrefs.edit().putString("userId", extraUserId.trim()).apply();
                }
            }
        }
        acquireLocks();
        startPollingLoop();
        return START_STICKY;
    }

    private void scheduleServiceRestart() {
        if (isStoppingForLogout || getLoggedInUserId().isEmpty()) {
            return;
        }
        try {
            Intent restartServiceIntent = new Intent(getApplicationContext(), VirgoForegroundService.class);
            restartServiceIntent.setPackage(getPackageName());
            int piFlags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                ? PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_ONE_SHOT;
            PendingIntent restartPendingIntent = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? PendingIntent.getForegroundService(getApplicationContext(), 1, restartServiceIntent, piFlags)
                : PendingIntent.getService(getApplicationContext(), 1, restartServiceIntent, piFlags);
            AlarmManager alarmService = (AlarmManager) getApplicationContext().getSystemService(Context.ALARM_SERVICE);
            if (alarmService != null) {
                long triggerAt = SystemClock.elapsedRealtime() + 1000;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    alarmService.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPendingIntent);
                } else {
                    alarmService.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, triggerAt, restartPendingIntent);
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Error scheduling service restart: " + e.getMessage());
        }
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        Log.d(TAG, "Virgo onTaskRemoved - scheduling immediate restart");
        scheduleServiceRestart();
        super.onTaskRemoved(rootIntent);
    }

    @Override
    public void onDestroy() {
        isPollingRunning = false;
        NotificationHelper.cancelCallNotification(this);
        try {
            if (pollingThread != null) {
                pollingThread.interrupt();
            }
            if (wakeLock != null && wakeLock.isHeld()) {
                wakeLock.release();
            }
            if (wifiLock != null && wifiLock.isHeld()) {
                wifiLock.release();
            }
        } catch (Exception ignored) {}
        Log.d(TAG, "VirgoForegroundService onDestroy");
        scheduleServiceRestart();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
