package com.nqind.noortype;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Build;
import java.util.List;

/** Draws a picture of all keys, in straight rows, so that each of them can bend or be elsewhere. Every key is a grid of its own. */
final class KeyMesh {
    private static final int CELLS = 4, POINTS = CELLS + 1;
    /** Canvas.drawVertices() needs that on the graphics chip. */
    static final boolean POSSIBLE = Build.VERSION.SDK_INT >= 29;

    private final List<KeyBox> keys;
    private final float unit;
    private final float[] still, resting, moved;  // x, y of each point: in the picture, on the screen, and there with fingers around
    private final short[] triangles;

    /** @param unit of Pulls, in pixels @param arc or null */
    KeyMesh(List<KeyBox> keys, float unit, Arc arc) {
        this.keys = keys;
        this.unit = unit;
        still = new float[keys.size() * POINTS * POINTS * 2];
        resting = arc == null ? still : new float[still.length];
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
            if (arc != null) rest(key, arc, 2 * first);
            for (int i = 0; i < CELLS * CELLS; ++i) {
                int corner = first + i / CELLS * POINTS + i % CELLS;
                for (int c : new int[] {0, 1, POINTS, 1, POINTS, POINTS + 1}) triangles[t++] = (short) (corner + c);
            }
        }
    }

    private void rest(KeyBox key, Arc arc, int at) {
        RectF p = key.place;
        for (int i = 0; i < POINTS * POINTS; ++i, at += 2) {
            if (p == null) {
                arc.bend(still[at], still[at + 1], key.bounds.centerY());
                resting[at] = arc.x;
                resting[at + 1] = arc.y;
                continue;
            }
            float x = p.left + p.width() * (i % POINTS) / CELLS, top = key.kind == KeyBox.Kind.SPACE ? arc.edge(x) : p.top;
            resting[at] = x;
            resting[at + 1] = top + (p.bottom - top) * (i / POINTS) / CELLS;
        }
    }

    /** @param jiggle the level for Pulls.at() @param sink from 0 to 1 */
    void bend(Pulls pulls, float jiggle, float sink) {
        int at = 0;
        for (KeyBox key : keys) {
            float down = sink == 0 ? 0 : sink * unit * pulls.sink(key.x / unit, key.y / unit, 54);
            for (int i = 0; i < POINTS * POINTS; ++i, at += 2) {
                pulls.at(resting[at] / unit, resting[at + 1] / unit, jiggle);
                moved[at] = resting[at] + pulls.x * unit;
                moved[at + 1] = resting[at + 1] + pulls.y * unit + down;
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
        draw(canvas, 0, keys.size(), paint);
    }

    /** Some of them */
    void draw(Canvas canvas, int first, int count, Paint paint) {
        int each = CELLS * CELLS * 6;
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, moved.length, moved, 0, still, 0, null, 0, triangles, first * each, count * each, paint);
    }
}
