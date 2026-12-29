package com.limelight.utils;

import android.annotation.SuppressLint;
import android.app.KeyguardManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStatsManager;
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

import java.util.Locale;

public class StreamPresentationService extends Service {
    private static final String TAG = "MoonlightExtDisplay";
    private static final String CHANNEL_ID = "stream_presentation_channel";
    private static final int NOTIFICATION_ID = 2;
    private static final long SURFACE_TIMEOUT_MS = 1200;
    private static final long DISPLAY_EVALUATION_DEBOUNCE_MS = 150;
    private static final long SENSITIVE_FOREGROUND_POLL_MS = 300;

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

    private int requestedDisplayId = Display.INVALID_DISPLAY;
    private int requestedDisplayModeId;
    private int targetDisplayId = Display.INVALID_DISPLAY;
    private boolean presentationAttached;
    private boolean destroyed;
    private boolean privacyActive;
    private boolean displayListenerRegistered;
    private boolean screenReceiverRegistered;
    private DisplayManager displayManager;
    private DisplayManager.DisplayListener displayListener;
    private BroadcastReceiver screenStateReceiver;
    private Runnable presentationRecoveryRunnable;
    private Runnable surfaceTimeoutRunnable;
    private Runnable displayEvaluationRunnable;
    private String pendingDisplayEvaluationReason;
    private int recoveryAttempts;
    private UsageStatsManager usageStatsManager;
    private boolean sensitiveForegroundActive;
    private String foregroundUsagePackage;
    private long lastUsageQueryEndMs;
    private Runnable sensitiveForegroundPollRunnable;

    public class LocalBinder extends Binder {
        public StreamPresentationService getService() {
            return StreamPresentationService.this;
        }
    }

    /**
     * Pure policy helper for unit tests: the external display is private when the
     * user has enabled the shield and either a sensitive authenticator/password-manager
     * or system permission/security screen is in front, the screen is off, or the
     * keyguard is showing. Ordinary app switches and notification shade gestures do
     * not trigger the shield.
     */
    public static boolean computePrivacyActive(boolean shieldEnabled,
                                               boolean sensitiveForeground,
                                               boolean screenInteractive,
                                               boolean keyguardLocked) {
        return shieldEnabled && (sensitiveForeground || !screenInteractive || keyguardLocked);
    }

    /**
     * Pure classifier for the foreground package reported by UsageStats. Only known
     * authenticator/password-manager/security-prompt packages are treated as sensitive;
     * launchers, browsers, notification shade (SystemUI) and ordinary apps stay visible.
     */
    static boolean isSensitiveForegroundPackage(String packageName) {
        if (packageName == null) {
            return false;
        }
        String pkg = packageName.toLowerCase(Locale.US);
        return pkg.contains("permissioncontroller")
                || pkg.contains("securitypermission")
                || pkg.contains("packageinstaller")
                || pkg.contains("authenticator")
                || pkg.contains("authy")
                || pkg.contains("aegis")
                || pkg.contains("bitwarden")
                || pkg.contains("1password")
                || pkg.contains("onepassword")
                || pkg.contains("keepass")
                || pkg.contains("lastpass")
                || pkg.contains("protonpass")
                || pkg.contains("proton.pass")
                || pkg.contains("dashlane")
                || pkg.contains("enpass")
                || pkg.contains("nordpass")
                || pkg.contains("samsungpass")
                || pkg.contains("twofas")
                || pkg.contains("ente.auth")
                || pkg.contains("freeotp")
                || pkg.contains("andotp")
                || pkg.contains("password")
                || pkg.contains("biometric")
                || pkg.contains("fingerprint")
                || pkg.contains("faceunlock");
    }

    /**
     * Pure policy helper for unit tests: the built-in presentation shield is needed
     * when privacy is active, and also while the video surface is being recreated
     * with privacy inactive so no intermediate mirrored frame can flash through.
     */
    public static boolean shouldShowEmbeddedShield(boolean privacyActive,
                                                   boolean surfaceAvailable) {
        return privacyActive || !surfaceAvailable;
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
        usageStatsManager = (UsageStatsManager) getSystemService(Context.USAGE_STATS_SERVICE);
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
        requestedDisplayId = displayId;
        requestedDisplayModeId = preferredDisplayModeId;
        targetDisplayId = displayId;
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
        Log.i(TAG, "Attaching GamePresentation to display id=" + displayId
                + " mode=" + preferredDisplayModeId);
        PreferenceConfiguration prefConfig = PreferenceConfiguration.readPreferences(this);
        if (prefConfig == null) {
            prefConfig = new PreferenceConfiguration();
        }
        presentationDisplay = targetDisplay;
        presentationPrefConfig = prefConfig;

        // Set the shield state before the first frame of the Presentation is created.
        refreshSensitiveForegroundFromUsage();
        boolean shieldEnabled = prefConfig.enableDockPrivacyShield;
        boolean desiredPrivacy = computeCurrentPrivacyDesired(shieldEnabled);
        boolean previousPrivacy = privacyActive;
        privacyActive = desiredPrivacy;
        if (desiredPrivacy != previousPrivacy) {
            Log.i(TAG, "Initial external display privacy=" + desiredPrivacy
                    + " sensitiveForeground=" + sensitiveForegroundActive
                    + " foregroundPackage=" + foregroundUsagePackage);
            // No listener is normally attached yet, but notify one if bind happened first.
            if (presentationStateListener != null) {
                presentationStateListener.onPresentationPrivacyChanged(privacyActive);
            }
        }

        if (!createAndShowPresentation(targetDisplay, prefConfig, preferredDisplayModeId)) {
            String detail = lastPresentationShowFailure;
            failPresentation("Cannot show Presentation on display id=" + displayId
                    + (detail != null ? ": " + detail : ""));
            return;
        }
        presentationAttached = true;
        LimeLog.info("StreamPresentationService attached Presentation to display id=" + displayId
                + " privacy=" + privacyActive);
        if (!privacyActive) {
            scheduleSurfaceTimeout();
        }
        startSensitiveForegroundPolling();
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

                    @Override
                    public void onPresentationStopped() {
                        if (holder[0] == null || holder[0] != gamePresentation) {
                            return;
                        }
                        handlePresentationStopped();
                    }
                },
                prefConfig,
                displayModeId);
        holder[0] = presentation;
        gamePresentation = presentation;
        presentation.setPrivacyMode(privacyActive);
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
        if (destroyed || surface == null || !surface.isValid()) {
            return;
        }
        availableSurface = surface;
        cancelSurfaceTimeout();
        cancelPresentationRecovery();
        recoveryAttempts = 0;
        Log.i(TAG, "Service: Presentation surface available privacy=" + privacyActive);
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
        if (destroyed) {
            return;
        }
        boolean hadSurface = availableSurface != null;
        availableSurface = null;
        cancelSurfaceTimeout();
        Log.i(TAG, "Service: Presentation surface destroyed (keeping session alive) privacy=" + privacyActive);
        if (hadSurface && presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }
        refreshPrivacyState("surface-destroyed");
        if (privacyActive) {
            // Expected while the built-in shield hides the StreamContainer.
            // If the shield presentation itself is gone, recovery will recreate it.
            if (!isPresentationShowing()) {
                schedulePresentationRecovery(200);
            }
        } else {
            // The same Presentation keeps its built-in paused shield while the
            // SurfaceView is recreated. Recovery only happens if it never returns.
            scheduleSurfaceTimeout();
        }
    }

    private void handlePresentationStopped() {
        if (destroyed) {
            return;
        }
        Log.w(TAG, "GamePresentation stopped by system; keeping dock session alive");
        boolean hadSurface = availableSurface != null;
        GamePresentation oldPresentation = gamePresentation;
        gamePresentation = null;
        availableSurface = null;
        cancelSurfaceTimeout();
        if (oldPresentation != null) {
            try {
                oldPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        if (hadSurface && presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }
        refreshPrivacyState("presentation-stopped");
        schedulePresentationRecovery(200);
    }

    private void schedulePresentationRecovery(long delayMs) {
        if (destroyed || !presentationAttached) {
            return;
        }
        if (privacyActive && isPresentationShowing()) {
            return;
        }
        if (!privacyActive && hasUsableSurface()) {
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
        if (privacyActive) {
            return;
        }
        cancelSurfaceTimeout();
        surfaceTimeoutRunnable = () -> {
            surfaceTimeoutRunnable = null;
            if (destroyed || !presentationAttached || privacyActive) {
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

    private void dismissGamePresentationSafely(boolean notifySurfaceLost) {
        GamePresentation oldPresentation = gamePresentation;
        gamePresentation = null;
        boolean hadSurface = availableSurface != null;
        availableSurface = null;
        cancelSurfaceTimeout();
        if (oldPresentation != null) {
            try {
                oldPresentation.dismiss();
            } catch (RuntimeException ignored) {
            }
        }
        if (notifySurfaceLost && hadSurface && presentationStateListener != null) {
            presentationStateListener.onPresentationSurfaceDestroyed();
        }
    }

    private boolean isExternalDisplay(Display display) {
        return display != null && display.getDisplayId() != Display.DEFAULT_DISPLAY;
    }

    private Display findBestExternalDisplay() {
        if (displayManager == null) {
            return null;
        }
        // Prefer the display currently hosting our Presentation so brief display
        // list churn does not move the window between two valid displays.
        if (gamePresentation != null && presentationDisplay != null) {
            Display current = displayManager.getDisplay(presentationDisplay.getDisplayId());
            if (isExternalDisplay(current)) {
                return current;
            }
        }
        if (targetDisplayId != Display.INVALID_DISPLAY
                && targetDisplayId != Display.DEFAULT_DISPLAY) {
            Display target = displayManager.getDisplay(targetDisplayId);
            if (isExternalDisplay(target)) {
                return target;
            }
        }
        Display fallback = null;
        try {
            Display[] presentationDisplays =
                    displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
            if (presentationDisplays != null) {
                for (Display display : presentationDisplays) {
                    if (!isExternalDisplay(display)) {
                        continue;
                    }
                    if (display.getState() == Display.STATE_ON) {
                        return display;
                    }
                    if (fallback == null) {
                        fallback = display;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        if (fallback != null) {
            return fallback;
        }
        Display best = null;
        int bestScore = -1;
        try {
            Display[] displays = displayManager.getDisplays();
            if (displays != null) {
                for (Display display : displays) {
                    if (!isExternalDisplay(display)) {
                        continue;
                    }
                    int score = 0;
                    boolean isPresentation =
                            (display.getFlags() & Display.FLAG_PRESENTATION) != 0;
                    boolean isOn = display.getState() == Display.STATE_ON;
                    if (isPresentation) score += 2;
                    if (isOn) score += 1;
                    if (score > bestScore) {
                        best = display;
                        bestScore = score;
                    }
                }
            }
        } catch (RuntimeException ignored) {
        }
        return best;
    }

    private String describeDisplay(Display display) {
        if (display == null) {
            return "none";
        }
        return "id=" + display.getDisplayId()
                + " state=" + display.getState()
                + " flags=0x" + Integer.toHexString(display.getFlags());
    }

    private void scheduleDisplayEvaluation(String reason) {
        if (destroyed || !presentationAttached) {
            return;
        }
        pendingDisplayEvaluationReason = reason;
        if (displayEvaluationRunnable != null) {
            mainHandler.removeCallbacks(displayEvaluationRunnable);
        }
        displayEvaluationRunnable = () -> {
            displayEvaluationRunnable = null;
            String currentReason = pendingDisplayEvaluationReason;
            pendingDisplayEvaluationReason = null;
            evaluateDisplays(currentReason != null ? currentReason : "display-event");
        };
        mainHandler.postDelayed(displayEvaluationRunnable, DISPLAY_EVALUATION_DEBOUNCE_MS);
    }

    private void evaluateDisplays(String reason) {
        if (destroyed || !presentationAttached) {
            return;
        }
        Display candidate = findBestExternalDisplay();
        Display current = gamePresentation != null ? presentationDisplay : null;
        boolean sameDisplay = candidate != null && gamePresentation != null
                && gamePresentation.isShowing() && current != null
                && candidate.getDisplayId() == current.getDisplayId();
        Log.i(TAG, "Display evaluation reason=" + reason
                + " candidate=" + describeDisplay(candidate)
                + " current=" + describeDisplay(current)
                + " privacy=" + privacyActive
                + " presenting=" + isPresentationShowing()
                + " surface=" + (availableSurface != null && availableSurface.isValid()));
        if (candidate == null) {
            if (gamePresentation != null) {
                Log.w(TAG, "No external display available; hiding Presentation but keeping session alive");
                cancelPresentationRecovery();
                dismissGamePresentationSafely(true);
            }
            cancelSurfaceTimeout();
            refreshPrivacyState("no-display");
            recoveryAttempts++;
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
            return;
        }
        if (sameDisplay) {
            presentationDisplay = candidate;
            if (privacyActive) {
                cancelSurfaceTimeout();
                cancelPresentationRecovery();
            } else if (!hasUsableSurface() && surfaceTimeoutRunnable == null) {
                scheduleSurfaceTimeout();
            }
            refreshPrivacyState("display-stable");
            return;
        }
        adoptDisplayAndCreate(candidate, reason);
    }

    private PreferenceConfiguration getOrCreatePrefConfig() {
        if (presentationPrefConfig == null) {
            presentationPrefConfig = PreferenceConfiguration.readPreferences(this);
            if (presentationPrefConfig == null) {
                presentationPrefConfig = new PreferenceConfiguration();
            }
        }
        return presentationPrefConfig;
    }

    private void adoptDisplayAndCreate(Display display, String reason) {
        int displayId = display.getDisplayId();
        Log.i(TAG, "Adopting external display id=" + displayId + " reason=" + reason);
        targetDisplayId = displayId;
        presentationDisplay = display;
        cancelDisplayEvaluationPending();
        cancelSurfaceTimeout();
        cancelPresentationRecovery();
        dismissGamePresentationSafely(true);
        int displayModeId = displayId == requestedDisplayId ? requestedDisplayModeId : 0;
        if (!createAndShowPresentation(display, getOrCreatePrefConfig(), displayModeId)) {
            recoveryAttempts++;
            Log.w(TAG, "Presentation show failed on display id=" + displayId
                    + ": " + lastPresentationShowFailure);
            refreshPrivacyState("show-failed");
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
            return;
        }
        recoveryAttempts = 0;
        Log.i(TAG, "Presentation shown on display id=" + displayId + " privacy=" + privacyActive);
        if (!privacyActive) {
            scheduleSurfaceTimeout();
        }
        refreshPrivacyState("presentation-shown");
    }

    private void cancelDisplayEvaluationPending() {
        if (displayEvaluationRunnable != null) {
            mainHandler.removeCallbacks(displayEvaluationRunnable);
            displayEvaluationRunnable = null;
        }
        pendingDisplayEvaluationReason = null;
    }

    private void attemptPresentationRecovery() {
        if (destroyed || !presentationAttached) {
            return;
        }
        if (privacyActive && isPresentationShowing()) {
            applyPrivacyToPresentation();
            refreshPrivacyState("recovery-shield");
            return;
        }
        if (!privacyActive && hasUsableSurface()) {
            refreshPrivacyState("recovery-noop");
            return;
        }
        Display display = findBestExternalDisplay();
        if (display == null) {
            recoveryAttempts++;
            Log.i(TAG, "Presentation recovery waiting for external display (attempt="
                    + recoveryAttempts + ")");
            if (gamePresentation != null) {
                dismissGamePresentationSafely(true);
            }
            refreshPrivacyState("recovery-no-display");
            schedulePresentationRecovery(recoveryBackoffMs(recoveryAttempts));
            return;
        }
        Log.i(TAG, "Recreating GamePresentation attempt=" + (recoveryAttempts + 1));
        adoptDisplayAndCreate(display, "recovery");
    }

    public void onDisplayAvailabilityChanged() {
        if (destroyed || !presentationAttached) {
            return;
        }
        Log.i(TAG, "Display availability changed");
        scheduleDisplayEvaluation("availability-changed");
        refreshPrivacyState("display-availability");
    }

    public void pollSensitiveForegroundNow() {
        if (destroyed) {
            return;
        }
        refreshSensitiveForegroundFromUsage();
        refreshPrivacyState("foreground-poll");
    }

    public boolean isPrivacyActive() {
        return privacyActive;
    }

    private boolean hasUsableSurface() {
        if (availableSurface == null || !availableSurface.isValid()) {
            return false;
        }
        if (displayManager != null && targetDisplayId != Display.INVALID_DISPLAY
                && displayManager.getDisplay(targetDisplayId) == null) {
            return false;
        }
        return gamePresentation != null && gamePresentation.isShowing();
    }

    private boolean isPresentationShowing() {
        return gamePresentation != null && gamePresentation.isShowing();
    }

    private boolean queryScreenInteractive() {
        boolean screenInteractive = true;
        try {
            PowerManager powerManager = (PowerManager) getSystemService(Context.POWER_SERVICE);
            if (powerManager != null) {
                screenInteractive = powerManager.isInteractive();
            }
        } catch (RuntimeException ignored) {
        }
        return screenInteractive;
    }

    private boolean queryKeyguardLocked() {
        boolean keyguardLocked = false;
        try {
            KeyguardManager keyguardManager =
                    (KeyguardManager) getSystemService(Context.KEYGUARD_SERVICE);
            if (keyguardManager != null) {
                keyguardLocked = keyguardManager.isKeyguardLocked();
            }
        } catch (RuntimeException ignored) {
        }
        return keyguardLocked;
    }

    private boolean computeCurrentPrivacyDesired(boolean shieldEnabled) {
        return computePrivacyActive(
                shieldEnabled,
                sensitiveForegroundActive,
                queryScreenInteractive(),
                queryKeyguardLocked());
    }

    private void startSensitiveForegroundPolling() {
        if (sensitiveForegroundPollRunnable == null) {
            sensitiveForegroundPollRunnable = new Runnable() {
                @Override
                public void run() {
                    if (destroyed || !presentationAttached) {
                        return;
                    }
                    refreshSensitiveForegroundFromUsage();
                    refreshPrivacyState("foreground-poll");
                    mainHandler.postDelayed(this, SENSITIVE_FOREGROUND_POLL_MS);
                }
            };
        }
        mainHandler.removeCallbacks(sensitiveForegroundPollRunnable);
        mainHandler.postDelayed(sensitiveForegroundPollRunnable, SENSITIVE_FOREGROUND_POLL_MS);
    }

    /**
     * Reads recent ACTIVITY_RESUMED usage events incrementally. If Usage access is not
     * granted the query simply returns no events and only lock-screen privacy applies.
     */
    private void refreshSensitiveForegroundFromUsage() {
        if (usageStatsManager == null) {
            return;
        }
        long now = System.currentTimeMillis();
        long begin = lastUsageQueryEndMs == 0L
                ? now - 60_000L
                : Math.max(0L, lastUsageQueryEndMs - 1500L);
        try {
            UsageEvents events = usageStatsManager.queryEvents(begin, now);
            if (events != null) {
                UsageEvents.Event event = new UsageEvents.Event();
                long latestResume = -1L;
                String latestPackage = null;
                while (events.hasNextEvent()) {
                    events.getNextEvent(event);
                    if (event.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                        if (event.getTimeStamp() >= latestResume) {
                            latestResume = event.getTimeStamp();
                            latestPackage = event.getPackageName();
                        }
                    }
                }
                if (latestPackage != null && !latestPackage.isEmpty()) {
                    foregroundUsagePackage = latestPackage;
                }
            }
        } catch (RuntimeException e) {
            Log.w(TAG, "Unable to query foreground usage: " + e);
        }
        lastUsageQueryEndMs = now;
        boolean sensitive = isSensitiveForegroundPackage(foregroundUsagePackage);
        if (sensitive != sensitiveForegroundActive) {
            sensitiveForegroundActive = sensitive;
            Log.i(TAG, "Sensitive foreground package=" + foregroundUsagePackage
                    + " sensitive=" + sensitive);
        }
    }

    private void applyPrivacyToPresentation() {
        if (gamePresentation != null) {
            gamePresentation.setPrivacyMode(privacyActive);
        }
    }

    private void refreshPrivacyState(String reason) {
        if (destroyed) {
            return;
        }
        boolean shieldEnabled = presentationPrefConfig != null
                && presentationPrefConfig.enableDockPrivacyShield;
        boolean screenInteractive = queryScreenInteractive();
        boolean keyguardLocked = queryKeyguardLocked();
        boolean nextPrivacy = computePrivacyActive(
                shieldEnabled, sensitiveForegroundActive, screenInteractive, keyguardLocked);
        boolean privacyChanged = nextPrivacy != privacyActive;
        if (privacyChanged) {
            privacyActive = nextPrivacy;
            Log.i(TAG, "External display privacy=" + privacyActive
                    + " reason=" + reason
                    + " sensitiveForeground=" + sensitiveForegroundActive
                    + " foregroundPackage=" + foregroundUsagePackage
                    + " interactive=" + screenInteractive
                    + " keyguard=" + keyguardLocked);
            if (presentationStateListener != null) {
                presentationStateListener.onPresentationPrivacyChanged(privacyActive);
            }
        }
        applyPrivacyToPresentation();

        if (privacyChanged) {
            if (privacyActive) {
                cancelSurfaceTimeout();
                if (isPresentationShowing()) {
                    cancelPresentationRecovery();
                }
            } else if (!hasUsableSurface()) {
                if (surfaceTimeoutRunnable == null) {
                    scheduleSurfaceTimeout();
                }
            }
        }

        if (presentationAttached && gamePresentation == null) {
            schedulePresentationRecovery(recoveryBackoffMs(Math.max(1, recoveryAttempts)));
        }

        applyPresentationLayers(reason);
    }

    private void applyPresentationLayers(String reason) {
        boolean usable = hasUsableSurface();
        boolean showing = isPresentationShowing();
        if (privacyActive || !showing || !usable) {
            dismissPerformanceOverlayInternal();
        } else if (presentationPrefConfig != null && presentationPrefConfig.enablePerfOverlay
                && lastPerformanceText != null && !lastPerformanceText.isEmpty()) {
            showOrUpdatePerformanceOverlay(lastPerformanceText);
        } else {
            dismissPerformanceOverlayInternal();
        }
        updateNotificationState();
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
        if (privacyActive || presentationPrefConfig == null
                || !presentationPrefConfig.enablePerfOverlay) {
            return;
        }
        if (!hasUsableSurface()) {
            return;
        }
        showOrUpdatePerformanceOverlay(text);
    }

    private void showOrUpdatePerformanceOverlay(String text) {
        if (presentationDisplay == null || presentationPrefConfig == null
                || text == null || text.isEmpty()
                || !presentationPrefConfig.enablePerfOverlay
                || privacyActive || !hasUsableSurface()) {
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
                Log.i(TAG, "Display added id=" + displayId);
                if (presentationAttached) {
                    scheduleDisplayEvaluation("added:" + displayId);
                }
            }

            @Override
            public void onDisplayRemoved(int displayId) {
                Log.i(TAG, "Display removed id=" + displayId);
                if (presentationAttached) {
                    scheduleDisplayEvaluation("removed:" + displayId);
                }
            }

            @Override
            public void onDisplayChanged(int displayId) {
                if (displayId != Display.DEFAULT_DISPLAY && presentationAttached) {
                    scheduleDisplayEvaluation("changed:" + displayId);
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
        cancelDisplayEvaluationPending();
        mainHandler.removeCallbacksAndMessages(null);
        presentationRecoveryRunnable = null;
        surfaceTimeoutRunnable = null;
        displayEvaluationRunnable = null;
        sensitiveForegroundPollRunnable = null;
        unregisterDisplayListener();
        unregisterScreenStateReceiver();
        dismissPerformanceOverlayInternal();
        dismissGamePresentationSafely(false);
        presentationDisplay = null;
        presentationPrefConfig = null;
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
