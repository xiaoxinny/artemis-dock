package com.limelight.utils;

import static com.limelight.StartExternalDisplayControlReceiver.requestFocusToGameActivity;
import static com.limelight.StartExternalDisplayControlReceiver.requestFocusToExternalDisplayControl;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.ActivityManager;
import android.app.ActivityOptions;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.hardware.display.DisplayManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.content.res.AppCompatResources;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.limelight.BuildConfig;
import com.limelight.Game;
import com.limelight.GameMenu;
import com.limelight.LimeLog;
import com.limelight.R;
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardLayoutController;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.ExternalControllerView;

/**
 * A standalone Activity providing a full-screen touchpad controller for the secondary display.
 * It creates its own UI programmatically and hosts the GameMenu for in-game options.
 */
public class ExternalDisplayControlActivity extends AppCompatActivity implements View.OnKeyListener, KeyBoardLayoutController.ViewCallbacks {

    public static String EXTRA_LAUNCH_INTENT = "launchIntent";

    @SuppressLint("StaticFieldLeak")
    public static ExternalDisplayControlActivity instance;

    public enum PresentationState {
        IDLE,
        LAUNCHING_GAME,
        WAITING_FOR_CONTROLLER_FOCUS,
        CONTROLLER_ACTIVE,
        ENDING
    }

    public enum PresentationEndReason {
        USER_CLOSE,
        USER_LEFT,
        CONTROLLER_DESTROYED,
        DISPLAY_REMOVED,
        FOCUS_TIMEOUT,
        CONNECTION_ERROR
    }

    private PreferenceConfiguration prefConfig;

    private ExternalControllerView rootLayout;
    private KeyBoardLayoutController keyBoardLayoutController;
    private TextView statusTitleView;
    private TextView statusSubtitleView;
    private GradientDrawable statusDotDrawable;
    private TextView softKeyboardButton;
    private TextView fullKeyboardButton;
    private TextView performanceStatsView;
    private AlertDialog exitDialog;

    private static final int STATUS_COLOR_CONNECTING = 0xFFF5B942;
    private static final int STATUS_COLOR_ACTIVE = 0xFF3DDC97;
    private static final int STATUS_COLOR_ENDING = 0xFFE5484D;
    private static final int STATUS_COLOR_IDLE = 0xFF8A97A8;

    private boolean isKeyboardVisible = false;
    private boolean isImeVisible = false;
    private boolean isFullKeyboardVisible = false;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private int failCount = 0;
    private boolean pendingGameLaunch;
    private boolean finishingFromGame;
    private PresentationState presentationState = PresentationState.IDLE;
    private Runnable dimScreenRunnable;
    private boolean controllerWindowFocused;
    private boolean activityResumed;
    private float originalBrightness = -1f; // -1 = use system default
    private static final int INACTIVITY_TIMEOUT_MS = 10_000;

    private GameMenu gameMenu;

    // --- Static Methods for External Control ---

    public static void closeExternalDisplayControl() {
        if (instance != null) {
            Game game = Game.instance;
            if (game != null && game.isInPresentationMode()) {
                instance.requestPresentationEnd(PresentationEndReason.USER_CLOSE);
            }
            else {
                instance.finish();
            }
        }
    }

    public static boolean isPresentationStateAlive(PresentationState state) {
        return state == PresentationState.LAUNCHING_GAME
                || state == PresentationState.WAITING_FOR_CONTROLLER_FOCUS
                || state == PresentationState.CONTROLLER_ACTIVE;
    }

    public static boolean shouldKeepPresentationAlive(PresentationState state,
                                                      boolean controllerAvailable) {
        return controllerAvailable && isPresentationStateAlive(state);
    }

    public static boolean shouldKeepPresentationOnControllerStop(PresentationState state) {
        return isPresentationStateAlive(state);
    }

    public static boolean shouldShowExitConfirmation(PresentationState state) {
        return isPresentationStateAlive(state);
    }

    public static boolean isRemoteInputActive(boolean inputGrabbed, boolean windowFocused) {
        return inputGrabbed && windowFocused;
    }

    /**
     * The dock controller is private (external display should be blanked) whenever the
     * controller Activity is paused/stopped (another app or the lock screen is in front)
     * or it is resumed but lost window focus to a system prompt, biometric dialog, or
     * another window. Our own exit/menu dialogs are allowed while they hold focus.
     */
    public static boolean computeControllerPrivacyActive(boolean activityResumed,
                                                         boolean windowFocused,
                                                         boolean internalDialogVisible) {
        return !activityResumed || (!windowFocused && !internalDialogVisible);
    }

    private boolean isInternalDialogVisible() {
        return (exitDialog != null && exitDialog.isShowing())
                || (gameMenu != null && gameMenu.isMenuOpen());
    }

    private void updateDockPrivacyState() {
        Game game = Game.instance;
        if (game == null) {
            return;
        }
        game.setDockControllerPrivacyActive(computeControllerPrivacyActive(
                activityResumed, controllerWindowFocused, isInternalDialogVisible()));
    }

    public static boolean shouldEndPresentationOnControllerDestroy(PresentationState state,
                                                                    boolean changingConfigurations,
                                                                    boolean finishingFromGame) {
        return isPresentationStateAlive(state)
                && !changingConfigurations
                && !finishingFromGame;
    }

    public static boolean shouldEndPresentationOnControllerTeardown(PresentationState state,
                                                                    boolean changingConfigurations,
                                                                    boolean finishingFromGame,
                                                                    boolean controllerFinishing) {
        // Never tear down a live presentation just because the controller Activity
        // is being finished/destroyed. ColorOS may finish a backgrounded controller
        // when another app, a permission prompt, biometric dialog, or lock screen
        // takes over. Explicit exits (Exit button, game disconnect, user close) call
        // requestPresentationEnd()/endExternalPresentationSession() directly.
        return false;
    }

    public static boolean shouldKeepPresentationAlive() {
        return instance != null
                && shouldKeepPresentationAlive(instance.presentationState, true);
    }

    public static boolean isPresentationControllerActive() {
        return instance != null
                && instance.presentationState == PresentationState.CONTROLLER_ACTIVE
                && instance.hasWindowFocus();
    }

    public static boolean requestPresentationControllerTakeover(Game game) {
        return instance != null && instance.requestControllerTakeover(game);
    }

    /**
     * If a dock presentation session is still alive, bring its controller back to the
     * foreground while keeping the resumed activity in the task/back stack so the host
     * and session lists are available again after the session ends. Returns true when
     * the caller should stop resuming.
     */
    public static boolean returnToActivePresentationController(Activity activity) {
        Game game = Game.instance;
        if (activity == null || game == null || game.isFinishing() || game.isDestroyed()
                || !game.isInPresentationMode()) {
            return false;
        }
        boolean controllerExists = instance != null
                && !instance.isFinishing() && !instance.isDestroyed();
        if (controllerExists) {
            if (!requestPresentationControllerTakeover(game)) {
                return false;
            }
        } else if (shouldLaunchControllerFromGame(
                game.isInPresentationMode(),
                game.isFinishing() || game.isDestroyed(),
                false,
                PresentationState.IDLE)) {
            if (!requestFocusToExternalDisplayControl(game)) {
                return false;
            }
        } else {
            return false;
        }
        Display secondary = ServerHelper.getSecondaryDisplay(activity);
        if (secondary != null) {
            ServerHelper.markDockLaunchGuard(activity, secondary.getDisplayId());
        }
        LimeLog.info("Returning to active dock controller from "
                + activity.getClass().getSimpleName());
        return true;
    }

    /**
     * Called from Game.onResume() in Presentation mode. When the Game Activity is
     * resumed while the dock controller exists in the background (including while it
     * is still launching the stream or waiting for focus), bring the controller back
     * to the foreground instead of leaving the stream startup blocked on the
     * controller privacy gate.
     */
    public static boolean reclaimControllerFromGame(Game game) {
        if (game == null || !game.isInPresentationMode()
                || game.isFinishing() || game.isDestroyed()) {
            return false;
        }
        boolean controllerExists = instance != null
                && !instance.isFinishing() && !instance.isDestroyed();
        PresentationState state = controllerExists
                ? instance.presentationState : PresentationState.IDLE;
        if (!shouldLaunchControllerFromGame(
                game.isInPresentationMode(),
                game.isFinishing() || game.isDestroyed(),
                controllerExists,
                state)) {
            return false;
        }
        boolean requested = requestFocusToExternalDisplayControl(game);
        if (requested) {
            LimeLog.info(controllerExists
                    ? "Returning to dock controller from Game state=" + state
                    : "Recreating dock controller from Game resume");
        }
        return requested;
    }

    public static boolean shouldReturnGameToActiveController(boolean inPresentationMode,
                                                      boolean gameFinishingOrDestroyed,
                                                      boolean controllerExists,
                                                      PresentationState state) {
        return inPresentationMode
                && !gameFinishingOrDestroyed
                && controllerExists
                && state == PresentationState.CONTROLLER_ACTIVE;
    }

    public static boolean shouldLaunchControllerFromGame(boolean inPresentationMode,
                                                         boolean gameFinishingOrDestroyed,
                                                         boolean controllerExists,
                                                         PresentationState state) {
        // During startup the controller exists in LAUNCHING_GAME/WAITING_FOR_CONTROLLER_FOCUS
        // while it is paused behind the newly launched Game activity. It must be brought
        // back to the foreground so the privacy gate can open and the Presentation surface
        // can be created for the stream to start.
        return inPresentationMode
                && !gameFinishingOrDestroyed
                && (!controllerExists || state != PresentationState.ENDING);
    }

    public static void onGameInputGrabChanged(boolean grabbed) {
        if (instance != null) {
            instance.runOnUiThread(instance::updateDockChrome);
        }
    }

    public static void finishForPresentationEnd(PresentationEndReason reason) {
        if (instance != null) {
            instance.finishFromGame(reason);
        }
    }

    public static boolean shouldRequestGameFocusForControllerInput(boolean gameAvailable,
                                                                   boolean inPresentationMode,
                                                                   int deviceId) {
        return gameAvailable && !inPresentationMode && deviceId >= 0;
    }

    public static boolean forwardControllerKeyEvent(Game game, KeyEvent event) {
        if (game == null || event == null) {
            return false;
        }

        switch (event.getAction()) {
            case KeyEvent.ACTION_DOWN:
                return game.handleKeyDown(event);
            case KeyEvent.ACTION_UP:
                return game.handleKeyUp(event);
            case KeyEvent.ACTION_MULTIPLE:
                return game.handleKeyMultiple(event);
            default:
                return false;
        }
    }

    public static boolean forwardControllerTouchEvent(Game game, View view, MotionEvent event) {
        return game != null && event != null && game.handleMotionEvent(view, event);
    }

    public static boolean shouldFinishWhenGameUnavailable(boolean pendingGameLaunch,
                                                          boolean gameAvailable) {
        return !pendingGameLaunch && !gameAvailable;
    }

    public static boolean shouldActivatePresentationController(PresentationState state,
                                                               boolean gameAvailable,
                                                               boolean inPresentationMode,
                                                               boolean rootAttached,
                                                               boolean windowFocused) {
        return (state == PresentationState.WAITING_FOR_CONTROLLER_FOCUS
                || state == PresentationState.CONTROLLER_ACTIVE)
                && gameAvailable
                && inPresentationMode
                && rootAttached
                && windowFocused;
    }

    public static void toggleKeyboard() {
        if (instance != null) {
            instance._toggleKeyboard();
        }
    }

    public static void toggleFullKeyboard() {
        if (instance != null) {
            instance._toggleFullKeyboard();
        }
    }

    public static void toggleGameMenu() {
        if (instance != null) {
            instance.showGameMenu();
        }
    }

    public static void updateControllerPerformanceOverlay(String text) {
        if (instance != null) {
            instance.updatePerformanceOverlay(text);
        }
    }

    private void updatePerformanceOverlay(String text) {
        if (performanceStatsView == null) {
            return;
        }
        if (prefConfig == null || !prefConfig.enablePerfOverlay
                || text == null || text.isEmpty()) {
            performanceStatsView.setVisibility(View.GONE);
            return;
        }
        performanceStatsView.setText(text);
        performanceStatsView.setVisibility(View.VISIBLE);
    }

    // --- Activity Lifecycle ---

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        instance = this;
        DockTaskHelper.excludeOwnTaskFromRecents(this);
        prefConfig = PreferenceConfiguration.readPreferences(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        updateDockPrivacyState();

        if (!handleLaunchIntent(getIntent()) && !isGameInstanceAvailable()) {
            finish();
            return;
        }

        initViews();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleLaunchIntent(intent);
        activatePresentationControllerIfReady();
    }

    private boolean handleLaunchIntent(Intent intent) {
        if (isGameInstanceAvailable()) {
            if (Game.instance.isInPresentationMode() && presentationState == PresentationState.IDLE) {
                presentationState = PresentationState.WAITING_FOR_CONTROLLER_FOCUS;
            } else if (!Game.instance.isInPresentationMode()) {
                presentationState = PresentationState.IDLE;
            }
            return false;
        }

        Intent gameIntent = intent.getParcelableExtra(EXTRA_LAUNCH_INTENT);
        if (gameIntent == null) {
            return false;
        }

        pendingGameLaunch = true;
        finishingFromGame = false;
        presentationState = PresentationState.LAUNCHING_GAME;
        int requestedDisplayId = gameIntent.getIntExtra(Game.EXTRA_DISPLAY_ID, Display.INVALID_DISPLAY);
        int selectedDisplayId = gameIntent.getIntExtra(
                Game.EXTRA_PRESENTATION_DISPLAY_ID, requestedDisplayId);
        Display secondaryDisplay = getDisplayById(selectedDisplayId);
        if (secondaryDisplay != null) {
            Toast.makeText(this,
                    getString(R.string.external_display_info,
                            secondaryDisplay.getMode().getPhysicalWidth(),
                            secondaryDisplay.getMode().getPhysicalHeight(),
                            secondaryDisplay.getMode().getRefreshRate()),
                    Toast.LENGTH_LONG).show();

            boolean launched = startGameWithPresentationFallback(
                    gameIntent, secondaryDisplay, selectedDisplayId);
            if (!launched) {
                presentationState = PresentationState.ENDING;
                finish();
            }
        } else {
            presentationState = PresentationState.ENDING;
            LimeLog.warning("External display launch requested=" + selectedDisplayId
                    + " actual=deferred requestedPath=abort fallbackReason=target-unavailable");
            finish();
        }

        return true;
    }

    private Display getDisplayById(int displayId) {
        if (displayId == Display.INVALID_DISPLAY) {
            return null;
        }

        DisplayManager displayManager = getSystemService(DisplayManager.class);
        return displayManager != null ? displayManager.getDisplay(displayId) : null;
    }

    static boolean shouldAttemptDirectExternalLaunch(int sdkInt,
                                                     boolean supportsSecondaryActivities,
                                                     boolean targetExists,
                                                     boolean startAllowed,
                                                     boolean hasPresentationTarget) {
        return sdkInt >= Build.VERSION_CODES.R
                && supportsSecondaryActivities
                && targetExists
                && startAllowed
                && !hasPresentationTarget;
    }

    static Intent createPresentationFallbackIntent(Intent sourceIntent, int displayId,
                                                   String fallbackReason) {
        Intent fallbackIntent = new Intent(sourceIntent);
        fallbackIntent.putExtra(Game.EXTRA_DISPLAY_ID, Display.DEFAULT_DISPLAY);
        fallbackIntent.putExtra(Game.EXTRA_PRESENTATION_DISPLAY_ID, displayId);
        fallbackIntent.putExtra(Game.EXTRA_EXTERNAL_DISPLAY_FALLBACK_REASON, fallbackReason);
        return fallbackIntent;
    }

    static Bundle createDirectExternalLaunchOptions(int displayId) {
        return ActivityOptions.makeBasic().setLaunchDisplayId(displayId).toBundle();
    }

    private boolean startGameWithPresentationFallback(Intent sourceIntent,
                                                      Display secondaryDisplay,
                                                      int selectedDisplayId) {
        int requestedDisplayId = sourceIntent.getIntExtra(Game.EXTRA_DISPLAY_ID, Display.INVALID_DISPLAY);
        boolean hasPresentationTarget = sourceIntent.hasExtra(Game.EXTRA_PRESENTATION_DISPLAY_ID);
        boolean supportsSecondaryActivities = getPackageManager().hasSystemFeature(
                PackageManager.FEATURE_ACTIVITIES_ON_SECONDARY_DISPLAYS);
        boolean startAllowed = false;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R && secondaryDisplay != null) {
            startAllowed = isActivityStartAllowedOnDisplay(secondaryDisplay.getDisplayId(), sourceIntent);
        }

        String fallbackReason = null;
        if (shouldAttemptDirectExternalLaunch(
                Build.VERSION.SDK_INT,
                supportsSecondaryActivities,
                secondaryDisplay != null,
                startAllowed,
                hasPresentationTarget)) {
            try {
                startActivity(new Intent(sourceIntent),
                        createDirectExternalLaunchOptions(requestedDisplayId));
                LimeLog.info("External display launch requested=" + requestedDisplayId
                        + " actual=deferred"
                        + " requestedPath=direct");
                return true;
            } catch (RuntimeException e) {
                fallbackReason = "launch-exception";
                LimeLog.warning("External display launch requested=" + requestedDisplayId
                        + " actual=deferred"
                        + " requestedPath=direct fallbackReason=launch-exception exception=" + e);
            }
        }

        if (fallbackReason == null) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || !supportsSecondaryActivities) {
                fallbackReason = "not-supported";
            } else if (hasPresentationTarget) {
                fallbackReason = "display-mismatch";
            } else {
                fallbackReason = "not-allowed";
            }
        }

        Intent fallbackIntent = createPresentationFallbackIntent(sourceIntent, selectedDisplayId,
                fallbackReason);
        try {
            startActivity(fallbackIntent);
            LimeLog.info("External display launch requested=" + selectedDisplayId
                    + " actual=deferred"
                    + " requestedPath=presentation fallbackReason=" + fallbackReason);
            return true;
        } catch (RuntimeException e) {
            LimeLog.warning("External display launch requested=" + selectedDisplayId
                    + " actual=deferred"
                    + " requestedPath=presentation fallbackReason=" + fallbackReason
                    + " exception=" + e);
            return false;
        }
    }

    boolean isActivityStartAllowedOnDisplay(int displayId, Intent gameIntent) {
        ActivityManager activityManager = getSystemService(ActivityManager.class);
        return activityManager != null && activityManager.isActivityStartAllowedOnDisplay(
                this, displayId, gameIntent);
    }

    static PresentationState resolvePresentationStateAfterGameInit(PresentationState currentState,
                                                                   boolean inPresentationMode) {
        return inPresentationMode ? currentState : PresentationState.IDLE;
    }

    PresentationState onGameReadyForController(Game game) {
        presentationState = resolvePresentationStateAfterGameInit(
                presentationState, game.isInPresentationMode());
        if (presentationState == PresentationState.IDLE) {
            requestGameFocus();
        }
        updateDockPrivacyState();
        return presentationState;
    }

    void requestGameFocus() {
        requestFocusToGameActivity(false);
    }

    private void initViews() {
        if (Game.instance == null) {
            if (failCount > 10) {
                pendingGameLaunch = false;
                presentationState = PresentationState.ENDING;
                Toast.makeText(this, getString(R.string.no_game_instance), Toast.LENGTH_LONG).show();
                finish();
                return;
            }
            // Wait for the intent to get started
            handler.postDelayed(this::initViews, 500);
            failCount++;
            return;
        }

        pendingGameLaunch = false;
        failCount = 0;
        onGameReadyForController(Game.instance);

        WindowInsetsControllerCompat windowInsetsController = WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());

        windowInsetsController.setSystemBarsBehavior(
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        );

        windowInsetsController.hide(WindowInsetsCompat.Type.systemBars());
        windowInsetsController.hide(WindowInsetsCompat.Type.navigationBars());

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(getWindow().getDecorView(), (v, insets) -> {
                isImeVisible = insets.isVisible(WindowInsetsCompat.Type.ime());
                isFullKeyboardVisible = keyBoardLayoutController != null
                        && keyBoardLayoutController.isKeyboardVisible();
                updateKeyboardVisibility(isImeVisible || isFullKeyboardVisible);
                return androidx.core.view.ViewCompat.onApplyWindowInsets(v, insets);
            });
        }

        initializeComponents();
        createProgrammaticUI();
        initTouchEventHandling();
        setupInactivityTimeoutForBrightness();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void initTouchEventHandling() {
        // Intercept touch events on root layout
        rootLayout.setOnTouchListener((v, event) -> {
            handleUserActivity();
            forwardControllerTouchEvent(Game.instance, v, event);
            return true;
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        DockTaskHelper.excludeOwnTaskFromRecents(this);
        restoreBrightnessIfNeeded();
        activatePresentationControllerIfReady();
        updateDockChrome();
        if (hasWindowFocus()) {
            controllerWindowFocused = true;
            resetInactivityTimer();
        }
        updateDockPrivacyState();
        if (!pendingGameLaunch && !isGameInstanceAvailable() && gameMenu != null) {
            finish();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        activityResumed = false;
        controllerWindowFocused = false;
        if (dimScreenRunnable != null) {
            handler.removeCallbacks(dimScreenRunnable);
        }
        restoreBrightnessIfNeeded();
        updateDockPrivacyState();
        if (!pendingGameLaunch && !isGameInstanceAvailable()) {
            finish();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (shouldKeepPresentationOnControllerStop(presentationState)) {
            LimeLog.info("Presentation controller stopped; keeping presentation alive");
        }
        updateDockPrivacyState();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (exitDialog != null && exitDialog.isShowing()) {
            exitDialog.dismiss();
        }
        activityResumed = false;
        controllerWindowFocused = false;
        updateDockPrivacyState();
        boolean controllerFinishing = isFinishing();
        LimeLog.info("Presentation controller onDestroy state=" + presentationState
                + " finishing=" + controllerFinishing
                + " changingConfigurations=" + isChangingConfigurations()
                + " finishingFromGame=" + finishingFromGame
                + " keepingPresentationAlive");
        if (shouldEndPresentationOnControllerTeardown(
                presentationState,
                isChangingConfigurations(),
                finishingFromGame,
                controllerFinishing)) {
            // Intentionally unreachable; retained for compatibility with lifecycle tests.
            requestPresentationEnd(PresentationEndReason.CONTROLLER_DESTROYED);
        }
        if (instance == this) {
            instance = null;
        }
        super.onDestroy();
    }

    @Override
    public void onKeyboardControllerVisibilityChange(boolean visible) {
        isFullKeyboardVisible = visible;
        updateKeyboardVisibility(isImeVisible || visible);
    }

    @SuppressLint("ClickableViewAccessibility")
    private void setupInactivityTimeoutForBrightness() {
        // Save the original brightness
        WindowManager.LayoutParams layout = getWindow().getAttributes();
        originalBrightness = layout.screenBrightness;

        // Runnable to dim screen (only while the controller is actually focused)
        dimScreenRunnable = () -> {
            if (!shouldScheduleInactivityDim(controllerWindowFocused, isKeyboardVisible)
                    || isFinishing()) {
                return;
            }
            WindowManager.LayoutParams l = getWindow().getAttributes();
            l.screenBrightness = 0.0f;
            getWindow().setAttributes(l);
        };

        // Start the timer
        resetInactivityTimer();
    }

    private void updateKeyboardVisibility(boolean visible) {
        if (isKeyboardVisible != visible) {
            isKeyboardVisible = visible;
            if (isKeyboardVisible) {
                // Keyboard is visible, so prevent screen dimming
                if (dimScreenRunnable != null) {
                    handler.removeCallbacks(dimScreenRunnable);
                }
                // and restore brightness
                restoreBrightnessIfNeeded();
            } else {
                // Keyboard is hidden, so resume inactivity timer
                resetInactivityTimer();
            }
        }
        updateDockChrome();
    }

    private void restoreBrightnessIfNeeded() {
        WindowManager.LayoutParams l = getWindow().getAttributes();
        if (l.screenBrightness == 0.0f) {
            l.screenBrightness = originalBrightness;
            getWindow().setAttributes(l);
        }
    }

    private void handleUserActivity() {
        // Restore brightness if dimmed
        restoreBrightnessIfNeeded();
        resetInactivityTimer();
    }

    private void resetInactivityTimer() {
        if (dimScreenRunnable == null) {
            return;
        }
        handler.removeCallbacks(dimScreenRunnable);
        if (shouldScheduleInactivityDim(controllerWindowFocused, isKeyboardVisible)) {
            handler.postDelayed(dimScreenRunnable, INACTIVITY_TIMEOUT_MS);
        }
    }

    public static boolean shouldScheduleInactivityDim(boolean windowFocused, boolean keyboardVisible) {
        return windowFocused && !keyboardVisible;
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        controllerWindowFocused = hasFocus;
        if (hasFocus) {
            restoreBrightnessIfNeeded();
            resetInactivityTimer();
        } else {
            if (dimScreenRunnable != null) {
                handler.removeCallbacks(dimScreenRunnable);
            }
            restoreBrightnessIfNeeded();
        }
        Game game = Game.instance;
        if (game != null) {
            if (game.isInPresentationMode()) {
                if (hasFocus) {
                    activatePresentationControllerIfReady();
                }
                else if (presentationState == PresentationState.CONTROLLER_ACTIVE) {
                    game.onPresentationControllerWindowFocusChanged(false);
                    game.setMetaKeyCaptureState(getComponentName(), false);
                }
                updateDockChrome();
            } else {
                game.handleFocusChange(hasFocus);
            }
            updateDockPrivacyState();
        } else if (shouldFinishWhenGameUnavailable(pendingGameLaunch, false)) {
            finish();
        }
    }

    @Override
    public void onBackPressed() {
        if (Game.instance != null && Game.instance.isKeyboardLayoutVisible()) {
            toggleFullKeyboard();
        } else if (gameMenu != null && !gameMenu.isMenuOpen() && Game.instance != null)
            Game.instance.onBackPressed();
        else {
            super.onBackPressed();
        }
    }

    // --- Initialization and UI Creation ---

    /**
     * Checks if the static Game.instance is alive. If not, finishes this Activity.
     */
    private boolean isGameInstanceAvailable() {
        return Game.instance != null && !Game.instance.isFinishing() && !Game.instance.isDestroyed();
    }

    /**
     * Initializes core components needed for this controller Activity.
     */
    private void initializeComponents() {
        this.gameMenu = new GameMenu(Game.instance, instance);
    }

    private void logGenericMotionForwarding(String boundary, MotionEvent event) {
        if (!BuildConfig.DEBUG || event == null) {
            return;
        }

        android.util.Log.i("MoonlightInput", boundary
                + " action=" + MotionEvent.actionToString(event.getActionMasked())
                + " source=0x" + Integer.toHexString(event.getSource()));
    }

    private void logKeyForwarding(String boundary, KeyEvent event, Game game, boolean consumed) {
        if (!BuildConfig.DEBUG || event == null) {
            return;
        }

        android.util.Log.i("MoonlightInput", boundary
                + " action=" + keyActionToString(event.getAction())
                + " keyCode=" + KeyEvent.keyCodeToString(event.getKeyCode())
                + " scanCode=" + event.getScanCode()
                + " source=0x" + Integer.toHexString(event.getSource())
                + " deviceId=" + event.getDeviceId()
                + " grabbed=" + (game != null && game.isInputGrabbed())
                + " consumed=" + consumed);
    }

    private static String keyActionToString(int action) {
        switch (action) {
            case KeyEvent.ACTION_DOWN:
                return "ACTION_DOWN";
            case KeyEvent.ACTION_UP:
                return "ACTION_UP";
            case KeyEvent.ACTION_MULTIPLE:
                return "ACTION_MULTIPLE";
            default:
                return Integer.toString(action);
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull Configuration newConfig) {
        if (Game.instance != null) {
            Game.instance.onConfigurationChanged(newConfig);
        }
        super.onConfigurationChanged(newConfig);
    }

    @Override
    public boolean onGenericMotionEvent(MotionEvent event) {
        logGenericMotionForwarding("ExternalDisplayControlActivity.onGenericMotionEvent", event);
        handleUserActivity();
        Game game = Game.instance;
        if (game != null) {
            if (shouldRequestGameFocusForControllerInput(true, game.isInPresentationMode(), event.getDeviceId())) {
                requestFocusToGameActivity(false);
            }
            return game.onGenericMotionEvent(event);
        }
        return false;
    }

    @Override
    public boolean onKey(View view, int keyCode, KeyEvent keyEvent) {
        Game game = Game.instance;
        if (game != null) {
            if (shouldRequestGameFocusForControllerInput(true, game.isInPresentationMode(), keyEvent.getDeviceId())) {
                requestFocusToGameActivity(false);
            }
            boolean consumed = forwardControllerKeyEvent(game, keyEvent);
            logKeyForwarding("ExternalDisplayControlActivity.onKey", keyEvent, game, consumed);
            return consumed;
        }

        logKeyForwarding("ExternalDisplayControlActivity.onKey", keyEvent, null, false);
        return false;
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        Game game = Game.instance;
        if (game != null) {
            if (shouldRequestGameFocusForControllerInput(true, game.isInPresentationMode(), event.getDeviceId())) {
                requestFocusToGameActivity(false);
            }
            boolean consumed = forwardControllerKeyEvent(game, event);
            logKeyForwarding("ExternalDisplayControlActivity.onKeyDown", event, game, consumed);
            return consumed;
        }
        logKeyForwarding("ExternalDisplayControlActivity.onKeyDown", event, null, false);
        return false;
    }

    @Override
    public boolean onKeyUp(int keyCode, KeyEvent event) {
        Game game = Game.instance;
        if (game != null) {
            if (shouldRequestGameFocusForControllerInput(true, game.isInPresentationMode(), event.getDeviceId())) {
                requestFocusToGameActivity(false);
            }
            boolean consumed = forwardControllerKeyEvent(game, event);
            logKeyForwarding("ExternalDisplayControlActivity.onKeyUp", event, game, consumed);
            return consumed;
        }
        logKeyForwarding("ExternalDisplayControlActivity.onKeyUp", event, null, false);
        return false;
    }

    @Override
    public boolean onKeyMultiple(int keyCode, int repeatCount, KeyEvent event) {
        Game game = Game.instance;
        if (game != null) {
            if (shouldRequestGameFocusForControllerInput(true, game.isInPresentationMode(), event.getDeviceId())) {
                requestFocusToGameActivity(false);
            }
            boolean consumed = forwardControllerKeyEvent(game, event);
            logKeyForwarding("ExternalDisplayControlActivity.onKeyMultiple", event, game, consumed);
            return consumed;
        }
        logKeyForwarding("ExternalDisplayControlActivity.onKeyMultiple", event, null, false);
        return false;
    }

    @SuppressLint("ClickableViewAccessibility")
    private void createProgrammaticUI() {
        rootLayout = new ExternalControllerView(this);
        rootLayout.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT));
        rootLayout.setFocusable(true);
        rootLayout.setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            rootLayout.setFocusedByDefault(true);
        }

        rootLayout.setInputCallbacks(Game.instance);
        rootLayout.setUserActivityCallback(this::handleUserActivity);
        // Dock mode always exposes an InputConnection so Android's IME can serve this view.
        rootLayout.setCommitTextEnabled(true);

        setContentView(rootLayout);
        buildDockChrome();
        rootLayout.requestFocus();
        activatePresentationControllerIfReady();
        updateDockChrome();
        updateDockPrivacyState();
    }

    private void buildDockChrome() {
        // Floating top bar: session status on the left, labelled actions on the right.
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setBackgroundResource(R.drawable.bg_dock_bar);
        topBar.setPadding(dpToPx(12), dpToPx(8), dpToPx(10), dpToPx(8));
        topBar.setElevation(dpToPx(4));
        topBar.setFocusable(false);
        FrameLayout.LayoutParams barParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        barParams.setMargins(dpToPx(10), dpToPx(10), dpToPx(10), 0);
        rootLayout.addView(topBar, barParams);

        performanceStatsView = new TextView(this);
        performanceStatsView.setTextColor(Color.WHITE);
        performanceStatsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f);
        performanceStatsView.setTypeface(Typeface.MONOSPACE);
        performanceStatsView.setPadding(dpToPx(8), dpToPx(6), dpToPx(8), dpToPx(6));
        GradientDrawable statsBackground = new GradientDrawable();
        statsBackground.setColor(0x99000000);
        statsBackground.setCornerRadius(dpToPx(6));
        performanceStatsView.setBackground(statsBackground);
        performanceStatsView.setVisibility(View.GONE);
        performanceStatsView.setFocusable(false);
        performanceStatsView.setClickable(false);
        FrameLayout.LayoutParams statsParams = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.TOP | Gravity.START);
        statsParams.setMargins(dpToPx(14), dpToPx(86), dpToPx(14), 0);
        rootLayout.addView(performanceStatsView, statsParams);

        LinearLayout statusRow = new LinearLayout(this);
        statusRow.setOrientation(LinearLayout.HORIZONTAL);
        statusRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams statusRowParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        statusRowParams.setMarginEnd(dpToPx(8));
        topBar.addView(statusRow, statusRowParams);

        View statusDot = new View(this);
        statusDotDrawable = new GradientDrawable();
        statusDotDrawable.setShape(GradientDrawable.OVAL);
        statusDotDrawable.setColor(STATUS_COLOR_IDLE);
        statusDot.setBackground(statusDotDrawable);
        LinearLayout.LayoutParams dotParams = new LinearLayout.LayoutParams(dpToPx(10), dpToPx(10));
        dotParams.setMarginEnd(dpToPx(8));
        statusRow.addView(statusDot, dotParams);

        LinearLayout statusTexts = new LinearLayout(this);
        statusTexts.setOrientation(LinearLayout.VERTICAL);
        statusTitleView = new TextView(this);
        statusTitleView.setTextColor(Color.parseColor("#F4F7FB"));
        statusTitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        statusTitleView.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        statusTitleView.setSingleLine(true);
        statusTitleView.setEllipsize(TextUtils.TruncateAt.END);
        statusTitleView.setIncludeFontPadding(false);
        statusTexts.addView(statusTitleView);

        statusSubtitleView = new TextView(this);
        statusSubtitleView.setTextColor(Color.parseColor("#9FB0C3"));
        statusSubtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        statusSubtitleView.setSingleLine(true);
        statusSubtitleView.setIncludeFontPadding(false);
        LinearLayout.LayoutParams subtitleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        subtitleParams.topMargin = dpToPx(2);
        statusTexts.addView(statusSubtitleView, subtitleParams);
        statusRow.addView(statusTexts, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setFocusable(false);
        topBar.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        softKeyboardButton = createDockButton(
                R.drawable.ic_android_keyboard, R.string.dock_action_keys, false,
                v -> _toggleKeyboard());
        fullKeyboardButton = createDockButton(
                R.drawable.ic_fullscreen_keyboard, R.string.dock_action_full_keys, false,
                v -> _toggleFullKeyboard());
        TextView menuButton = createDockButton(
                R.drawable.ic_menu_external, R.string.dock_action_menu, false,
                v -> showGameMenu());
        TextView exitButton = createDockButton(
                R.drawable.ic_close_external, R.string.dock_action_exit, true,
                v -> handleExitPressed());

        TextView[] actionButtons = {softKeyboardButton, fullKeyboardButton, menuButton, exitButton};
        for (int i = 0; i < actionButtons.length; i++) {
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dpToPx(54));
            if (i > 0) {
                params.setMarginStart(dpToPx(6));
            }
            actions.addView(actionButtons[i], params);
        }
    }

    private TextView createDockButton(int iconResId, int labelResId, boolean exitStyle,
                                      View.OnClickListener clickListener) {
        TextView button = new TextView(this);
        button.setText(labelResId);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
        button.setTextColor(Color.parseColor(exitStyle ? "#FFD5D5" : "#EEF3F9"));
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setIncludeFontPadding(false);
        button.setPadding(dpToPx(6), dpToPx(4), dpToPx(6), dpToPx(4));
        button.setMinWidth(dpToPx(54));
        button.setMinHeight(dpToPx(52));
        Drawable icon = AppCompatResources.getDrawable(this, iconResId);
        if (icon != null) {
            icon = icon.mutate();
            icon.setTint(Color.parseColor(exitStyle ? "#FCA5A5" : "#E8F0FA"));
            button.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null);
            button.setCompoundDrawablePadding(dpToPx(2));
        }
        button.setBackgroundResource(exitStyle
                ? R.drawable.bg_dock_button_exit : R.drawable.bg_dock_button);
        button.setClickable(true);
        button.setFocusable(false);
        button.setFocusableInTouchMode(false);
        button.setContentDescription(getString(labelResId));
        button.setOnClickListener(v -> {
            v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
            handleUserActivity();
            clickListener.onClick(v);
        });
        return button;
    }

    private String resolveHostName() {
        Game game = Game.instance;
        String hostName = game != null ? game.getPcName() : null;
        if (hostName != null && !hostName.trim().isEmpty()) {
            return hostName;
        }
        return getString(R.string.dock_status_default_host);
    }

    private void updateDockChrome() {
        if (statusTitleView == null || statusSubtitleView == null) {
            return;
        }
        statusTitleView.setText(resolveHostName());
        int subtitleRes;
        int statusColor;
        switch (presentationState) {
            case LAUNCHING_GAME:
                subtitleRes = R.string.dock_status_starting;
                statusColor = STATUS_COLOR_CONNECTING;
                break;
            case WAITING_FOR_CONTROLLER_FOCUS:
                subtitleRes = R.string.dock_status_connecting;
                statusColor = STATUS_COLOR_CONNECTING;
                break;
            case CONTROLLER_ACTIVE: {
                // The subtitle always shows who owns physical input. Open on-screen
                // keyboards are shown by the highlighted Phone keys / Full keys buttons.
                Game game = Game.instance;
                boolean remoteInput = game != null
                        && isRemoteInputActive(game.isInputGrabbed(), hasWindowFocus());
                if (remoteInput) {
                    subtitleRes = R.string.dock_status_remote_input;
                    statusColor = STATUS_COLOR_ACTIVE;
                } else {
                    subtitleRes = R.string.dock_status_phone_input;
                    statusColor = STATUS_COLOR_CONNECTING;
                }
                break;
            }
            case ENDING:
                subtitleRes = R.string.dock_status_ending;
                statusColor = STATUS_COLOR_ENDING;
                break;
            default:
                subtitleRes = R.string.dock_status_ready;
                statusColor = STATUS_COLOR_IDLE;
                break;
        }
        statusSubtitleView.setText(subtitleRes);
        if (statusDotDrawable != null) {
            statusDotDrawable.setColor(statusColor);
        }
        updateDockKeyboardUi();
    }

    private void updateDockKeyboardUi() {
        if (softKeyboardButton != null) {
            softKeyboardButton.setSelected(isImeVisible);
        }
        if (fullKeyboardButton != null) {
            fullKeyboardButton.setSelected(isFullKeyboardVisible);
        }
    }

    private void handleExitPressed() {
        if (shouldShowExitConfirmation(presentationState)) {
            showExitConfirmation();
        } else {
            requestPresentationEnd(PresentationEndReason.USER_CLOSE);
        }
    }

    private void showExitConfirmation() {
        if (exitDialog != null && exitDialog.isShowing()) {
            return;
        }
        exitDialog = new AlertDialog.Builder(this)
                .setTitle(R.string.dock_exit_dialog_title)
                .setMessage(getString(R.string.dock_exit_dialog_message, resolveHostName()))
                .setNegativeButton(R.string.dock_exit_dialog_cancel, (dialog, which) -> dialog.dismiss())
                .setPositiveButton(R.string.dock_exit_dialog_confirm,
                        (dialog, which) -> requestPresentationEnd(PresentationEndReason.USER_CLOSE))
                .create();
        exitDialog.setOnDismissListener(dialog -> {
            if (exitDialog == dialog) {
                exitDialog = null;
            }
            updateDockPrivacyState();
        });
        exitDialog.show();
        updateDockPrivacyState();
    }

    private boolean isFullKeyboardShowing() {
        return isFullKeyboardVisible
                || (keyBoardLayoutController != null && keyBoardLayoutController.isKeyboardVisible());
    }

    private void hideFullKeyboard() {
        if (keyBoardLayoutController != null && keyBoardLayoutController.isKeyboardVisible()) {
            keyBoardLayoutController.hide();
        }
        isFullKeyboardVisible = false;
        updateKeyboardVisibility(isImeVisible);
    }

    private void showSoftKeyboard() {
        rootLayout.requestFocus();
        WindowCompat.getInsetsController(getWindow(), rootLayout)
                .show(WindowInsetsCompat.Type.ime());
    }

    private void hideSoftKeyboard(InputMethodManager inputManager) {
        WindowCompat.getInsetsController(getWindow(), rootLayout)
                .hide(WindowInsetsCompat.Type.ime());
        if (inputManager != null) {
            inputManager.hideSoftInputFromWindow(rootLayout.getWindowToken(), 0);
        }
    }

    /**
     * Toggles the Android soft keyboard. Mutually exclusive with the built-in full keyboard:
     * showing one hides the other.
     */
    private void _toggleKeyboard() {
        InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (inputManager == null) {
            return;
        }
        if (isFullKeyboardShowing()) {
            hideFullKeyboard();
            if (!isImeVisible) {
                showSoftKeyboard();
            }
            LimeLog.info("Keyboard switch: full -> phone");
            return;
        }
        if (isImeVisible) {
            hideSoftKeyboard(inputManager);
            LimeLog.info("Keyboard toggle: hiding phone keyboard");
        } else {
            showSoftKeyboard();
            LimeLog.info("Keyboard toggle: showing phone keyboard requested");
        }
    }

    private void initFullKeyboard(PreferenceConfiguration prefConfig) {
        keyBoardLayoutController = new KeyBoardLayoutController(rootLayout, this, prefConfig);
        keyBoardLayoutController.setViewCallbacks(this);
        keyBoardLayoutController.refreshLayout();
        keyBoardLayoutController.show();
    }

    private void retargetPresentationCaptureToController(Game game) {
        if (game != null && game.isInPresentationMode() && rootLayout != null) {
            game.replaceInputCaptureTarget(rootLayout);
        }
    }

    private boolean requestControllerTakeover(Game game) {
        if (game == null || !game.isInPresentationMode()
                || game.isFinishing() || game.isDestroyed()
                || !isPresentationStateAlive(presentationState)) {
            return false;
        }

        if (presentationState == PresentationState.LAUNCHING_GAME) {
            presentationState = PresentationState.WAITING_FOR_CONTROLLER_FOCUS;
        }

        LimeLog.info("Presentation controller state=" + presentationState
                + " requesting default-display focus");
        boolean focusRequested = requestFocusToExternalDisplayControl(game);
        activatePresentationControllerIfReady();
        return focusRequested;
    }

    private void activatePresentationControllerIfReady() {
        Game game = Game.instance;
        if (!shouldActivatePresentationController(
                presentationState,
                game != null,
                game != null && game.isInPresentationMode(),
                rootLayout != null && rootLayout.isAttachedToWindow(),
                hasWindowFocus())) {
            return;
        }

        boolean firstActivation = presentationState == PresentationState.WAITING_FOR_CONTROLLER_FOCUS;
        presentationState = PresentationState.CONTROLLER_ACTIVE;
        rootLayout.requestFocus();
        retargetPresentationCaptureToController(game);
        game.onPresentationControllerWindowFocusChanged(true);
        game.setMetaKeyCaptureState(getComponentName(), true);
        game.onPresentationControllerActivated();
        updateDockChrome();
        updateDockPrivacyState();
        LimeLog.info("Presentation controller state=" + presentationState
                + " firstActivation=" + firstActivation
                + " windowFocus=" + hasWindowFocus()
                + " rootAttached=" + rootLayout.isAttachedToWindow());
    }

    private void requestPresentationEnd(PresentationEndReason reason) {
        if (!isPresentationStateAlive(presentationState)) {
            if (!isFinishing()) {
                finish();
            }
            return;
        }

        presentationState = PresentationState.ENDING;
        updateDockChrome();
        LimeLog.info("Presentation controller ending reason=" + reason);
        Game game = Game.instance;
        if (game != null && game.isInPresentationMode()) {
            game.setMetaKeyCaptureState(getComponentName(), false);
            game.endExternalPresentationSession(reason);
        }
        else if (!isFinishing()) {
            finish();
        }
    }

    private void finishFromGame(PresentationEndReason reason) {
        presentationState = PresentationState.ENDING;
        finishingFromGame = true;
        updateDockChrome();
        Game game = Game.instance;
        if (game != null) {
            game.setMetaKeyCaptureState(getComponentName(), false);
        }
        LimeLog.info("Presentation controller finish from Game reason=" + reason);
        if (!isFinishing()) {
            finish();
        }
    }

    /**
     * Toggles the built-in full-screen keyboard. Mutually exclusive with Android's soft
     * keyboard: showing it hides the IME; hiding it never restores the IME.
     */
    private void _toggleFullKeyboard() {
        if (isFullKeyboardShowing()) {
            hideFullKeyboard();
            LimeLog.info("Keyboard toggle: hiding full keyboard");
            return;
        }
        InputMethodManager inputManager = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (isImeVisible) {
            hideSoftKeyboard(inputManager);
        }
        if (keyBoardLayoutController == null) {
            initFullKeyboard(prefConfig);
        } else {
            keyBoardLayoutController.show();
        }
        isFullKeyboardVisible = keyBoardLayoutController != null
                && keyBoardLayoutController.isKeyboardVisible();
        updateKeyboardVisibility(isImeVisible || isFullKeyboardVisible);
        LimeLog.info("Keyboard toggle: showing full keyboard");
    }

    public void toggleZoomMode(boolean callGame) {
        if (callGame && Game.instance != null) {
            Game.instance.toggleZoomMode();
        }
    }

    // --- Public methods to interact with the GameMenu instance ---

    public void showGameMenu() {
        if (gameMenu != null) {
            gameMenu.showMenu(null);
            updateDockPrivacyState();
        }
    }

    // --- Utility Methods ---

    private int dpToPx(int dp) {
        return (int) (dp * getResources().getDisplayMetrics().density);
    }
}
