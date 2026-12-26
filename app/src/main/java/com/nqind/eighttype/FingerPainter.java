package com.nqind.eighttype;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Build;
import android.util.SparseArray;
import java.util.ArrayList;
import java.util.List;

/** What a finger leaves behind: a trail that fades, a disc that shrinks away, and rings. */
final class FingerPainter {
    private static final double TRAIL = 0.5, SHRINK = 0.44, RING = 0.34;
    private static final float DISC = 25, DISC_EDGE = 5.5f, CIRCLE = 63, CIRCLE_EDGE = 6;  // units, as all sizes

    /** One touch, from the start until nothing is left of it on the screen. */
    private static final class Mark {
        final KeyBox key;
        float[] x = new float[64], y = new float[64];
        double[] times = new double[64];
        int first, count;  // of the points that can still be seen
        double lifted = Double.MAX_VALUE;
        boolean slid;
        final float startX, startY;

        Mark(KeyBox key, float x, float y, double time) {
            this.key = key;
            startX = x;
            startY = y;
            add(x, y, time);
        }

        void add(float px, float py, double time) {
            while (first < count - 1 && times[first] < time - TRAIL) ++first;
            if (count == x.length) {  // starts again at the front, with more room if it is needed
                int kept = count - first, room = kept > count / 2 ? 2 * count : count;
                x = moved(x, new float[room], first, kept);
                y = moved(y, new float[room], first, kept);
                double[] t = new double[room];
                System.arraycopy(times, first, t, 0, kept);
                times = t;
                first = 0;
                count = kept;
            }
            x[count] = px;
            y[count] = py;
            times[count++] = time;
        }

        /** Rounds the corners, but starts and ends where the finger did. */
        float smooth(float[] of, int i) {
            i = Math.min(Math.max(i, first), count - 1);
            int wide = Math.min(Math.min(i - first, count - 1 - i), 8);
            float sum = 0;
            for (int k = i - wide; k <= i + wide; ++k) sum += of[k];
            return sum / (2 * wide + 1);
        }

        private static float[] moved(float[] from, float[] to, int first, int count) {
            System.arraycopy(from, first, to, 0, count);
            return to;
        }
    }

    private final Settings settings;
    private final Colors colors;
    private final KeyPainter keys;
    private final Rainbow rainbow;
    private final float unit;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), strip = new Paint();
    private final SparseArray<Mark> down = new SparseArray<>();
    private final List<Mark> lifted = new ArrayList<>();
    private final RectF box = new RectF();
    private float[] corners = new float[0];
    private int[] shades = new int[0];

    /** @param rainbow or null */
    FingerPainter(Settings settings, Colors colors, KeyPainter keys, Rainbow rainbow) {
        this.settings = settings;
        this.colors = colors;
        this.keys = keys;
        this.rainbow = rainbow;
        if (rainbow != null) line.setShader(rainbow.shader);
        unit = keys.unit;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
    }

    void down(int pointer, KeyBox key, float x, float y, double time) {
        down.put(pointer, new Mark(key, x, y, time));
    }

    void move(int pointer, float x, float y, double time) {
        Mark m = down.get(pointer);
        if (m == null) return;
        m.add(x, y, time);
        m.slid |= Math.hypot(x - m.startX, y - m.startY) > 15 * unit;
    }

    void up(int pointer, double time) {
        Mark m = down.get(pointer);
        if (m == null) return;
        m.lifted = time;
        lifted.add(m);
        down.remove(pointer);
    }

    /** Whether there is something to draw when no finger is down. */
    boolean active() {
        return !lifted.isEmpty();
    }

    /** Under the letters. */
    void drawKeys(Canvas canvas, double now) {
        lifted.removeIf(m -> now - m.lifted > TRAIL);
        if (!settings.cursor) return;
        for (Mark m : lifted) {
            float t = part(now - m.lifted, RING);
            if (m.slid || t >= 1) continue;
            // The key that was tapped lights up and stretches.
            box.set(m.key.bounds);
            box.inset(0, -box.height() * 0.25f * t);
            keys.drawPressed(canvas, box, shade(0.3f * (float) Math.pow(1 - t, 1.6)));
        }
    }

    void draw(Canvas canvas, double now) {
        for (int i = 0; i < down.size() + lifted.size(); ++i) {
            Mark m = i < down.size() ? down.valueAt(i) : lifted.get(i - down.size());
            if (settings.trail && m.slid) drawTrail(canvas, m, now);
            if (!settings.cursor) continue;
            float x = m.x[m.count - 1], y = m.y[m.count - 1];
            if (now < m.lifted) {
                drawCircle(canvas, x, y, rainbow != null ? 107 : CIRCLE, CIRCLE_EDGE, rainbow != null ? 0.25f : 0.15f);
                drawDisc(canvas, x, y, 1);
                continue;
            }
            float t = part(now - m.lifted, RING);
            if (t < 1) {
                float wide = 1.5f * (float) Math.pow(Math.min(t + 0.3f, 1), 0.7);
                drawCircle(canvas, x, y, CIRCLE * wide, 1.5f * CIRCLE_EDGE * wide, 0.6f * (float) Math.pow(1 - t, 1.6));
            }
            float left = 1 - part(now - m.lifted, SHRINK);
            if (left > 0) drawDisc(canvas, x, y, (float) Math.pow(left, 0.6));
        }
    }

    private static float part(double time, double of) {
        return (float) Math.min(Math.max(time / of, 0), 1);
    }

    private int shade(float alpha) {
        return Math.round(255 * alpha) << 24 | colors.touch & 0xffffff;
    }

    private void drawCircle(Canvas canvas, float x, float y, float radius, float edge, float alpha) {
        line.setColor(shade(alpha));
        line.setStrokeWidth(edge * unit);
        canvas.drawCircle(x, y, radius * unit, line);
    }

    private void drawDisc(Canvas canvas, float x, float y, float size) {
        fill.setColor(colors.touch);
        if (rainbow != null) fill.setShader(rainbow.shader);
        canvas.drawCircle(x, y, DISC * size * unit, fill);
        fill.setShader(null);
        fill.setColor(rainbow != null ? 0xff000000 | Rainbow.mix(rainbow.at(x, y), 0xffffff, 0.45f) : colors.disc);
        canvas.drawCircle(x, y, (DISC - DISC_EDGE) * size * unit, fill);
    }

    /** A strip with soft edges, thinner and paler where the finger was longer ago. */
    private void drawTrail(Canvas canvas, Mark m, double now) {
        int count = m.count - m.first;
        if (count < 2) return;
        if (Build.VERSION.SDK_INT < 29 || !canvas.isHardwareAccelerated()) {
            line.setStrokeWidth(5 * unit);
            for (int i = m.first + 1; i < m.count; ++i) {
                line.setColor(shade(0.8f * (1 - part(now - m.times[i], TRAIL))));
                canvas.drawLine(m.x[i - 1], m.y[i - 1], m.x[i], m.y[i], line);
            }
            return;
        }
        if (corners.length < 16 * count) {
            corners = new float[32 * count];
            shades = new int[16 * count];
        }
        int points = 0;
        float sideX = 0, sideY = 0;
        for (int i = m.first; i < m.count; ++i) {
            // Across the way from the last points to the next ones
            float x = m.smooth(m.x, i), y = m.smooth(m.y, i);
            float dx = m.smooth(m.x, i + 1) - m.smooth(m.x, i - 1), dy = m.smooth(m.y, i + 1) - m.smooth(m.y, i - 1), length = (float) Math.hypot(dx, dy);
            if (length > 0.01f) {
                sideX = -dy / length;
                sideY = dx / length;
            }
            float left = 1 - part(now - m.times[i], TRAIL), half = (1.5f + 1.5f * left) * unit;
            int solid = shade(0.8f * left);
            if (rainbow != null) solid = solid & 0xff000000 | rainbow.at(x, y);
            int clear = solid & 0xffffff;
            points = corner(points, x, y, sideX, sideY, -half - 1, clear);
            points = corner(points, x, y, sideX, sideY, -half, solid);
            points = corner(points, x, y, sideX, sideY, half, solid);
            points = corner(points, x, y, sideX, sideY, half + 1, clear);
        }
        strip.setColor(Color.WHITE);
        canvas.drawVertices(Canvas.VertexMode.TRIANGLES, 2 * points, corners, 0, null, 0, shades, 0, triangles(count), 0, 18 * (count - 1), strip);
    }

    private int corner(int at, float x, float y, float sideX, float sideY, float by, int color) {
        corners[2 * at] = x + sideX * by;
        corners[2 * at + 1] = y + sideY * by;
        shades[at] = color;
        return at + 1;
    }

    private short[] triangles = new short[0];

    /** Between points of four corners each. */
    private short[] triangles(int count) {
        if (triangles.length >= 18 * (count - 1)) return triangles;
        triangles = new short[36 * count];
        for (int i = 0; i < 2 * count; ++i) {
            for (int band = 0; band < 3; ++band) {
                int c = 4 * i + band, at = 18 * i + 6 * band;
                int[] corners = {c, c + 1, c + 4, c + 1, c + 4, c + 5};
                for (int k = 0; k < 6; ++k) triangles[at + k] = (short) corners[k];
            }
        }
        return triangles;
    }
}
