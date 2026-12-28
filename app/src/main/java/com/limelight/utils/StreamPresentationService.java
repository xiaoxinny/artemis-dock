package com.limelight.utils;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Build;
import android.os.IBinder;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

public class StreamPresentationService extends Service implements GamePresentation.OnSurfaceAvailableListener {
    private static final String TAG = "MoonlightExtDisplay";
    private static final String CHANNEL_ID = "stream_presentation_channel";
    private static final int NOTIFICATION_ID = 2;

    public static final String EXTRA_DISPLAY_ID = "displayId";
    public static final String EXTRA_DISPLAY_MODE_ID = "displayModeId";

    public interface PresentationStateListener {
        void onPresentationFailure(String reason);
        void onPresentationSurfaceDestroyed();
    }

    private final LocalBinder binder = new LocalBinder();
    private GamePresentation gamePresentation;
    private PerformanceOverlayPresentation performanceOverlayPresentation;
    private Display presentationDisplay;
    private PreferenceConfiguration presentationPrefConfig;
    private Surface availableSurface;
    private Runnable pendingSurfaceCallback;
    private PresentationStateListener presentationStateListener;
    private String presentationFailureReason;

    public class LocalBinder extends Binder {
        public StreamPresentationService getService() {
            return StreamPresentationService.this;
        }
    }

    @Nullable
    @Override
    public IBinder onBind(Intent intent) {
        return binder;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();

        Intent notifyIntent = new Intent(this, ExternalDisplayControlActivity.class);
        notifyIntent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_SINGLE_TOP
                | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, notifyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.dock_notification_title))
                .setContentText(getString(R.string.dock_notification_text))
                .setSmallIcon(R.drawable.app_icon)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true);
        builder.setContentIntent(pendingIntent);
        startForeground(NOTIFICATION_ID, builder.build());
        Log.i(TAG, "StreamPresentationService started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra(EXTRA_DISPLAY_ID) && gamePresentation == null) {
            attachToDisplay(
                    intent.getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY),
                    intent.getIntExtra(EXTRA_DISPLAY_MODE_ID, 0));
        }
        return START_NOT_STICKY;
    }

    private void attachToDisplay(int displayId, int preferredDisplayModeId) {
        if (gamePresentation != null) {
            return;
        }
        DisplayManager displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager == null) {
            failPresentation("DisplayManager unavailable");
            return;
        }
        Display targetDisplay = displayManager.getDisplay(displayId);
        if (targetDisplay == null) {
            failPresentation("Display id=" + displayId + " not found");
            return;
        }
        Log.i(TAG, "Attaching GamePresentation to display id=" + displayId);
        PreferenceConfiguration prefConfig = PreferenceConfiguration.readPreferences(this);
        presentationDisplay = targetDisplay;
        presentationPrefConfig = prefConfig;
        GamePresentation presentation = new GamePresentation(
                this,
                targetDisplay,
                this,
                prefConfig,
                preferredDisplayModeId);
        if (!presentation.showSafely()) {
            String detail = presentation.getLastShowFailure();
            failPresentation("Cannot show Presentation on display id=" + displayId
                    + (detail != null ? ": " + detail : ""));
            return;
        }
        gamePresentation = presentation;
        LimeLog.info("StreamPresentationService attached Presentation to display id=" + displayId);
    }

    @Override
    public void onSurfaceAvailable(Surface surface) {
        availableSurface = surface;
        Log.i(TAG, "Service: Presentation surface available");
        if (pendingSurfaceCallback != null) {
            Runnable callback = pendingSurfaceCallback;
            pendingSurfaceCallback = null;
            callback.run();
        }
    }

    @Override
    public void onSurfaceDestroyed() {
        availableSurface = null;
        pendingSurfaceCallback = null;
        Log.i(TAG, "Service: Presentation surface destroyed");
        if (presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }
    }

    public Surface getSurface() {
        return availableSurface;
    }

    public void requestSurface(Runnable callback) {
        if (presentationFailureReason != null) {
            if (presentationStateListener != null) {
                presentationStateListener.onPresentationFailure(presentationFailureReason);
            }
            return;
        }
        if (availableSurface != null && availableSurface.isValid()) {
            callback.run();
        } else {
            pendingSurfaceCallback = callback;
        }
    }

    public void setPresentationStateListener(PresentationStateListener listener) {
        presentationStateListener = listener;
        if (presentationFailureReason != null && presentationStateListener != null) {
            presentationStateListener.onPresentationFailure(presentationFailureReason);
            stopSelf();
        }
    }

    public void updatePerformanceOverlay(String text) {
        if (presentationDisplay == null || presentationPrefConfig == null
                || text == null || text.isEmpty()
                || !presentationPrefConfig.enablePerfOverlay) {
            return;
        }
        if (performanceOverlayPresentation == null) {
            PerformanceOverlayPresentation overlay = new PerformanceOverlayPresentation(
                    this, presentationDisplay, presentationPrefConfig);
            overlay.setOverlayText(text);
            if (!overlay.showSafely()) {
                return;
            }
            performanceOverlayPresentation = overlay;
        } else {
            performanceOverlayPresentation.setOverlayText(text);
        }
    }

    private void failPresentation(String reason) {
        LimeLog.warning("StreamPresentationService failPresentation: " + reason);
        presentationFailureReason = reason;
        pendingSurfaceCallback = null;
        Log.w(TAG, reason);
        if (presentationStateListener != null) {
            presentationStateListener.onPresentationFailure(reason);
            stopSelf();
        }
    }

    @Override
    public void onDestroy() {
        if (performanceOverlayPresentation != null) {
            try {
                performanceOverlayPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
            performanceOverlayPresentation = null;
        }
        if (gamePresentation != null) {
            try {
                gamePresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
            gamePresentation = null;
        }
        presentationDisplay = null;
        presentationPrefConfig = null;
        availableSurface = null;
        pendingSurfaceCallback = null;
        presentationStateListener = null;
        Log.i(TAG, "StreamPresentationService destroyed");
        super.onDestroy();
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager notificationManager = getSystemService(NotificationManager.class);
            if (notificationManager != null) {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID,
                        getString(R.string.dock_notification_channel),
                        NotificationManager.IMPORTANCE_LOW);
                channel.setShowBadge(false);
                notificationManager.createNotificationChannel(channel);
            }
        }
    }
}
