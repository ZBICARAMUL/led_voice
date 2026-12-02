package fr.ledvoice;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

public final class ColorWheelView extends View {
    interface OnColorChangedListener {
        void onColorChanged(int color);
    }

    private final Paint wheelPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint selectorPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap wheelBitmap;
    private float hue = 270f;
    private float saturation = 1f;
    private float brightness = 1f;
    private OnColorChangedListener listener;

    public ColorWheelView(Context context) {
        super(context);
        setFocusable(true);
    }

    void setOnColorChangedListener(OnColorChangedListener listener) {
        this.listener = listener;
    }

    void setColor(int color) {
        float[] hsv = new float[3];
        Color.colorToHSV(color, hsv);
        hue = hsv[0];
        saturation = hsv[1];
        brightness = hsv[2];
        invalidate();
    }

    float getBrightness() {
        return brightness;
    }

    int getSelectedColor() {
        return Color.HSVToColor(new float[]{hue, saturation, brightness});
    }

    void setBrightness(float brightness) {
        this.brightness = Math.max(0f, Math.min(1f, brightness));
        invalidate();
        if (listener != null) {
            listener.onColorChanged(getSelectedColor());
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float centerX = getWidth() / 2f;
        float centerY = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) / 2f - dp(16);
        if (radius <= 0f) {
            return;
        }
        ensureWheelBitmap(Math.round(radius * 2f));
        RectF bounds = new RectF(
                centerX - radius,
                centerY - radius,
                centerX + radius,
                centerY + radius
        );
        canvas.drawBitmap(wheelBitmap, null, bounds, wheelPaint);

        selectorPaint.setStyle(Paint.Style.STROKE);
        selectorPaint.setStrokeWidth(dp(3));
        selectorPaint.setColor(Color.WHITE);
        float selectorDistance = saturation * radius;
        float selectorX = centerX + (float) Math.cos(Math.toRadians(hue)) * selectorDistance;
        float selectorY = centerY + (float) Math.sin(Math.toRadians(hue)) * selectorDistance;
        canvas.drawCircle(selectorX, selectorY, dp(12), selectorPaint);

        selectorPaint.setStyle(Paint.Style.FILL);
        selectorPaint.setColor(Color.BLACK);
        canvas.drawCircle(selectorX, selectorY, dp(8), selectorPaint);
        selectorPaint.setColor(getSelectedColor());
        canvas.drawCircle(selectorX, selectorY, dp(6), selectorPaint);
    }

    private void ensureWheelBitmap(int diameter) {
        if (wheelBitmap != null && wheelBitmap.getWidth() == diameter) {
            return;
        }
        if (wheelBitmap != null) {
            wheelBitmap.recycle();
        }
        wheelBitmap = Bitmap.createBitmap(diameter, diameter, Bitmap.Config.ARGB_8888);
        int[] pixels = new int[diameter * diameter];
        float center = (diameter - 1) / 2f;
        float radius = diameter / 2f;
        float[] hsv = new float[3];
        for (int y = 0; y < diameter; y++) {
            float deltaY = (y - center) / radius;
            for (int x = 0; x < diameter; x++) {
                float deltaX = (x - center) / radius;
                float distance = (float) Math.sqrt(deltaX * deltaX + deltaY * deltaY);
                int index = y * diameter + x;
                if (distance > 1f) {
                    pixels[index] = Color.TRANSPARENT;
                    continue;
                }
                hsv[0] = (float) Math.toDegrees(Math.atan2(deltaY, deltaX));
                if (hsv[0] < 0f) {
                    hsv[0] += 360f;
                }
                hsv[1] = distance;
                hsv[2] = 1f;
                pixels[index] = Color.HSVToColor(hsv);
            }
        }
        wheelBitmap.setPixels(pixels, 0, diameter, 0, 0, diameter, diameter);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_MOVE:
                getParent().requestDisallowInterceptTouchEvent(true);
                updateSelection(event.getX(), event.getY());
                return true;
            case MotionEvent.ACTION_UP:
                getParent().requestDisallowInterceptTouchEvent(false);
                performClick();
                return true;
            case MotionEvent.ACTION_CANCEL:
                getParent().requestDisallowInterceptTouchEvent(false);
                return true;
            default:
                return false;
        }
    }

    private void updateSelection(float x, float y) {
        float centerX = getWidth() / 2f;
        float centerY = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) / 2f - dp(16);
        float deltaX = x - centerX;
        float deltaY = y - centerY;
        float distance = (float) Math.sqrt(deltaX * deltaX + deltaY * deltaY);
        saturation = Math.min(1f, distance / radius);
        if (distance > 0f) {
            hue = (float) Math.toDegrees(Math.atan2(deltaY, deltaX));
            if (hue < 0f) {
                hue += 360f;
            }
        }
        invalidate();
        if (listener != null) {
            listener.onColorChanged(getSelectedColor());
        }
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}
