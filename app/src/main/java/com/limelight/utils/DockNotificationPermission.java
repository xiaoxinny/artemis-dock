package com.limelight.utils;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.preference.PreferenceManager;

import com.limelight.LimeLog;

public final class DockNotificationPermission {
    private static final String PREF_PERMISSION_REQUESTED =
            "dock_notification_permission_requested";
    private static final int REQUEST_CODE = 41;

    private DockNotificationPermission() {
    }

    public static boolean shouldRequestNotificationPermission(int sdkInt,
                                                              boolean granted,
                                                              boolean alreadyRequested) {
        return sdkInt >= Build.VERSION_CODES.TIRAMISU && !granted && !alreadyRequested;
    }

    public static boolean hasNotificationPermission(Context context) {
        if (context == null) {
            return false;
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return true;
        }
        return context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void ensureNotificationPermission(Activity activity) {
        if (activity == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            return;
        }
        try {
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(activity);
            boolean granted = hasNotificationPermission(activity);
            boolean alreadyRequested = prefs.getBoolean(PREF_PERMISSION_REQUESTED, false);
            if (!shouldRequestNotificationPermission(Build.VERSION.SDK_INT, granted, alreadyRequested)) {
                return;
            }
            prefs.edit().putBoolean(PREF_PERMISSION_REQUESTED, true).apply();
            LimeLog.info("Requesting POST_NOTIFICATIONS permission for dock notification");
            activity.requestPermissions(
                    new String[]{Manifest.permission.POST_NOTIFICATIONS}, REQUEST_CODE);
        } catch (RuntimeException e) {
            LimeLog.warning("Unable to request notification permission: " + e);
        }
    }
}
