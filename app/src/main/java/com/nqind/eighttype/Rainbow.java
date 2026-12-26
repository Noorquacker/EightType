package com.nqind.eighttype;

import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;
import java.util.Random;

/** All colors in turn, across the keyboard. They move while it is touched, and like a chameleon's, they never stay the same for long. */
final class Rainbow {
    private static final int STEPS = 24;
    private static final float WIDTH = 251, SPEED = 0.42f;  // units, and how often everything passes in a second
    private static final float CHANGE = 1.5f;  // seconds
    /** Red, turned around the axis from black to white; red, green and blue of each step */
    private static final float[][] HUES = new float[STEPS + 1][];

    static {
        for (int i = 0; i <= STEPS; ++i) {
            double angle = 0.34 + 2 * Math.PI * i / STEPS, x = 0.632 * Math.cos(angle), y = 0.632 * Math.sin(angle);
            double r = 0.299 + 0.956 * x + 0.621 * y, g = 0.299 - 0.272 * x - 0.647 * y, b = 0.299 - 1.107 * x + 1.705 * y;
            double most = Math.max(Math.max(r, g), b);
            HUES[i] = new float[] {(float) Math.max(r / most, 0), (float) Math.max(g / most, 0), (float) Math.max(b / most, 0)};
        }
    }

    /** Becomes another one when the colors change. */
    Shader shader;
    private final int[] colors = new int[STEPS + 1];
    private final float width;
    private final Matrix place = new Matrix();
    private float shift, activity, untilChange;
    /** How much each of the three gets from the one before and the one after it */
    private final float[] mixed = new float[6], target = new float[6];
    private final Random random = new Random();

    /** @param unit of Pulls, in pixels */
    Rainbow(float unit) {
        width = WIDTH * unit;
        mix();
    }

    void update(float elapsed, boolean touched) {
        activity += ((touched ? 1 : 0) - activity) * (1 - (float) Math.pow(0.8, elapsed * 60));
        shift = (shift + activity * SPEED * elapsed) % 1;
        untilChange -= elapsed;
        if (untilChange < 0) {
            untilChange = CHANGE;
            for (int i = 0; i < target.length; ++i) target[i] = (float) Math.pow(random.nextFloat(), 2.2);
        }
        float part = 1 - (float) Math.pow(0.8, elapsed * 60), far = 0;
        for (int i = 0; i < mixed.length; ++i) {
            far = Math.max(far, Math.abs(target[i] - mixed[i]));
            mixed[i] += (target[i] - mixed[i]) * part;
        }
        if (far > 0.01f) mix();
        place.setTranslate(-shift * width, 0);
        shader.setLocalMatrix(place);
    }

    private void mix() {
        for (int i = 0; i <= STEPS; ++i) {
            float[] c = HUES[i];
            int out = 0xff;
            for (int k = 0; k < 3; ++k) {
                float light = Math.max(c[k], Math.max(c[(k + 1) % 3] * mixed[k], c[(k + 2) % 3] * mixed[3 + k]));
                out = out << 8 | Math.round(255 * light);
            }
            colors[i] = out;
        }
        shader = new LinearGradient(0, 0, width / 2, width / 2, colors, null, Shader.TileMode.REPEAT);
        shader.setLocalMatrix(place);
    }

    /** What the shader has there, without the alpha. */
    int at(float x, float y) {
        float turn = (x + y) / width + shift, step = (turn - (float) Math.floor(turn)) * STEPS;
        int i = Math.min((int) step, STEPS - 1);
        return between(colors[i], colors[i + 1], step - i) & 0xffffff;
    }

    static int between(int from, int to, float part) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 255, b = to >>> shift & 255;
            out |= Math.round(a + (b - a) * part) << shift;
        }
        return out;
    }
}
