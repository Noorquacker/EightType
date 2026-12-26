package com.nqind.eighttype;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RectF;
import android.graphics.Shader;
import java.util.Random;

/** The curve of a word as light, as Nintype has it with rainbow colors: it flares up, glows, and bursts into streaks when it is done. */
final class Shimmer {
    /** Of the burst, in seconds */
    static final double BURST = 0.36;
    private static final double GLOW = 0.1, DIM = 0.35;  // seconds until it is half as bright, and almost gone
    private static final int STREAKS = 34;
    private static final float WIDE = 18;  // units

    private final float unit;
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PathMeasure measure = new PathMeasure();
    private final Path part = new Path();
    private final Random random = new Random();

    Shimmer(float unit) {
        this.unit = unit;
        for (Paint p : new Paint[] {line, white}) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.ADD));  // light on light gets brighter
        }
        white.setColor(0xffffffff);
    }

    /** @param drawn how much of the word is there already @param since when it was complete, in seconds */
    void draw(Canvas canvas, Shader colors, Path word, float drawn, double since) {
        double bright = drawn < 1 ? 1 : since < GLOW ? 1 - 0.65 * since / GLOW : since < DIM ? 0.35 : Math.max(0.35 - (since - DIM), 0.17);
        line.setShader(colors);
        draw(canvas, cut(word, 0, drawn), WIDE, (float) bright, drawn < 1 ? 0.35f : (float) Math.max(0.35 * (1 - since / GLOW), 0));
    }

    /** Streaks along the word: a place on it, how long, how far beside it, how wide, and how long it lives. */
    float[] streaks() {
        float[] all = new float[6 * STREAKS];
        for (int i = 0; i < all.length; i += 6) {
            all[i] = random.nextFloat();
            all[i + 1] = 0.04f + 0.1f * random.nextFloat();
            all[i + 2] = (random.nextFloat() - 0.5f) * 1.2f * WIDE;
            all[i + 3] = (random.nextFloat() - 0.5f) * 1.2f * WIDE;
            all[i + 4] = 1.5f + 9 * random.nextFloat() * random.nextFloat();
            all[i + 5] = 0.4f + 0.6f * random.nextFloat();
        }
        return all;
    }

    /** @param t from 0 to 1 */
    void burst(Canvas canvas, Shader colors, Path word, RectF bounds, float[] streaks, float t) {
        line.setShader(colors);
        canvas.save();
        float zoom = 1 + 0.12f * t;
        canvas.scale(zoom, zoom, bounds.centerX(), bounds.centerY());
        float solid = 1 - t / 0.35f;
        if (solid > 0) draw(canvas, word, WIDE * (1 + t), solid, 0.3f * solid);
        for (int i = 0; i < streaks.length; i += 6) {
            float left = 1 - t / streaks[i + 5];
            if (left <= 0) continue;
            float middle = streaks[i] + 0.12f * t, half = streaks[i + 1] * left;
            canvas.save();
            canvas.translate(streaks[i + 2] * unit, streaks[i + 3] * unit);
            draw(canvas, cut(word, Math.max(middle - half, 0), Math.min(middle + half, 1)), streaks[i + 4] * (float) Math.sqrt(left), (float) Math.sqrt(left), 0.3f * left);
            canvas.restore();
        }
        canvas.restore();
    }

    private Path cut(Path word, float from, float to) {
        if (from <= 0 && to >= 1) return word;
        measure.setPath(word, false);
        part.reset();
        measure.getSegment(from * measure.getLength(), to * measure.getLength(), part, true);
        return part;
    }

    /** @param core how pale it is */
    private void draw(Canvas canvas, Path path, float wide, float alpha, float core) {
        line.setStrokeWidth(wide * unit);
        line.setAlpha(Math.round(255 * alpha));
        canvas.drawPath(path, line);
        if (core <= 0) return;
        white.setStrokeWidth(0.92f * wide * unit);
        white.setAlpha(Math.round(255 * core));
        canvas.drawPath(path, white);
    }
}
