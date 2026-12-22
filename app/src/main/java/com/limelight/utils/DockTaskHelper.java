package com.limelight.utils;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.Context;
import android.os.Build;

import com.limelight.LimeLog;

public final class DockTaskHelper {
    private DockTaskHelper() {
    }

    @SuppressWarnings("deprecation")
    public static void excludeOwnTaskFromRecents(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }

        try {
            ActivityManager activityManager = (ActivityManager) activity.getSystemService(
                    Context.ACTIVITY_SERVICE);
            if (activityManager == null) {
                return;
            }

            int taskId = activity.getTaskId();
            for (ActivityManager.AppTask task : activityManager.getAppTasks()) {
                ActivityManager.RecentTaskInfo info = task.getTaskInfo();
                if (info == null) {
                    continue;
                }
                int recentTaskId = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q
                        ? info.taskId : info.id;
                if (recentTaskId == taskId) {
                    task.setExcludeFromRecents(true);
                    return;
                }
            }
        } catch (RuntimeException e) {
            LimeLog.warning("Unable to exclude dock task from recents: " + e);
        }
    }
}
