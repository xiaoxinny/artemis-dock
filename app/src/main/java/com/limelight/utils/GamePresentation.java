package com.limelight.utils;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.StreamContainer;

public class GamePresentation extends Presentation implements StreamContainer.SurfaceAvailableCallback {
    private static final String TAG = "MoonlightExtDisplay";

    public interface OnSurfaceAvailableListener {
        void onSurfaceAvailable(Surface surface);
        void onSurfaceDestroyed();
        void onPresentationStopped();
    }

    private final OnSurfaceAvailableListener listener;
    private final PreferenceConfiguration prefConfig;
    private final int preferredDisplayModeId;
    private StreamContainer streamContainer;
    private FrameLayout shieldOverlay;
    private TextView shieldMessageView;
    private Surface currentSurface;
    private boolean surfaceReady;
    private boolean privacyMode = true;
    private String lastShowFailure;

    public GamePresentation(Context outerContext,
                            Display display,
                            OnSurfaceAvailableListener listener,
                            PreferenceConfiguration prefConfig,
                            int preferredDisplayModeId) {
        super(outerContext, display);
        this.listener = listener;
        this.prefConfig = prefConfig;
        this.preferredDisplayModeId = preferredDisplayModeId;
    }

    static boolean shouldApplyPreferredDisplayMode(int preferredDisplayModeId) {
        return preferredDisplayModeId != 0;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(getContext());
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        streamContainer = new StreamContainer(getContext(), null);
        streamContainer.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        streamContainer.setSurfaceAvailableCallback(this);
        streamContainer.initAsPresentation(prefConfig);
        root.addView(streamContainer);

        // The privacy shield lives in the same Presentation as the video. Keeping a
        // single Presentation window avoids ColorOS tearing down the stream when a
        // second overlay Presentation or a temporary display switch happens.
        shieldOverlay = new FrameLayout(getContext());
        shieldOverlay.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        shieldOverlay.setBackgroundColor(Color.BLACK);
        shieldOverlay.setClickable(false);
        shieldOverlay.setFocusable(false);
        shieldOverlay.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);

        shieldMessageView = new TextView(getContext());
        shieldMessageView.setTextColor(0xFFB8C0CC);
        shieldMessageView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f);
        shieldMessageView.setTypeface(Typeface.MONOSPACE);
        shieldMessageView.setLetterSpacing(0.06f);
        shieldMessageView.setGravity(Gravity.CENTER);
        int horizontalPadding = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 24, getResources().getDisplayMetrics()));
        int verticalPadding = Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, 16, getResources().getDisplayMetrics()));
        shieldMessageView.setPadding(horizontalPadding, verticalPadding,
                horizontalPadding, verticalPadding);
        FrameLayout.LayoutParams messageParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        shieldOverlay.addView(shieldMessageView, messageParams);
        root.addView(shieldOverlay);

        setContentView(root);
        applyPrivacyVisuals();

        try {
            Window window = getWindow();
            // Keep the Presentation window transparent and let the video
            // SurfaceView composite above it. This is required on ColorOS 17,
            // where an opaque window layer otherwise covers a default-z-order
            // SurfaceView (validated for reliable transparent Presentation rendering).
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
                    | WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && shouldApplyPreferredDisplayMode(preferredDisplayModeId)) {
                WindowManager.LayoutParams layoutParams = window.getAttributes();
                layoutParams.preferredDisplayModeId = preferredDisplayModeId;
                window.setAttributes(layoutParams);
            }
        } catch (RuntimeException ignored) {
        }

        Log.i(TAG, "GamePresentation created on display " + getDisplay()
                + " privacy=" + privacyMode);
    }

    public boolean showSafely() {
        lastShowFailure = null;
        try {
            super.show();
            applyPrivacyVisuals();
            return true;
        } catch (WindowManager.InvalidDisplayException e) {
            lastShowFailure = e.toString();
            Log.w(TAG, "Cannot show GamePresentation on display " + getDisplay() + ": " + e);
        } catch (RuntimeException e) {
            lastShowFailure = e.toString();
            Log.w(TAG, "Cannot show GamePresentation: " + e);
        }
        return false;
    }

    public String getLastShowFailure() {
        return lastShowFailure;
    }

    public void setPrivacyMode(boolean privacyMode) {
        if (this.privacyMode != privacyMode) {
            this.privacyMode = privacyMode;
            Log.i(TAG, "GamePresentation privacy=" + privacyMode);
            applyPrivacyVisuals();
        }
    }

    public boolean isPrivacyMode() {
        return privacyMode;
    }

    private void applyPrivacyVisuals() {
        if (streamContainer == null || shieldOverlay == null || shieldMessageView == null) {
            return;
        }
        // Hide the video surface completely while privacy is active so no frame can
        // reach the external display. Between privacy ending and the SurfaceView
        // producing its first new frame, keep the built-in shield covering the window.
        boolean shieldVisible = privacyMode || !surfaceReady;
        streamContainer.setVisibility(privacyMode ? View.GONE : View.VISIBLE);
        shieldOverlay.setVisibility(shieldVisible ? View.VISIBLE : View.GONE);
        if (shieldVisible) {
            String message = privacyMode
                    ? getContext().getString(R.string.dock_privacy_shield_message)
                    : getContext().getString(R.string.dock_display_paused_message);
            if (!message.contentEquals(shieldMessageView.getText())) {
                shieldMessageView.setText(message);
            }
        }
    }

    @Override
    public void onSurfaceAvailable(Surface surface) {
        if (surface == null || !surface.isValid()) {
            return;
        }
        Surface previousSurface = currentSurface;
        boolean wasReady = surfaceReady;
        currentSurface = surface;
        surfaceReady = true;
        applyPrivacyVisuals();
        if (!wasReady || previousSurface != surface) {
            Log.i(TAG, "GamePresentation surface ready");
            if (listener != null) {
                listener.onSurfaceAvailable(currentSurface);
            }
        }
    }

    @Override
    public void onSurfaceDestroyed() {
        Log.i(TAG, "GamePresentation surface destroyed");
        surfaceReady = false;
        currentSurface = null;
        applyPrivacyVisuals();
        if (listener != null) {
            listener.onSurfaceDestroyed();
        }
    }

    @Override
    protected void onStop() {
        super.onStop();
        if (streamContainer != null) {
            streamContainer.onDestroy();
        }
        if (listener != null) {
            listener.onPresentationStopped();
        }
    }
}
