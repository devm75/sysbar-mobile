package io.github.devm75.sysbarmobile;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.TextView;

/**
 * The only way to get *readable text* on screen while other apps are open:
 * a small always-on-top pill drawn with the "display over other apps"
 * permission (SYSTEM_ALERT_WINDOW). It sits just under the status bar, is
 * click-through-free (a tap opens the dashboard) and is fully optional.
 *
 * The status bar itself cannot be drawn over - Android keeps system windows
 * above application overlays - so the pill starts right below it.
 */
public final class OverlayText {

    private final Context ctx;
    private WindowManager manager;
    private TextView view;
    private boolean added;

    public OverlayText(Context context) {
        ctx = context.getApplicationContext();
    }

    public static boolean canDraw(Context context) {
        return Settings.canDrawOverlays(context);
    }

    public boolean isShown() {
        return added;
    }

    /** Adds the pill, or just updates its text when it is already visible. */
    public boolean show(CharSequence text) {
        if (added) {
            update(text);
            return true;
        }
        if (!canDraw(ctx)) {
            return false;
        }

        manager = (WindowManager) ctx.getSystemService(Context.WINDOW_SERVICE);
        if (manager == null) {
            return false;
        }

        try {
            TextView pill = new TextView(ctx);
            pill.setText(text);
            pill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f);
            pill.setTypeface(Typeface.MONOSPACE);
            pill.setTextColor(Color.parseColor("#E6EDF3"));
            pill.setPadding(dp(8), dp(3), dp(8), dp(3));

            GradientDrawable background = new GradientDrawable();
            background.setColor(Color.parseColor("#E60B0F14"));
            background.setCornerRadius(dp(9));
            background.setStroke(1, Color.parseColor("#38E1B0"));
            pill.setBackground(background);

            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(ctx, MainActivity.class);
                    intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    try {
                        ctx.startActivity(intent);
                    } catch (Throwable ignored) {
                        // some ROMs block background activity starts
                    }
                }
            });

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    overlayType(),
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = dp(2);

            manager.addView(pill, params);
            view = pill;
            added = true;
            return true;
        } catch (Throwable t) {
            view = null;
            added = false;
            return false;
        }
    }

    public void update(CharSequence text) {
        if (view != null) {
            view.setText(text);
        }
    }

    public void hide() {
        if (!added) {
            return;
        }
        try {
            if (manager != null && view != null) {
                manager.removeView(view);
            }
        } catch (Throwable ignored) {
            // already detached
        }
        view = null;
        added = false;
    }

    private static int overlayType() {
        return Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    private int dp(int value) {
        return Math.round(value * ctx.getResources().getDisplayMetrics().density);
    }
}
