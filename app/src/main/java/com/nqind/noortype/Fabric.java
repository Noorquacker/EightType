package com.nqind.noortype;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import java.util.Random;

/** What is behind the keys and the bar: one or two colors, and maybe the threads of a piece of cloth. */
final class Fabric extends Drawable {
    private static final int SIZE = 96;

    private final Colors colors;
    private final Paint paint = new Paint(), threads = new Paint();

    Fabric(Colors colors) {
        this.colors = colors;
        paint.setColor(colors.background);
        if (colors.cloth > 0) threads.setShader(new BitmapShader(weave(colors.cloth), Shader.TileMode.REPEAT, Shader.TileMode.REPEAT));
    }

    /** Threads that go over and under each other, no two of them alike. */
    private static Bitmap weave(float strength) {
        Random random = new Random(7);
        float[] across = new float[SIZE], down = new float[SIZE];
        for (int i = 0; i < SIZE; ++i) {
            across[i] = random.nextFloat() - 0.5f;
            down[i] = random.nextFloat() - 0.5f;
        }
        int[] pixels = new int[SIZE * SIZE];
        for (int i = 0; i < pixels.length; ++i) {
            int x = i % SIZE, y = i / SIZE;
            boolean over = (x / 2 + y / 2) % 2 == 0;
            float light = (over ? across[y / 2] : down[x / 2]) + (over ? 0.35f : -0.35f) + (random.nextFloat() - 0.5f) * 0.8f;
            pixels[i] = Math.min(Math.round(Math.abs(light) * strength), 255) << 24 | (light > 0 ? 0xffffff : 0);
        }
        return Bitmap.createBitmap(pixels, SIZE, SIZE, Bitmap.Config.ARGB_8888);
    }

    @Override
    protected void onBoundsChange(Rect bounds) {
        if (colors.bottom != colors.background) paint.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, colors.background, colors.bottom, Shader.TileMode.CLAMP));
    }

    @Override
    public void draw(Canvas canvas) {
        canvas.drawRect(getBounds(), paint);
        if (colors.cloth > 0) canvas.drawRect(getBounds(), threads);
    }

    @Override
    public void setAlpha(int alpha) {}

    @Override
    public void setColorFilter(ColorFilter filter) {}

    @Override
    public int getOpacity() {
        return PixelFormat.OPAQUE;
    }
}
