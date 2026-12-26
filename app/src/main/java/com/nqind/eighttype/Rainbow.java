package com.nqind.eighttype;

import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Shader;

/** All colors in turn, across the keyboard. They move while it is touched. */
final class Rainbow {
    private static final int[] COLORS = {0xff28e16e, 0xff8cd23c, 0xfff08c3c, 0xfff8485a, 0xfffa50eb, 0xffbe50f5, 0xff6e6ef5, 0xff50befa, 0xff3cebc8, 0xff28e16e};
    private static final float WIDTH = 251, SPEED = 0.42f;  // units, and how often everything passes in a second

    final Shader shader;
    private final float width;
    private final Matrix place = new Matrix();
    private float shift, activity;

    /** @param unit of Pulls, in pixels */
    Rainbow(float unit) {
        width = WIDTH * unit;
        shader = new LinearGradient(0, 0, width / 2, width / 2, COLORS, null, Shader.TileMode.REPEAT);
    }

    void update(float elapsed, boolean touched) {
        activity += ((touched ? 1 : 0) - activity) * (1 - (float) Math.pow(0.8, elapsed * 60));
        shift = (shift + activity * SPEED * elapsed) % 1;
        place.setTranslate(-shift * width, 0);
        shader.setLocalMatrix(place);
    }

    /** What the shader has there, without the alpha. */
    int at(float x, float y) {
        float turn = (x + y) / width + shift, step = (turn - (float) Math.floor(turn)) * (COLORS.length - 1);
        int i = Math.min((int) step, COLORS.length - 2);
        return mix(COLORS[i], COLORS[i + 1], step - i) & 0xffffff;
    }

    static int mix(int from, int to, float part) {
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int a = from >>> shift & 255, b = to >>> shift & 255;
            out |= Math.round(a + (b - a) * part) << shift;
        }
        return out;
    }
}
