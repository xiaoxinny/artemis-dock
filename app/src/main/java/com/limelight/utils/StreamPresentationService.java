package com.limelight.utils;

import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.util.Log;
import android.view.Display;
import android.view.Surface;

import androidx.annotation.Nullable;
import androidx.core.app.NotificationCompat;

import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;

public class StreamPresentationService extends Service {
    private static final String TAG = "MoonlightExtDisplay";
    private static final String CHANNEL_ID = "stream_presentation_channel";
    private static final int NOTIFICATION_ID = 2;
    private static final long SURFACE_TIMEOUT_MS = 1200;

    public static final String EXTRA_DISPLAY_ID = "displayId";
    public static final String EXTRA_DISPLAY_MODE_ID = "displayModeId";

    public interface PresentationStateListener {
        void onPresentationFailure(String reason);
        void onPresentationSurfaceDestroyed();
        void onPresentationSurfaceAvailable(Surface surface);
        void onPresentationPrivacyChanged(boolean privacyActive);
    }

    private final LocalBinder binder = new LocalBinder();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private GamePresentation gamePresentation;
    private PerformanceOverlayPresentation performanceOverlayPresentation;
    private PrivacyShieldPresentation privacyShieldPresentation;
    private Display presentationDisplay;
    private PreferenceConfiguration presentationPrefConfig;
    private Surface availableSurface;
    private Runnable pendingSurfaceCallback;
    private PresentationStateListener presentationStateListener;
    private String presentationFailureReason;
    private String lastPresentationShowFailure;
    private String lastPerformanceText;
    private String lastNotificationText;
    private PendingIntent notificationPendingIntent;

    private int targetDisplayId = Display.INVALID_DISPLAY;
    private int preferredDisplayModeId;
    private boolean presentationAttached;
    private boolean destroyed;
    private boolean controllerPrivacyActive = true;
    private boolean privacyActive;
    private boolean displayListenerRegistered;
    private boolean screenReceiverRegistered;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private BroadcastReceiver screenStateReceiver;
    private Runnable presentationRecoveryRunnable;
    private Runnable surfaceTimeoutRunnable;
    private int recoveryAttempts;

    public class LocalBinder extends Binder {
        public StreamPresentationService getService() {
            return StreamPresentationService.this;
        }
    }

    /**
     * Pure policy helper for unit tests: the external display is private when the
     * user has enabled the shield and either the controller is not in front, the
     * screen is off, or the keyguard is showing.
     */
    public static boolean computePrivacyActive(boolean shieldEnabled,
                                               boolean controllerPrivacyActive,
                                               boolean screenInteractive,
                                               boolean keyguardLocked) {
        return shieldEnabled && (controllerPrivacyActive || !screenInteractive || keyguardLocked);
    }

    /**
     * Pure policy helper for unit tests: the opaque shield also covers transitions
     * while the video presentation/surface is being recreated.
     */
    public static boolean shouldShowPrivacyShield(boolean privacyActive,
                                                  boolean surfaceAvailable,
                                                  boolean presentationShowing) {
        return privacyActive || !surfaceAvailable || !presentationShowing;
    }

    static long recoveryBackoffMs(int attempts) {
        if (attempts <= 1) {
            return 200;
        }
        if (attempts == 2) {
            return 500;
        }
        if (attempts == 3) {
            return 1000;
        }
        return 2000;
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
        notificationPendingIntent = PendingIntent.getActivity(this, 0, notifyIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        String normalText = getString(R.string.dock_notification_text);
        lastNotificationText = normalText;
        startForeground(NOTIFICATION_ID, buildNotification(normalText));

        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        registerDisplayListener();
        registerScreenStateReceiver();
        Log.i(TAG, "StreamPresentationService started");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && intent.hasExtra(EXTRA_DISPLAY_ID)
                && !presentationAttached && presentationFailureReason == null && !destroyed) {
            attachToDisplay(
                    intent.getIntExtra(EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY),
                    intent.getIntExtra(EXTRA_DISPLAY_MODE_ID, 0));
        }
        return START_NOT_STICKY;
    }

    private void attachToDisplay(int displayId, int preferredDisplayModeId) {
        if (gamePresentation != null || presentationAttached) {
            return;
        }
        this.targetDisplayId = displayId;
        this.preferredDisplayModeId = preferredDisplayModeId;
        if (displayManager == null) {
            displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        }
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
        if (prefConfig == null) {
            prefConfig = new PreferenceConfiguration();
        }
        presentationDisplay = targetDisplay;
        presentationPrefConfig = prefConfig;
        if (!createAndShowPresentation(targetDisplay, prefConfig, preferredDisplayModeId)) {
            String detail = lastPresentationShowFailure;
            failPresentation("Cannot show Presentation on display id=" + displayId
                    + (detail != null ? ": " + detail : ""));
            return;
        }
        presentationAttached = true;
        LimeLog.info("StreamPresentationService attached Presentation to display id=" + displayId);
        refreshPrivacyState("attached");
    }

    /**
     * Creates and shows a GamePresentation while ignoring stale callbacks from an
     * earlier presentation instance.
     */
    private boolean createAndShowPresentation(Display display,
                                              PreferenceConfiguration prefConfig,
                                              int displayModeId) {
        final GamePresentation[] holder = new GamePresentation[1];
        GamePresentation presentation = new GamePresentation(
                this,
                display,
                new GamePresentation.OnSurfaceAvailableListener() {
                    @Override
                    public void onSurfaceAvailable(Surface surface) {
                        if (holder[0] == null || holder[0] != gamePresentation) {
                            return;
                        }
                        handleSurfaceAvailable(surface);
                    }

                    @Override
                    public void onSurfaceDestroyed() {
                        if (holder[0] == null || holder[0] != gamePresentation) {
                            return;
                        }
                        handleSurfaceDestroyed();
                    }
                },
                prefConfig,
                displayModeId);
        holder[0] = presentation;
        gamePresentation = presentation;
        if (!presentation.showSafely()) {
            lastPresentationShowFailure = presentation.getLastShowFailure();
            if (gamePresentation == presentation) {
                gamePresentation = null;
            }
            try {
                presentation.dismiss();
            } catch (RuntimeException ignored) {
            }
            return false;
        }
        lastPresentationShowFailure = null;
        return true;
    }

    private void handleSurfaceAvailable(Surface surface) {
        if (surface == null || !surface.isValid()) {
            return;
        }
        availableSurface = surface;
        cancelSurfaceTimeout();
        cancelPresentationRecovery();
        recoveryAttempts = 0;
        Log.i(TAG, "Service: Presentation surface available");
        if (presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceAvailable(surface);
        }
        if (pendingSurfaceCallback != null) {
            Runnable callback = pendingSurfaceCallback;
            pendingSurfaceCallback = null;
            callback.run();
        }
        refreshPrivacyState("surface-available");
    }

    private void handleSurfaceDestroyed() {
        boolean hadSurface = availableSurface != null;
        availableSurface = null;
        cancelSurfaceTimeout();
        Log.i(TAG, "Service: Presentation surface destroyed (keeping session alive)");
        if (hadSurface && presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }
        refreshPrivacyState("surface-destroyed");
        schedulePresentationRecovery(200);
    }

    private void schedulePresentationRecovery(long delayMs) {
        if (destroyed || !presentationAttached) {
            return;
        }
        if (hasUsableSurface()) {
            return;
        }
        if (presentationRecoveryRunnable != null) {
            return;
        }
        presentationRecoveryRunnable = () -> {
            presentationRecoveryRunnable = null;
            attemptPresentationRecovery();
        };
        mainHandler.postDelayed(presentationRecoveryRunnable, Math.max(0, delayMs));
    }

    private void cancelPresentationRecovery() {
        if (presentationRecoveryRunnable != null) {
            mainHandler.removeCallbacks(presentationRecoveryRunnable);
            presentationRecoveryRunnable = null;
        }
    }

    private void scheduleSurfaceTimeout() {
        cancelSurfaceTimeout();
        surfaceTimeoutRunnable = () -> {
            surfaceTimeoutRunnable = null;
            if (destroyed || !presentationAttached) {
                return;
            }
            if (hasUsableSurface()) {
                return;
            }
            recoveryAttempts++;
            Log.w(TAG, "Presentation surface timeout; scheduling recovery attempt=" + recoveryAttempts);
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
        };
        mainHandler.postDelayed(surfaceTimeoutRunnable, SURFACE_TIMEOUT_MS);
    }

    private void cancelSurfaceTimeout() {
        if (surfaceTimeoutRunnable != null) {
            mainHandler.removeCallbacks(surfaceTimeoutRunnable);
            surfaceTimeoutRunnable = null;
        }
    }

    private void attemptPresentationRecovery() {
        if (destroyed || !presentationAttached) {
            return;
        }
        if (hasUsableSurface()) {
            refreshPrivacyState("recovery-noop");
            return;
        }
        Display display = displayManager != null
                ? displayManager.getDisplay(targetDisplayId) : null;
        if (display == null) {
            recoveryAttempts++;
            Log.i(TAG, "Presentation recovery waiting for display id=" + targetDisplayId);
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
            refreshPrivacyState("recovery-no-display");
            return;
        }
        presentationDisplay = display;
        cancelSurfaceTimeout();

        boolean hadSurface = availableSurface != null;
        if (gamePresentation != null) {
            GamePresentation oldPresentation = gamePresentation;
            gamePresentation = null;
            try {
                oldPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        availableSurface = null;
        if (hadSurface && presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }

        Log.i(TAG, "Recreating GamePresentation on display id=" + targetDisplayId
                + " attempt=" + (recoveryAttempts + 1));
        PreferenceConfiguration prefConfig = presentationPrefConfig;
        if (prefConfig == null) {
            prefConfig = new PreferenceConfiguration();
            presentationPrefConfig = prefConfig;
        }
        if (!createAndShowPresentation(display, prefConfig, preferredDisplayModeId)) {
            recoveryAttempts++;
            Log.w(TAG, "Presentation recovery show failed: " + lastPresentationShowFailure);
            refreshPrivacyState("recovery-show-failed");
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
            return;
        }
        Log.i(TAG, "Presentation recreated on display id=" + targetDisplayId);
        // New Presentation windows appear above older overlay windows. Recreate the
        // layers after the presentation so the privacy shield stays on top.
        dismissPrivacyShieldInternal();
        dismissPerformanceOverlayInternal();
        applyPresentationLayers("presentation-recreated");
        scheduleSurfaceTimeout();
    }

    public void onDisplayAvailabilityChanged() {
        if (destroyed || !presentationAttached) {
            return;
        }
        if (displayManager != null) {
            Display display = displayManager.getDisplay(targetDisplayId);
            if (display != null) {
                presentationDisplay = display;
            }
        }
        if (!hasUsableSurface()) {
            schedulePresentationRecovery(200);
        }
        refreshPrivacyState("display-changed");
    }

    public void setControllerPrivacyActive(boolean active) {
        controllerPrivacyActive = active;
        refreshPrivacyState("controller=" + active);
    }

    public boolean isPrivacyActive() {
        return privacyActive;
    }

    private boolean hasUsableSurface() {
        if (availableSurface == null || !availableSurface.isValid()) {
            return false;
        }
        return gamePresentation != null && gamePresentation.isShowing();
    }

    private boolean isPresentationShowing() {
        return gamePresentation != null && gamePresentation.isShowing();
    }

    private void refreshPrivacyState(String reason) {
        if (destroyed) {
            return;
        }
        boolean shieldEnabled = presentationPrefConfig != null
                && presentationPrefConfig.enableDockPrivacyShield;
        boolean screenInteractive = true;
        boolean keyguardLocked = false;
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                screenInteractive = powerManager.isInteractive();
            }
        } catch (RuntimeException ignored) {
        }
        try {
            KeyguardManager keyguardManager = (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (keyguardManager != null) {
                keyguardLocked = keyguardManager.isKeyguardLocked();
            }
        } catch (RuntimeException ignored) {
        }

        boolean nextPrivacy = computePrivacyActive(
                shieldEnabled, controllerPrivacyActive, screenInteractive, keyguardLocked);
        if (nextPrivacy != privacyActive) {
            privacyActive = nextPrivacy;
            Log.i(TAG, "External display privacy=" + privacyActive
                    + " reason=" + reason
                    + " controllerPrivacy=" + controllerPrivacyActive
                    + " interactive=" + screenInteractive
                    + " keyguard=" + keyguardLocked);
            if (presentationStateListener != null) {
                presentationStateListener.onPresentationPrivacyChanged(privacyActive);
            }
        }
        applyPresentationLayers(reason);
    }

    private void applyPresentationLayers(String reason) {
        boolean surfaceAvailable = hasUsableSurface();
        boolean showing = isPresentationShowing();
        boolean shieldNeeded = shouldShowPrivacyShield(privacyActive, surfaceAvailable, showing);
        if (shieldNeeded) {
            dismissPerformanceOverlayInternal();
            String message = privacyActive
                    ? getString(R.string.dock_privacy_shield_message)
                    : getString(R.string.dock_display_paused_message);
            showOrUpdatePrivacyShield(message);
            Log.i(TAG, "Privacy shield active reason=" + reason
                    + " surface=" + surfaceAvailable
                    + " presentationShowing=" + showing);
        } else {
            dismissPrivacyShieldInternal();
            if (presentationPrefConfig != null && presentationPrefConfig.enablePerfOverlay
                    && lastPerformanceText != null && !lastPerformanceText.isEmpty()) {
                showOrUpdatePerformanceOverlay(lastPerformanceText);
            } else {
                dismissPerformanceOverlayInternal();
            }
        }
        updateNotificationState();
    }

    private void showOrUpdatePrivacyShield(String message) {
        if (presentationDisplay == null) {
            return;
        }
        if (privacyShieldPresentation != null && !privacyShieldPresentation.isShowing()) {
            dismissPrivacyShieldInternal();
        }
        if (privacyShieldPresentation == null) {
            PrivacyShieldPresentation shield = new PrivacyShieldPresentation(this, presentationDisplay);
            shield.setMessage(message);
            if (!shield.showSafely()) {
                try {
                    shield.dismiss();
                } catch (RuntimeException ignored) {
                }
                return;
            }
            privacyShieldPresentation = shield;
        } else {
            privacyShieldPresentation.setMessage(message);
        }
    }

    private void dismissPrivacyShieldInternal() {
        if (privacyShieldPresentation != null) {
            try {
                privacyShieldPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
            privacyShieldPresentation = null;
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
            return;
        }
        if (presentationStateListener != null) {
            refreshPrivacyState("listener");
            // Always deliver the current state so a decoder created after the service
            // started still learns that rendering should be suspended.
            presentationStateListener.onPresentationPrivacyChanged(privacyActive);
        }
    }

    public void updatePerformanceOverlay(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        lastPerformanceText = text;
        if (privacyActive || (presentationPrefConfig != null && !presentationPrefConfig.enablePerfOverlay)) {
            return;
        }
        if (shouldShowPrivacyShield(privacyActive, hasUsableSurface(), isPresentationShowing())) {
            return;
        }
        showOrUpdatePerformanceOverlay(text);
    }

    private void showOrUpdatePerformanceOverlay(String text) {
        if (presentationDisplay == null || presentationPrefConfig == null
                || text == null || text.isEmpty()
                || !presentationPrefConfig.enablePerfOverlay) {
            return;
        }
        if (privacyShieldPresentation != null && privacyShieldPresentation.isShowing()) {
            return;
        }
        if (performanceOverlayPresentation != null && !performanceOverlayPresentation.isShowing()) {
            dismissPerformanceOverlayInternal();
        }
        if (performanceOverlayPresentation == null) {
            PerformanceOverlayPresentation overlay = new PerformanceOverlayPresentation(
                    this, presentationDisplay, presentationPrefConfig);
            overlay.setOverlayText(text);
            if (!overlay.showSafely()) {
                try {
                    overlay.dismiss();
                } catch (RuntimeException ignored) {
                }
                return;
            }
            performanceOverlayPresentation = overlay;
        } else {
            performanceOverlayPresentation.setOverlayText(text);
        }
    }

    private void dismissPerformanceOverlayInternal() {
        if (performanceOverlayPresentation != null) {
            try {
                performanceOverlayPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
            performanceOverlayPresentation = null;
        }
    }

    private void registerDisplayListener() {
        if (displayManager == null || displayListenerRegistered) {
            return;
        }
        displayListener = new DisplayManager.DisplayListener() {
            @Override
            public void onDisplayAdded(int displayId) {
                if (displayId == targetDisplayId) {
                    onDisplayAvailabilityChanged();
                }
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                if (displayId == targetDisplayId) {
                    Log.i(TAG, "External display removed id=" + displayId);
                }
            }

            @Override
            public void onDisplayChanged(int displayId) {
                if (displayId == targetDisplayId) {
                    onDisplayAvailabilityChanged();
                }
            }
        };
        try {
            displayManager.registerDisplayListener(displayListener, mainHandler);
            displayListenerRegistered = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to register display listener: " + e);
        }
    }

    private void unregisterDisplayListener() {
        if (displayManager != null && displayListener != null && displayListenerRegistered) {
            try {
                displayManager.unregisterDisplayListener(displayListener);
            } catch (RuntimeException ignored) {
            }
        }
        displayListenerRegistered = false;
        displayListener = null;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerScreenStateReceiver() {
        if (screenReceiverRegistered) {
            return;
        }
        screenStateReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                String action = intent != null ? intent.getAction() : null;
                refreshPrivacyState("screen:" + action);
            }
        };
        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenStateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(screenStateReceiver, filter);
            }
            screenReceiverRegistered = true;
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to register screen state receiver: " + e);
            screenStateReceiver = null;
        }
    }

    private void unregisterScreenStateReceiver() {
        if (screenStateReceiver != null && screenReceiverRegistered) {
            try {
                unregisterReceiver(screenStateReceiver);
            } catch (RuntimeException ignored) {
            }
        }
        screenReceiverRegistered = false;
        screenStateReceiver = null;
    }

    private Notification buildNotification(String text) {
        NotificationCompat.Builder builder = new NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle(getString(R.string.dock_notification_title))
                .setContentText(text)
                .setSmallIcon(R.drawable.app_icon)
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true);
        if (notificationPendingIntent != null) {
            builder.setContentIntent(notificationPendingIntent);
        }
        return builder.build();
    }

    private void updateNotificationState() {
        if (destroyed) {
            return;
        }
        String text;
        if (privacyActive) {
            text = getString(R.string.dock_notification_privacy_text);
        } else if (presentationAttached && !hasUsableSurface()) {
            text = getString(R.string.dock_notification_reconnecting_text);
        } else {
            text = getString(R.string.dock_notification_text);
        }
        if (text.equals(lastNotificationText)) {
            return;
        }
        lastNotificationText = text;
        try {
            NotificationManager notificationManager =
                    (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (notificationManager != null) {
                notificationManager.notify(NOTIFICATION_ID, buildNotification(text));
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to update notification: " + e);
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
        destroyed = true;
        presentationAttached = false;
        mainHandler.removeCallbacksAndMessages(null);
        presentationRecoveryRunnable = null;
        surfaceTimeoutRunnable = null;
        unregisterDisplayListener();
        unregisterScreenStateReceiver();
        dismissPrivacyShieldInternal();
        dismissPerformanceOverlayInternal();
        if (gamePresentation != null) {
            GamePresentation presentation = gamePresentation;
            gamePresentation = null;
            try {
                presentation.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        presentationDisplay = null;
        presentationPrefConfig = null;
        availableSurface = null;
        pendingSurfaceCallback = null;
        presentationStateListener = null;
        lastPerformanceText = null;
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
