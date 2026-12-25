package com.nqind.eighttype;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import java.util.List;

/** Draws a picture of all keys so that each of them can bend. Every key is a grid of its own. */
final class KeyMesh {
    private static final int CELLS = 4, POINTS = CELLS + 1;
    /** Canvas.drawVertices() needs that on the graphics chip. */
    static final boolean POSSIBLE = Build.VERSION.SDK_INT >= 29;

    private final List<KeyBox> keys;
    private final float unit;
    private final float[] still, moved;  // x, y of each point
    private final short[] triangles;

    /** @param unit of Pulls, in pixels */
    KeyMesh(List<KeyBox> keys, float unit) {
        this.keys = keys;
        this.unit = unit;
        still = new float[keys.size() * POINTS * POINTS * 2];
        moved = new float[still.length];
        triangles = new short[keys.size() * CELLS * CELLS * 6];
        int at = 0, t = 0;
        for (KeyBox key : keys) {
            int first = at / 2;
            RectF b = key.bounds;
            for (int i = 0; i < POINTS * POINTS; ++i) {
                still[at++] = b.left + b.width() * (i % POINTS) / CELLS;
                still[at++] = b.top + b.height() * (i / POINTS) / CELLS;
            }
            for (int i = 0; i < CELLS * CELLS; ++i) {
                int corner = first + i / CELLS * POINTS + i % CELLS;
                for (int c : new int[] {0, 1, POINTS, 1, POINTS, POINTS + 1}) triangles[t++] = (short) (corner + c);
            }
        }
    }

    /** @param jiggle the level for Pulls.at() @param sink from 0 to 1 */
    void bend(Pulls pulls, float jiggle, float sink) {
        int at = 0;
        for (KeyBox key : keys) {
            float down = sink == 0 ? 0 : sink * unit * pulls.sink(key.bounds.centerX() / unit, key.bounds.centerY() / unit, 54);
            for (int i = 0; i < POINTS * POINTS; ++i, at += 2) {
                pulls.at(still[at] / unit, still[at + 1] / unit, jiggle);
                moved[at] = still[at] + pulls.x * unit;
                moved[at + 1] = still[at + 1] + pulls.y * unit + down;
            }
        }
    }

    static Paint paint(Bitmap picture) {
        Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        paint.setShader(new BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP));
        return paint;
    }

    /** @param paint with a shader made of the picture of all keys */
    void draw(Canvas canvas, Paint paint) {
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, moved.length, moved, 0, still, 0, null, 0, triangles, 0, triangles.length, paint);
    }
}
