package io.github.devm75.sysbarmobile;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;

/**
 * Draws the notification's status-bar icon.
 *
 * Android gives an app no way to put text into the status bar - the folded
 * notification only shows a small monochrome icon. That icon is the one place
 * where numbers *can* live, so it is rendered here at run time:
 *
 *   MODE_RAM   big digits with the RAM percentage   ("72")
 *   MODE_CPU   big digits with the CPU percentage   ("23")
 *   MODE_BOTH  two vertical gauges, RAM left, CPU right (legible when tiny)
 *   MODE_OFF   the static pulse icon is used instead
 *
 * The system may tint the bitmap, so everything is drawn in white with a
 * transparent background; the shape carries the meaning, not the colour.
 */
public final class StatusIcon {

    public static final int MODE_OFF = 0;
    public static final int MODE_RAM = 1;
    public static final int MODE_CPU = 2;
    public static final int MODE_BOTH = 3;
    public static final int MODE_MAX = MODE_BOTH;

    private static final int SIZE_DP = 24;

    private StatusIcon() {
    }

    public static int clamp(int mode) {
        return (mode < MODE_OFF || mode > MODE_MAX) ? MODE_BOTH : mode;
    }

    public static int next(int mode) {
        int m = clamp(mode);
        return m >= MODE_MAX ? MODE_OFF : m + 1;
    }

    /** @return an Icon for the status bar, or null when no number is wanted. */
    public static Icon build(Context context, int mode, int ramPercent, int cpuPercent) {
        int clamped = clamp(mode);
        if (clamped == MODE_OFF) {
            return null;
        }

        int size = Math.max(48, Math.round(SIZE_DP * context.getResources().getDisplayMetrics().density));
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);

        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        paint.setColor(Color.WHITE);

        if (clamped == MODE_BOTH) {
            drawGauges(canvas, size, ramPercent, cpuPercent);
        } else {
            drawNumber(canvas, paint, size, clamped == MODE_RAM ? ramPercent : cpuPercent);
        }

        return Icon.createWithBitmap(bitmap);
    }

    private static void drawNumber(Canvas canvas, Paint paint, int size, int percent) {
        int value = Math.max(0, Math.min(100, percent));
        String text = percent < 0 ? "--" : String.valueOf(value);

        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        /* FILL_AND_STROKE keeps the strokes alive: the status bar squeezes the
         * bitmap to ~18 dp, and pure fills turn into grey mush at that size. */
        paint.setStyle(Paint.Style.FILL_AND_STROKE);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setStrokeWidth(Math.max(1f, size * 0.035f));

        float textSize = size * 0.88f;
        paint.setTextSize(textSize);

        float maxWidth = size * 0.98f;
        float width = paint.measureText(text);
        if (width > maxWidth && width > 0f) {
            paint.setTextSize(textSize * (maxWidth / width));
        }

        Rect bounds = new Rect();
        paint.getTextBounds(text, 0, text.length(), bounds);
        float y = size / 2f - bounds.exactCenterY();
        canvas.drawText(text, size / 2f, y, paint);
    }

    private static void drawGauges(Canvas canvas, int size, int ramPercent, int cpuPercent) {
        float barWidth = size * 0.34f;
        float gap = size * 0.10f;
        float top = size * 0.12f;
        float bottom = size * 0.88f;
        float left = size / 2f - gap / 2f - barWidth;
        float right = size / 2f + gap / 2f;
        float radius = barWidth * 0.30f;

        Paint outline = new Paint(Paint.ANTI_ALIAS_FLAG);
        outline.setStyle(Paint.Style.STROKE);
        outline.setStrokeWidth(Math.max(1.5f, size * 0.055f));
        outline.setColor(Color.WHITE);

        Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(Color.WHITE);

        canvas.drawRoundRect(new RectF(left, top, left + barWidth, bottom), radius, radius, outline);
        canvas.drawRoundRect(new RectF(right, top, right + barWidth, bottom), radius, radius, outline);

        fillGauge(canvas, fill, left, top, barWidth, bottom, radius, ramPercent);
        fillGauge(canvas, fill, right, top, barWidth, bottom, radius, cpuPercent);
    }

    private static void fillGauge(Canvas canvas, Paint fill, float x, float top,
                                  float width, float bottom, float radius, int percent) {
        if (percent < 0) {
            return;                     // unknown: leave the gauge empty
        }
        float ratio = Math.max(0, Math.min(100, percent)) / 100f;
        float height = (bottom - top) * ratio;
        if (height <= 0f) {
            return;
        }
        canvas.drawRoundRect(new RectF(x, bottom - height, x + width, bottom),
                             radius, radius, fill);
    }
}
