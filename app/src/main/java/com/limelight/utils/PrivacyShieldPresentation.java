package com.limelight.utils;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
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

/**
 * Opaque full-screen Presentation used to hide the external display while the phone
 * controller is not in the foreground, while the device is locked, or while the video
 * presentation is being recreated. The stream and decoder stay alive underneath.
 */
public class PrivacyShieldPresentation extends Presentation {
    private static final String TAG = "MoonlightExtDisplay";

    private TextView messageView;
    private String pendingMessage;

    public PrivacyShieldPresentation(Context outerContext, Display display) {
        super(outerContext, display);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setCanceledOnTouchOutside(false);
        setCancelable(false);

        FrameLayout root = new FrameLayout(getContext());
        root.setBackgroundColor(Color.BLACK);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        TextView text = new TextView(getContext());
        text.setTextColor(0xFFB0B8C4);
        text.setTypeface(Typeface.create(Typeface.SANS_SERIF, Typeface.NORMAL));
        text.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        text.setLetterSpacing(0.08f);
        text.setGravity(Gravity.CENTER);
        text.setPadding(dp(24), dp(16), dp(24), dp(16));
        if (pendingMessage != null) {
            text.setText(pendingMessage);
        }
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER);
        root.addView(text, params);
        setContentView(root);

        try {
            Window window = getWindow();
            if (window != null) {
                window.setBackgroundDrawable(new ColorDrawable(Color.BLACK));
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                // Non-interactive flags must be set before show so the shield never
                // steals focus from the phone controller or other dialogs.
                window.addFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        } catch (RuntimeException ignored) {
        }

        messageView = text;
        Log.i(TAG, "Privacy shield presentation created on display " + getDisplay());
    }

    public void setMessage(String message) {
        pendingMessage = message;
        if (messageView != null) {
            messageView.setText(message);
        }
    }

    public boolean showSafely() {
        try {
            // Size the opaque window before it is shown so no video frame can flash
            // through around a wrap-content window during the first layout pass.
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
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON;
                window.setAttributes(params);
            }
            super.show();
            return true;
        } catch (WindowManager.InvalidDisplayException e) {
            Log.w(TAG, "Cannot show privacy shield on display " + getDisplay() + ": " + e);
        } catch (RuntimeException e) {
            Log.w(TAG, "Cannot show privacy shield: " + e);
        }
        return false;
    }

    private int dp(int value) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
    }
}
