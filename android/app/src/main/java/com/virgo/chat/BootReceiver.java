package com.virgo.chat;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.util.Log;
import java.io.File;

public class BootReceiver extends BroadcastReceiver {
    private static final String TAG = "VirgoBoot";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null) return;
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction())) {
            try {
                File apk = new File(context.getCacheDir(), "virgo_update.apk");
                if (apk.exists() && apk.delete()) {
                    Log.d(TAG, "Deleted cached virgo_update.apk after update");
                }
            } catch (Exception ignored) {}
        }
        Log.d(TAG, "BootReceiver triggered (FCM push active, no persistent foreground service needed): " + intent.getAction());
    }
}
