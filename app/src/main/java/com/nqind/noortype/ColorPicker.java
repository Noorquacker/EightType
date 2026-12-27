package com.nqind.noortype;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Shader;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;

/** A color by hue, strength and brightness, or by its number. */
final class ColorPicker extends LinearLayout {
    interface Listener {
        void onColor(int color);
    }

    /** A bar that shows what each place on it stands for. */
    static final class Bar extends View {
        private static final int HEIGHT = 44;  // dp, to be touched; what is seen is less

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG), ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final float dp = getResources().getDisplayMetrics().density;
        private int[] colors = {0, 0};
        private float value;
        private Runnable changed;

        Bar(Context context, String label) {
            super(context);
            setContentDescription(label);
            ring.setStyle(Paint.Style.STROKE);
        }

        /** @param value from 0 to 1 */
        void set(float value, int... colors) {
            this.value = value;
            this.colors = colors;
            invalidate();
        }

        float value() {
            return value;
        }

        void whenChanged(Runnable action) {
            changed = action;
        }

        @Override
        protected void onMeasure(int widthSpec, int heightSpec) {
            setMeasuredDimension(MeasureSpec.getSize(widthSpec), Math.round(HEIGHT * dp));
        }

        private float side() {
            return 14 * dp;
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float left = side(), right = getWidth() - side(), middle = getHeight() / 2f, half = 9 * dp, x = left + value * (right - left);
            paint.setShader(null);
            paint.setColor(0x40808080);  // behind what can be seen through
            canvas.drawRoundRect(left - half, middle - half, right + half, middle + half, half, half, paint);
            paint.setColor(Color.BLACK);
            paint.setShader(new LinearGradient(left, 0, right, 0, colors, null, Shader.TileMode.CLAMP));
            canvas.drawRoundRect(left - half, middle - half, right + half, middle + half, half, half, paint);
            ring.setColor(0x60000000);
            ring.setStrokeWidth(5 * dp);
            canvas.drawCircle(x, middle, 11 * dp, ring);
            ring.setColor(Color.WHITE);
            ring.setStrokeWidth(3 * dp);
            canvas.drawCircle(x, middle, 11 * dp, ring);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            getParent().requestDisallowInterceptTouchEvent(true);
            value = Math.min(Math.max((event.getX() - side()) / (getWidth() - 2 * side()), 0), 1);
            invalidate();
            if (changed != null) changed.run();
            return true;
        }
    }

    static final int[] HUES = {0xffff0000, 0xffffff00, 0xff00ff00, 0xff00ffff, 0xff0000ff, 0xffff00ff, 0xffff0000};

    private final Bar hue, saturation, brightness, opacity;
    private final EditText number;
    private final Listener listener;
    // Not read from the color each time: black has no hue, but it must not be forgotten.
    private final float[] hsv = new float[3];
    private int alpha;
    private boolean writing;

    /** @param solid if nothing may be seen through it */
    ColorPicker(Context context, int color, boolean solid, Listener listener) {
        super(context);
        this.listener = listener;
        setOrientation(VERTICAL);
        int margin = Math.round(16 * getResources().getDisplayMetrics().density);
        setPadding(margin, margin / 2, margin, 0);
        hue = bar(R.string.hue);
        saturation = bar(R.string.saturation);
        brightness = bar(R.string.brightness);
        opacity = bar(R.string.opacity);
        if (solid) opacity.setVisibility(GONE);
        number = new EditText(context);
        number.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);  // so letters are typed one by one
        number.setSingleLine();
        number.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {}

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {}

            @Override
            public void afterTextChanged(Editable s) {
                if (writing) return;
                try {
                    int typed = Theme.color(s.toString().trim());
                    read(solid ? typed | 0xff000000 : typed);
                    show();
                    listener.onColor(color());
                } catch (NumberFormatException e) {
                    // not done yet
                }
            }
        });
        addView(number, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        read(color);
        show();
        write();
    }

    private Bar bar(int label) {
        Bar bar = new Bar(getContext(), getContext().getString(label));
        bar.whenChanged(() -> {
            hsv[0] = hue.value() * 360;
            hsv[1] = saturation.value();
            hsv[2] = brightness.value();
            alpha = Math.round(opacity.value() * 255);
            show();
            write();
            listener.onColor(color());
        });
        addView(bar);
        return bar;
    }

    private int color() {
        return Color.HSVToColor(alpha, hsv);
    }

    private void read(int color) {
        Color.colorToHSV(color, hsv);
        alpha = color >>> 24;
    }

    private void show() {
        hue.set(hsv[0] / 360, HUES);
        saturation.set(hsv[1], of(hsv[0], 0, hsv[2]), of(hsv[0], 1, hsv[2]));
        brightness.set(hsv[2], Color.BLACK, of(hsv[0], hsv[1], 1));
        opacity.set(alpha / 255f, color() & 0xffffff, color() | 0xff000000);
    }

    private static int of(float hue, float saturation, float brightness) {
        return Color.HSVToColor(new float[] {hue, saturation, brightness});
    }

    private void write() {
        writing = true;
        number.setText(Theme.color(color()));
        writing = false;
    }
}
