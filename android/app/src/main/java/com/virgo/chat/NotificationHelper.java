package com.virgo.chat;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.media.AudioAttributes;
import android.media.Ringtone;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.service.notification.StatusBarNotification;
import android.util.Log;
import androidx.core.app.NotificationCompat;
import androidx.core.content.ContextCompat;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

public class NotificationHelper {
    private static final String TAG = "VirgoNotifHelper";
    public static final String MSG_CHANNEL_ID = "virgo_chat_messages";
    public static final String CALL_CHANNEL_ID = "virgo_incoming_calls_v2";
    public static final int CALL_NOTIFICATION_ID = 8888;
    private static volatile Ringtone activeCallRingtone = null;
    private static volatile boolean isCallRinging = false;
    private static final Handler ringingHandler = new Handler(Looper.getMainLooper());
    private static Runnable ringingPulseRunnable = null;

    // Deduplication cache: keeps last 100 message IDs with timestamps
    private static final Map<String, Long> notifiedMessages = Collections.synchronizedMap(
        new LinkedHashMap<String, Long>(100, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Long> eldest) {
                return size() > 100;
            }
        }
    );

    // Active notification IDs per sender key for instant dismissal upon read
    private static final Map<String, Set<Integer>> activeSenderNotifications = new ConcurrentHashMap<>();

    public static String normalizeSenderKey(String raw) {
        if (raw == null) return "";
        String s = raw.trim().toLowerCase();
        if (s.contains("@")) return s;
        String digits = s.replaceAll("[^0-9]", "");
        if (digits.length() >= 10) {
            if (digits.length() == 12 && digits.startsWith("91")) return digits.substring(2);
            if (digits.length() == 11 && digits.startsWith("0")) return digits.substring(1);
            if (digits.length() == 10) return digits;
        }
        return s;
    }

    public static Bitmap getVirgoLogoBitmap(Context context) {
        if (context == null) return null;
        try {
            Bitmap b = BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_virgo_logo);
            if (b != null) return b;
        } catch (Throwable ignored) {}
        return getBitmapFromDrawable(context, R.mipmap.ic_launcher);
    }

    public static Bitmap getBitmapFromDrawable(Context context, int drawableId) {
        if (context == null) return null;
        try {
            Drawable drawable = ContextCompat.getDrawable(context, drawableId);
            if (drawable == null) {
                return null;
            }
            if (drawable instanceof BitmapDrawable) {
                return ((BitmapDrawable) drawable).getBitmap();
            }
            int width = drawable.getIntrinsicWidth() > 0 ? drawable.getIntrinsicWidth() : 192;
            int height = drawable.getIntrinsicHeight() > 0 ? drawable.getIntrinsicHeight() : 192;
            Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            Canvas canvas = new Canvas(bitmap);
            drawable.setBounds(0, 0, canvas.getWidth(), canvas.getHeight());
            drawable.draw(canvas);
            return bitmap;
        } catch (Throwable t) {
            Log.e(TAG, "Error converting drawable to bitmap: " + t.getMessage());
            try {
                return BitmapFactory.decodeResource(context.getResources(), R.drawable.ic_virgo_logo);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    public static synchronized boolean shouldNotifyMessage(String msgId) {
        if (msgId == null || msgId.trim().isEmpty()) {
            return true;
        }
        long now = System.currentTimeMillis();
        Long lastTime = notifiedMessages.get(msgId);
        if (lastTime != null && (now - lastTime) < 30000) { // 30s debounce per unique message ID
            Log.d(TAG, "Suppressed duplicate notification for msgId: " + msgId);
            return false;
        }
        notifiedMessages.put(msgId, now);
        return true;
    }

    public static void createNotificationChannel(Context context) {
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
                channel.setLightColor(0xFFF5C542);
                channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
                channel.setBypassDnd(true);

                AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_COMMUNICATION_INSTANT)
                    .build();
                Uri defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                channel.setSound(defaultSound, audioAttributes);

                NotificationManager manager = context.getSystemService(NotificationManager.class);
                if (manager != null) {
                    manager.createNotificationChannel(channel);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error creating message notification channel: " + e.getMessage());
            }
        }
    }

    public static void postMessageNotification(Context context, String msgId, String sender, String message) {
        if (!shouldNotifyMessage(msgId)) {
            return;
        }

        try {
            createNotificationChannel(context);

            Intent intent = new Intent(context, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra("open_chat_user", sender);

            // Determine deterministic ID per sender based on prefix (e.g. "rhn4445" for "rhn4445@gmail.com")
            String normSender = normalizeSenderKey(sender);
            String rawSender = sender.trim().toLowerCase();
            String prefixSender = rawSender.contains("@") ? rawSender.split("@")[0] : rawSender;
            int notifId = Math.abs(prefixSender.hashCode() % 100000000);
            int senderNotifId = notifId;

            String senderTag = "msg_" + prefixSender;
            intent.putExtra("notif_id", notifId);
            intent.putExtra("notif_tag", senderTag);

            PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                intent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );

            // Device physical vibration
            try {
                Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                if (vibrator != null && vibrator.hasVibrator()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0, 250, 150, 250}, -1));
                    } else {
                        vibrator.vibrate(new long[]{0, 250, 150, 250}, -1);
                    }
                }
            } catch (Exception ignored) {}

            // Notification ringtone
            try {
                Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                Ringtone ringtone = RingtoneManager.getRingtone(context.getApplicationContext(), soundUri);
                if (ringtone != null) ringtone.play();
            } catch (Exception ignored) {}

            Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);

            // Track IDs for this sender so they can be dismissed when the chat is opened
            for (String key : new String[]{normSender, rawSender, prefixSender}) {
                Set<Integer> idSet = activeSenderNotifications.computeIfAbsent(key, k -> Collections.newSetFromMap(new ConcurrentHashMap<>()));
                idSet.add(notifId);
            }

            Bundle extras = new Bundle();
            extras.putString("virgo_sender", normSender);
            extras.putString("virgo_raw_sender", rawSender);
            extras.putString("virgo_prefix", prefixSender);

            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, MSG_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_virgo)
                .setContentTitle(sender)
                .setContentText(message)
                .setStyle(new NotificationCompat.BigTextStyle().bigText(message))
                .setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setSound(soundUri)
                .setVibrate(new long[]{0, 250, 150, 250})
                .setColor(0xFFF5C542)
                .setAutoCancel(true)
                .addExtras(extras)
                .setContentIntent(pendingIntent);

            // Display official Virgo celestial lotus logo
            Bitmap appLogo = getVirgoLogoBitmap(context);
            if (appLogo != null) {
                builder.setLargeIcon(appLogo);
            }

            NotificationManager notificationManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                android.app.Notification builtNotif = builder.build();
                // Post both with and without tag so any cancellation method succeeds!
                notificationManager.notify(notifId, builtNotif);
                notificationManager.notify(senderTag, notifId, builtNotif);
                notificationManager.notify("msg_" + normSender, notifId, builtNotif);
                Log.d(TAG, "✅ Posted notification [id=" + notifId + ", tag=" + senderTag + ", from=" + sender + "] with app logo");
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error posting notification: " + t.getMessage(), t);
        }
    }

    public static void cancelNotificationsForSender(Context context, String sender) {
        if (context == null || sender == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            String norm = normalizeSenderKey(sender);
            String raw = sender.trim().toLowerCase();
            String prefix = raw.contains("@") ? raw.split("@")[0] : raw;

            // 1. Cancel deterministic sender IDs with and without tags across all key variants
            int idNorm = Math.abs(norm.hashCode() % 100000000);
            int idRaw = Math.abs(raw.hashCode() % 100000000);
            int idPrefix = Math.abs(prefix.hashCode() % 100000000);

            nm.cancel(idNorm);
            nm.cancel(idRaw);
            nm.cancel(idPrefix);

            nm.cancel("msg_" + norm, idNorm);
            nm.cancel("msg_" + raw, idRaw);
            nm.cancel("msg_" + prefix, idPrefix);

            nm.cancel("msg_" + prefix, idNorm);
            nm.cancel("msg_" + prefix, idRaw);
            nm.cancel("msg_" + norm, idPrefix);
            nm.cancel("msg_" + raw, idPrefix);

            // 2. Cancel all tracked message IDs for this sender
            for (String key : new String[]{norm, raw, prefix}) {
                Set<Integer> ids = activeSenderNotifications.remove(key);
                if (ids != null) {
                    for (Integer id : ids) {
                        if (id != null) {
                            nm.cancel(id);
                            nm.cancel("msg_" + key, id);
                            nm.cancel("msg_" + prefix, id);
                            nm.cancel("msg_" + raw, id);
                            nm.cancel("msg_" + norm, id);
                        }
                    }
                }
            }

            // 3. BULLETPROOF ACTIVE STATUS BAR SWEEP (API 23+)
            // Inspect all real notifications currently sitting in the Android notification bar
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                StatusBarNotification[] active = nm.getActiveNotifications();
                if (active != null) {
                    for (StatusBarNotification sbn : active) {
                        int sbnId = sbn.getId();
                        if (sbnId == 2001) continue; // Keep background sync service running

                        android.app.Notification notif = sbn.getNotification();
                        if (notif == null) continue;

                        Bundle notifExtras = notif.extras;
                        String extraSender = notifExtras != null ? notifExtras.getString("virgo_sender", "") : "";
                        String extraRaw = notifExtras != null ? notifExtras.getString("virgo_raw_sender", "") : "";
                        String extraPrefix = notifExtras != null ? notifExtras.getString("virgo_prefix", "") : "";

                        CharSequence titleCs = notifExtras != null ? notifExtras.getCharSequence(android.app.Notification.EXTRA_TITLE) : null;
                        String notifTitle = titleCs != null ? titleCs.toString().trim().toLowerCase() : "";

                        CharSequence textCs = notifExtras != null ? notifExtras.getCharSequence(android.app.Notification.EXTRA_TEXT) : null;
                        String notifText = textCs != null ? textCs.toString().trim().toLowerCase() : "";

                        String sbnTag = sbn.getTag() != null ? sbn.getTag().toLowerCase() : "";

                        boolean matches = false;

                        // Check 1: Custom extras directly embedded
                        if (!extraSender.isEmpty() && (extraSender.equals(norm) || extraSender.equals(raw) || extraSender.equals(prefix))) {
                            matches = true;
                        } else if (!extraRaw.isEmpty() && (extraRaw.equals(raw) || extraRaw.equals(norm) || extraRaw.equals(prefix))) {
                            matches = true;
                        } else if (!extraPrefix.isEmpty() && extraPrefix.equals(prefix)) {
                            matches = true;
                        }

                        // Check 2: Title matches sender or prefix
                        if (!matches && !notifTitle.isEmpty()) {
                            String titlePrefix = notifTitle.contains("@") ? notifTitle.split("@")[0] : notifTitle;
                            String normTitle = normalizeSenderKey(notifTitle);
                            if (notifTitle.equals(raw) || notifTitle.equals(norm) || notifTitle.equals(prefix)
                                || titlePrefix.equals(prefix) || normTitle.equals(norm)
                                || notifTitle.contains(prefix) || prefix.contains(notifTitle)) {
                                matches = true;
                            }
                        }

                        // Check 3: Tag matches sender
                        if (!matches && !sbnTag.isEmpty()) {
                            if (sbnTag.contains(raw) || sbnTag.contains(norm) || sbnTag.contains(prefix)) {
                                matches = true;
                            }
                        }

                        // Check 4: Body text contains sender
                        if (!matches && !notifText.isEmpty()) {
                            if (notifText.contains(raw) || notifText.contains(prefix)) {
                                matches = true;
                            }
                        }

                        if (matches) {
                            if (sbn.getTag() != null) {
                                nm.cancel(sbn.getTag(), sbn.getId());
                            }
                            nm.cancel(sbn.getId());
                            Log.d(TAG, "🗑️ Active status bar sweep dismissed notification: id=" + sbn.getId() + ", tag=" + sbn.getTag() + ", title=" + notifTitle);
                        }
                    }
                }
            }
            Log.d(TAG, "🗑️ Dismissed all notifications in status bar for sender: " + sender);
        } catch (Throwable t) {
            Log.e(TAG, "Error cancelling notifications for sender: " + t.getMessage(), t);
        }
    }

    public static void cancelNotificationById(Context context, String msgId) {
        if (context == null || msgId == null || msgId.trim().isEmpty()) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                int id = Math.abs(msgId.hashCode() % 100000000);
                nm.cancel(id);
                Log.d(TAG, "🗑️ Dismissed notification by ID: " + id);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error cancelling notification by ID: " + t.getMessage(), t);
        }
    }

    public static void cancelAllMessageNotifications(Context context) {
        if (context == null) return;
        try {
            NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            // Cancel all tracked IDs
            for (Set<Integer> ids : activeSenderNotifications.values()) {
                if (ids != null) {
                    for (Integer id : ids) {
                        if (id != null) nm.cancel(id);
                    }
                }
            }
            activeSenderNotifications.clear();

            // On Android 6+ (API 23+), sweep active notifications and clear any non-service notifications
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                StatusBarNotification[] active = nm.getActiveNotifications();
                if (active != null) {
                    for (StatusBarNotification sbn : active) {
                        // Do NOT cancel the persistent background service notification (ID 2001)
                        if (sbn.getId() != 2001) {
                            nm.cancel(sbn.getTag(), sbn.getId());
                            nm.cancel(sbn.getId());
                        }
                    }
                }
            }
            Log.d(TAG, "🗑️ Cancelled all message notifications in status bar");
        } catch (Throwable t) {
            Log.e(TAG, "Error cancelling all notifications: " + t.getMessage(), t);
        }
    }

    public static void createCallNotificationChannel(Context context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                CharSequence name = "Virgo Incoming Calls";
                String description = "Urgent high-priority incoming voice and video calls";
                int importance = NotificationManager.IMPORTANCE_HIGH;
                NotificationChannel channel = new NotificationChannel(CALL_CHANNEL_ID, name, importance);
                channel.setDescription(description);
                channel.enableVibration(false);
                channel.enableLights(true);
                channel.setLightColor(0xFFF5C542);
                channel.setLockscreenVisibility(NotificationCompat.VISIBILITY_PUBLIC);
                channel.setBypassDnd(true);

                AudioAttributes audioAttributes = new AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE)
                    .build();
                Uri defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                if (defaultSound == null) {
                    defaultSound = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                }
                channel.setSound(defaultSound, audioAttributes);

                NotificationManager manager = context.getSystemService(NotificationManager.class);
                if (manager != null) {
                    manager.createNotificationChannel(channel);
                }
            } catch (Exception e) {
                Log.e(TAG, "Error creating call notification channel: " + e.getMessage());
            }
        }
    }

    public static synchronized void postCallNotification(Context context, String callId, String caller, String callText) {
        try {
            if (VirgoForegroundService.isCallActive || MainActivity.isAppInForeground) {
                Log.d(TAG, "Suppressed native postCallNotification (in foreground or call active)");
                return;
            }
            cancelCallNotification(context);
            createCallNotificationChannel(context);

            final Context appCtx = context.getApplicationContext();

            Intent intent = new Intent(context, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
            intent.putExtra("action", "incoming_call");
            intent.putExtra("incoming_call", true);
            intent.putExtra("open_chat_user", caller);
            intent.putExtra("caller", caller);
            intent.putExtra("callId", callId);
            String callType = (callText != null && callText.toLowerCase().contains("video")) ? "video" : "audio";
            intent.putExtra("call_type", callType);

            PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                CALL_NOTIFICATION_ID,
                intent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );

            Intent deleteIntent = new Intent(context, VirgoForegroundService.class);
            deleteIntent.setAction("ACTION_CANCEL_CALL_NOTIF");
            PendingIntent deletePendingIntent = PendingIntent.getService(
                context,
                CALL_NOTIFICATION_ID + 1,
                deleteIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );

            isCallRinging = true;

            // Play ringtone
            try {
                Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
                if (soundUri == null) soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                activeCallRingtone = RingtoneManager.getRingtone(appCtx, soundUri);
                if (activeCallRingtone != null) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                        activeCallRingtone.setLooping(true);
                    }
                    activeCallRingtone.play();
                }
            } catch (Exception ignored) {}

            // Finite pulsed vibration (auto-stops after max 30 seconds or when answered/cancelled - NEVER infinite!)
            final int[] pulseCount = {0};
            ringingPulseRunnable = new Runnable() {
                @Override
                public void run() {
                    if (!isCallRinging || pulseCount[0] >= 15) {
                        cancelCallNotification(appCtx);
                        return;
                    }
                    pulseCount[0]++;
                    try {
                        Vibrator v = (Vibrator) appCtx.getSystemService(Context.VIBRATOR_SERVICE);
                        if (v != null && v.hasVibrator()) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                v.vibrate(VibrationEffect.createOneShot(600, VibrationEffect.DEFAULT_AMPLITUDE));
                            } else {
                                v.vibrate(600);
                            }
                        }
                    } catch (Exception ignored) {}
                    ringingHandler.postDelayed(this, 2000);
                }
            };
            ringingHandler.post(ringingPulseRunnable);

            Uri soundUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);

            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, CALL_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_virgo)
                .setContentTitle(caller != null ? caller : "Incoming Virgo Call")
                .setContentText(callText != null ? callText : "Incoming Call...")
                .setCategory(NotificationCompat.CATEGORY_CALL)
                .setPriority(NotificationCompat.PRIORITY_MAX)
                .setOngoing(true)
                .setAutoCancel(true)
                .setSound(soundUri)
                .setColor(0xFFF5C542)
                .setFullScreenIntent(pendingIntent, true)
                .setDeleteIntent(deletePendingIntent)
                .setContentIntent(pendingIntent);

            // Wake screen briefly so full-screen incoming call UI appears immediately on lock screen
            try {
                android.os.PowerManager pm = (android.os.PowerManager) appCtx.getSystemService(Context.POWER_SERVICE);
                if (pm != null) {
                    @SuppressWarnings("deprecation")
                    android.os.PowerManager.WakeLock screenLock = pm.newWakeLock(
                        android.os.PowerManager.SCREEN_BRIGHT_WAKE_LOCK | android.os.PowerManager.ACQUIRE_CAUSES_WAKEUP,
                        "Virgo:IncomingCallScreenLock"
                    );
                    screenLock.acquire(5000L);
                }
            } catch (Exception ignored) {}

            // Add Answer & Decline Actions
            builder.addAction(new NotificationCompat.Action.Builder(
                R.drawable.ic_stat_virgo,
                "Answer",
                pendingIntent
            ).build());

            Intent declineIntent = new Intent(context, VirgoForegroundService.class);
            declineIntent.setAction("ACTION_DECLINE_CALL");
            declineIntent.putExtra("caller", caller);
            declineIntent.putExtra("callId", callId);
            PendingIntent declinePendingIntent = PendingIntent.getService(
                context,
                CALL_NOTIFICATION_ID + 2,
                declineIntent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );
            builder.addAction(new NotificationCompat.Action.Builder(
                R.drawable.ic_stat_virgo,
                "Decline",
                declinePendingIntent
            ).build());

            Bitmap appLogo = getBitmapFromDrawable(context, R.mipmap.ic_launcher);
            if (appLogo == null) {
                appLogo = getBitmapFromDrawable(context, R.drawable.ic_virgo_logo);
            }
            if (appLogo != null) {
                builder.setLargeIcon(appLogo);
            }

            NotificationManager notificationManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                notificationManager.notify(CALL_NOTIFICATION_ID, builder.build());
                Log.d(TAG, "📞 Posted urgent incoming call notification for caller: " + caller);
            }

            // Attempt direct activity launch so incoming call UI pops directly onto screen
            try {
                context.startActivity(intent);
            } catch (Exception ignored) {}
        } catch (Throwable t) {
            Log.e(TAG, "Error posting call notification: " + t.getMessage(), t);
        }
    }

    public static synchronized void postMissedCallNotification(Context context, String caller, String callText) {
        if (context == null || caller == null) return;
        try {
            createNotificationChannel(context);
            Intent intent = new Intent(context, MainActivity.class);
            intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            intent.putExtra("open_chat_user", caller);

            String prefixCaller = caller.contains("@") ? caller.split("@")[0] : caller;
            int notifId = Math.abs((prefixCaller + "_missed").hashCode() % 100000000);

            PendingIntent pendingIntent = PendingIntent.getActivity(
                context,
                notifId,
                intent,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.M ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE : PendingIntent.FLAG_UPDATE_CURRENT
            );

            NotificationCompat.Builder builder = new NotificationCompat.Builder(context, MSG_CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat_virgo)
                .setContentTitle(caller)
                .setContentText(callText != null ? callText : "📞 Missed Call")
                .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setColor(0xFFEF4444)
                .setContentIntent(pendingIntent);

            Bitmap appLogo = getBitmapFromDrawable(context, R.mipmap.ic_launcher);
            if (appLogo == null) {
                appLogo = getBitmapFromDrawable(context, R.drawable.ic_virgo_logo);
            }
            if (appLogo != null) {
                builder.setLargeIcon(appLogo);
            }

            NotificationManager notificationManager = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                notificationManager.notify("missed_" + prefixCaller, notifId, builder.build());
                Log.d(TAG, "📞 Posted missed call notification for: " + caller);
            }
        } catch (Throwable t) {
            Log.e(TAG, "Error posting missed call notification: " + t.getMessage(), t);
        }
    }

    public static synchronized void cancelCallNotification(Context context) {
        isCallRinging = false;
        try {
            if (ringingPulseRunnable != null) {
                ringingHandler.removeCallbacks(ringingPulseRunnable);
                ringingPulseRunnable = null;
            }
            ringingHandler.removeCallbacksAndMessages(null);
        } catch (Exception ignored) {}

        try {
            if (activeCallRingtone != null && activeCallRingtone.isPlaying()) {
                activeCallRingtone.stop();
            }
            activeCallRingtone = null;
        } catch (Exception ignored) {}

        if (context != null) {
            try {
                Vibrator v = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) {
                    v.cancel();
                }
            } catch (Exception ignored) {}

            try {
                NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
                if (nm != null) {
                    nm.cancel(CALL_NOTIFICATION_ID);
                    Log.d(TAG, "📞 Cancelled call notification ID " + CALL_NOTIFICATION_ID);
                }
            } catch (Exception ignored) {}
        }
    }
}
