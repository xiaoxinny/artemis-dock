package com.limelight.utils;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.Log;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

import com.limelight.preferences.PreferenceConfiguration;

/**
 * Non-interactive overlay window for stream performance statistics on an external display.
 * The video Presentation draws its SurfaceView above its own window, so the stats need a
 * separate window layer to remain visible over the streamed content.
 */
public class PerformanceOverlayPresentation extends Presentation {
    private static final String TAG = "MoonlightExtDisplay";

    private final PreferenceConfiguration prefConfig;
    private TextView overlayText;
    private String pendingText;

    public PerformanceOverlayPresentation(Context outerContext, Display display,
                                          PreferenceConfiguration prefConfig) {
        super(outerContext, display);
        this.prefConfig = prefConfig;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCanceledOnTouchOutside(false);
        setCancelable(false);

        FrameLayout root = new FrameLayout(getContext());
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        TextView text = new TextView(getContext());
        text.setTextColor(Color.WHITE);
        text.setTypeface(Typeface.MONOSPACE);
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP,
                prefConfig.enablePerfOverlayLite ? 15f : 12f);
        text.setPadding(dp(8), dp(6), dp(8), dp(6));
        GradientDrawable background = new GradientDrawable();
        background.setColor(0x99000000);
        background.setCornerRadius(dp(6));
        text.setBackground(background);
        if (pendingText != null) {
            text.setText(pendingText);
        }

        boolean atBottom = prefConfig.enablePerfOverlayBottom;
        int gravity = atBottom
                ? (Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL)
                : (Gravity.TOP | Gravity.START);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                gravity);
        int margin = dp(12);
        params.setMargins(margin, margin, margin, margin);
        root.addView(text, params);
        setContentView(root);

        try {
            Window window = getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            }
        } catch (RuntimeException ignored) {
        }

        overlayText = text;
        Log.i(TAG, "Performance overlay presentation created on display " + getDisplay());
    }

    public void setOverlayText(String text) {
        pendingText = text;
        if (overlayText != null) {
            overlayText.setText(text);
        }
    }

    public boolean showSafely() {
        try {
            super.show();
            Window window = getWindow();
            if (window != null) {
                WindowManager.LayoutParams params = window.getAttributes();
                params.width = WindowManager.LayoutParams.MATCH_PARENT;
                params.height = WindowManager.LayoutParams.MATCH_PARENT;
                params.gravity = Gravity.TOP | Gravity.START;
                params.windowAnimations = 0;
                params.flags |= WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS;
                window.setAttributes(params);
            }
            return true;
        } catch (WindowManager.InvalidDisplayException e) {
            Log.w(TAG, "Cannot show performance overlay on display " + getDisplay() + ": " + e);
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot show performance overlay: " + e);
        }
        return false;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
