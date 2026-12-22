package com.limelight.utils;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Bundle;
import android.util.Log;
import android.view.Display;
import android.view.Surface;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;

import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.StreamContainer;

public class GamePresentation extends Presentation implements StreamContainer.SurfaceAvailableCallback {
    private static final String TAG = "MoonlightExtDisplay";

    public interface OnSurfaceAvailableListener {
        void onSurfaceAvailable(Surface surface);
        void onSurfaceDestroyed();
    }

    private final OnSurfaceAvailableListener listener;
    private final PreferenceConfiguration prefConfig;
    private final int preferredDisplayModeId;
    private StreamContainer streamContainer;
    private Surface currentSurface;
    private boolean surfaceReady;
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
        setContentView(root);

        try {
            Window window = getWindow();
            // Keep the Presentation window transparent and let the video
            // SurfaceView composite above it. This is required on ColorOS 17,
            // where an opaque window layer otherwise covers a default-z-order
            // SurfaceView (validated for reliable transparent Presentation rendering).
            window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && shouldApplyPreferredDisplayMode(preferredDisplayModeId)) {
                WindowManager.LayoutParams layoutParams = window.getAttributes();
                layoutParams.preferredDisplayModeId = preferredDisplayModeId;
                window.setAttributes(layoutParams);
            }
        } catch (RuntimeException ignored) {
        }

        Log.i(TAG, "GamePresentation created on display " + getDisplay());
    }

    public boolean showSafely() {
        lastShowFailure = null;
        try {
            super.show();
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

    @Override
    public void onSurfaceAvailable(Surface surface) {
        if (surface == null || !surface.isValid()) {
            return;
        }
        currentSurface = surface;
        if (!surfaceReady) {
            surfaceReady = true;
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
    }
}
