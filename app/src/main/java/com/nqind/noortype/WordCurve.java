package com.nqind.noortype;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.util.SparseArray;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/** The word as a line through its keys, drawn from the first letter to the last, on top of the way that the fingers took. */
final class WordCurve {
    private static final double APPEAR = 0.16, LEAVE = 0.5;

    /** One word. It is drawn when it is done, and fades when the next one starts. */
    private static final class Word {
        final Path way = new Path();
        String text = "";
        final List<Path> pieces = new ArrayList<>();  // one for each color
        final Path whole = new Path();
        float[] streaks;  // see Shimmer
        final List<Float> lengths = new ArrayList<>();
        float length;
        final RectF bounds = new RectF();
        double since, left = Double.MAX_VALUE;
        boolean slid;  // words that are only tapped have no curve
    }

    private final Settings settings;
    private final Colors colors;
    private final float unit;
    private final Rainbow rainbow;
    private final Shimmer shimmer;  // or null
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final PathMeasure measure = new PathMeasure();
    private final Path part = new Path();
    private List<KeyBox> keys = new ArrayList<>();
    private Word word = new Word();
    private final SparseArray<Path> down = new SparseArray<>();  // the ways of the fingers that are not done
    private final List<Path> done = new ArrayList<>();  // those of the word
    private final PathMeasure way = new PathMeasure();
    private final List<Word> old = new ArrayList<>();

    /** @param rainbow for the colorful curve, or null */
    WordCurve(Settings settings, Colors colors, float unit, Rainbow rainbow) {
        this.settings = settings;
        this.colors = colors;
        this.unit = unit;
        this.rainbow = rainbow;
        shimmer = rainbow != null && settings.curve.equals("colorful") ? new Shimmer(unit) : null;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    void set(List<KeyBox> keys) {
        this.keys = keys;
        word = new Word();
        old.clear();
    }

    void down(int pointer, float x, float y) {
        if (settings.curve.equals("off")) return;
        Path path = new Path();
        path.moveTo(x, y);
        down.put(pointer, path);
    }

    void move(int pointer, float x, float y) {
        Path path = down.get(pointer);
        if (path != null) path.lineTo(x, y);
    }

    /** To be called before the listener makes a word of it. */
    void up(int pointer) {
        Path path = down.get(pointer);
        if (path == null) return;
        down.remove(pointer);
        add(path);
    }

    private void add(Path path) {
        way.setPath(path, false);
        word.slid |= way.getLength() > 25 * unit;
        word.way.addPath(path);
        done.add(path);
    }

    /** The word is done, but the last strokes belong to the next one. */
    void next(int strokes, double now) {
        List<Path> last = new ArrayList<>(done.subList(Math.max(done.size() - strokes, 0), done.size()));
        done.removeAll(last);
        word.way.reset();
        for (Path path : done) word.way.addPath(path);
        show("", now);
        forgetStrokes();
        for (Path path : last) add(path);
    }

    /** As if a finger had gone from key to key. */
    void swipe(String text) {
        forgetStrokes();
        for (char c : text.toCharArray()) {
            KeyBox key = find(c, 0);
            if (word.way.isEmpty()) word.way.moveTo(key.x, key.y);
            else word.way.lineTo(key.x, key.y);
        }
        word.slid = true;
    }

    void forgetStrokes() {
        done.clear();
        word.way.reset();
        word.slid = false;
    }

    /** @param text the word that the strokes stand for so far, or "" if it is done */
    void show(String text, double now) {
        if (settings.curve.equals("off") || word.text.equals(text)) return;
        Word next = new Word();
        next.text = text;
        next.since = now;
        if (!text.isEmpty()) {
            next.way.set(word.way);
            next.slid = word.slid;
            word.way.reset();
        } else {
            done.clear();
        }
        if (!word.text.isEmpty()) {
            word.left = now;
            old.add(word);
        }
        word = next;
        trace(next);
    }

    /** A split keyboard has some twice. @param near the one to be preferred */
    private KeyBox find(char c, float near) {
        String plain = Normalizer.normalize(String.valueOf(c == '\u2019' ? '\'' : Character.toLowerCase(c)), Normalizer.Form.NFD);
        KeyBox best = null;
        for (KeyBox k : keys) {
            if (!k.isLetter() || k.text.charAt(0) != plain.charAt(0)) continue;
            if (best == null || Math.abs(k.x - near) < Math.abs(best.x - near)) best = k;
        }
        return best;
    }

    /** A smooth line. The color changes halfway between two letters. */
    private void trace(Word w) {
        List<float[]> stops = new ArrayList<>();
        float[] start = new float[2];
        measure.setPath(w.way, false);
        measure.getPosTan(0, start, null);
        for (char c : w.text.toCharArray()) {
            KeyBox k = find(c, stops.isEmpty() ? start[0] : stops.get(stops.size() - 1)[0]);
            if (k != null) stops.add(new float[] {k.x, k.y});
        }
        if (stops.size() < 2) return;
        Path piece = new Path();
        piece.moveTo(stops.get(0)[0], stops.get(0)[1]);
        w.whole.moveTo(stops.get(0)[0], stops.get(0)[1]);
        for (int i = 0; i + 1 < stops.size(); ++i) {
            float[] from = stops.get(i), to = stops.get(i + 1);
            float quarter = (float) Math.hypot(to[0] - from[0], to[1] - from[1]) * 0.25f;
            float[] out = direction(stops, i), in = direction(stops, i + 1);
            float x1 = from[0] + out[0] * quarter, y1 = from[1] + out[1] * quarter, x2 = to[0] - in[0] * quarter, y2 = to[1] - in[1] * quarter;
            w.whole.cubicTo(x1, y1, x2, y2, to[0], to[1]);
            // Cut into two halves
            float mx = (x1 + x2) / 2, my = (y1 + y2) / 2, ax = (from[0] + x1) / 2, ay = (from[1] + y1) / 2, bx = (x2 + to[0]) / 2, by = (y2 + to[1]) / 2;
            float cx = (ax + mx) / 2, cy = (ay + my) / 2, dx = (mx + bx) / 2, dy = (my + by) / 2, hx = (cx + dx) / 2, hy = (cy + dy) / 2;
            piece.cubicTo(ax, ay, cx, cy, hx, hy);
            add(w, piece);
            piece = new Path();
            piece.moveTo(hx, hy);
            piece.cubicTo(dx, dy, bx, by, to[0], to[1]);
        }
        add(w, piece);
    }

    private void add(Word w, Path piece) {
        measure.setPath(piece, false);
        w.pieces.add(piece);
        w.lengths.add(measure.getLength());
        w.length += measure.getLength();
        RectF bounds = new RectF();
        piece.computeBounds(bounds, true);
        w.bounds.union(bounds);
    }

    /** At a letter, the line goes along the way from the last one to the next one. */
    private static float[] direction(List<float[]> stops, int i) {
        float[] from = stops.get(Math.max(i - 1, 0)), to = stops.get(Math.min(i + 1, stops.size() - 1));
        float x = to[0] - from[0], y = to[1] - from[1], length = (float) Math.hypot(x, y);
        return length < 1 ? new float[] {0, 0} : new float[] {x / length, y / length};
    }

    /** Whether it still changes. */
    boolean active(double now) {
        return !old.isEmpty() || !word.text.isEmpty() && now - word.since < drawingTime(word) + (shimmer == null ? 0.1 : 0.6);
    }

    private double drawingTime(Word w) {
        return Math.min(0.18 + w.length / unit / 540 * 0.1, 0.43);
    }

    void draw(Canvas canvas, double now) {
        if (settings.curve.equals("off")) return;
        if (shimmer != null) {
            drawShimmer(canvas, now);
            return;
        }
        old.removeIf(w -> now - w.left > LEAVE);
        for (Word w : old) {
            float t = (float) ((now - w.left) / LEAVE), zoom = 1 + 0.14f * t;
            canvas.save();
            canvas.scale(zoom, zoom, w.bounds.centerX(), w.bounds.centerY());
            draw(canvas, w, 1, (float) Math.pow(1 - t, 2.9));
            canvas.restore();
        }
        if (word.text.isEmpty()) return;
        double t = now - word.since;
        draw(canvas, word, (float) Math.min(t / drawingTime(word), 1), (float) Math.pow(Math.min(t / APPEAR, 1), 1.5));
    }

    private void drawShimmer(Canvas canvas, double now) {
        old.removeIf(w -> now - w.left > Shimmer.BURST);
        for (Word w : old) {
            if (!w.slid) continue;
            if (w.streaks == null) w.streaks = shimmer.streaks();
            shimmer.burst(canvas, rainbow.shader, w.whole, w.bounds, w.streaks, (float) ((now - w.left) / Shimmer.BURST));
        }
        if (word.text.isEmpty() || !word.slid) return;
        double t = now - word.since, all = drawingTime(word);
        shimmer.draw(canvas, rainbow.shader, word.whole, (float) Math.min(t / all, 1), t - all);
    }

    private void draw(Canvas canvas, Word w, float progress, float alpha) {
        if (alpha <= 0 || !w.slid) return;
        boolean thin = settings.curve.equals("thin"), colorful = settings.curve.equals("colorful");
        float wide = (thin ? 6 : 18) * unit;
        line.setStrokeWidth(18 * unit);
        line.setColor(colors.touch);
        line.setAlpha(Math.round(255 * 0.15f * alpha));
        canvas.drawPath(w.way, line);
        // Where pieces meet they cover each other, so they become see-through together.
        if (alpha < 1) canvas.saveLayerAlpha(w.bounds.left - wide, w.bounds.top - wide, w.bounds.right + wide, w.bounds.bottom + wide, Math.round(255 * alpha));
        line.setStrokeWidth(wide);
        float left = w.length * progress;
        for (int i = 0; i < w.pieces.size() && left > 0; ++i) {
            line.setColor(colorful ? colors.palette[i % colors.palette.length] : colors.accent);
            float length = w.lengths.get(i);
            if (left >= length) {
                canvas.drawPath(w.pieces.get(i), line);
            } else {
                part.reset();
                measure.setPath(w.pieces.get(i), false);
                measure.getSegment(0, left, part, true);
                canvas.drawPath(part, line);
            }
            left -= length;
        }
        if (alpha < 1) canvas.restore();
    }
}
