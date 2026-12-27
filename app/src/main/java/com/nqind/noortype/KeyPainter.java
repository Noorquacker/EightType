package com.nqind.noortype;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ComposeShader;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;
import com.nqind.noortype.engine.SwipeKeyboard.Shift;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * The keys themselves. They are drawn once into pictures, their shapes, their edges and what is on them, which are then put on the
 * screen on every frame, bent if fingers are near.
 */
final class KeyPainter {
    private final Context context;
    private final Settings settings;
    private final Colors colors;
    private final Rainbow rainbow;  // or null
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), label = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseArray<Drawable> icons = new SparseArray<>();
    private final Matrix place = new Matrix();

    private List<KeyBox> keys;
    private int width, height;
    private float row;
    final float unit;
    private final float gap;  // around the shape of a key
    private final float corner;
    /** The usual size of a key, which text is a part of */
    private float size;
    private int enterIcon;
    private Shift shift = Shift.NONE;
    private boolean pecking;

    private KeyMesh mesh;
    private Bitmap shapes;
    private final Bitmap[] labels = new Bitmap[Shift.values().length];
    private Paint shapesPaint;
    private final Paint[] labelsPaint = new Paint[labels.length];
    private Paint light;
    private RadialGradient spot;
    private Shader near, lightColors;  // the light without color, and the rainbow it has got

    /** @param unit of Pulls, in pixels @param rainbow for the light, or null */
    KeyPainter(Context context, Settings settings, Colors colors, float unit, Rainbow rainbow) {
        this.context = context;
        this.settings = settings;
        this.colors = colors;
        this.rainbow = rainbow;
        this.unit = unit;
        gap = colors.gap * unit;
        corner = colors.corner * unit;
        label.setTextAlign(Paint.Align.CENTER);
        label.setTypeface(settings.typeface(context));
        line.setStyle(Paint.Style.STROKE);
    }

    /** @param key the width of a letter @param row the height of one */
    void set(List<KeyBox> keys, int width, int height, float key, float row, int enterIcon) {
        this.keys = keys;
        this.width = width;
        this.height = height;
        this.row = row;
        this.enterIcon = enterIcon;
        size = Math.min(row, key * 1.3f);
        mesh = KeyMesh.POSSIBLE ? new KeyMesh(keys, unit) : null;
        shapes = null;
        Arrays.fill(labels, null);
        light = null;
    }

    void setShift(Shift shift) {
        this.shift = shift;
    }

    /** In peck mode every key has an outline. */
    void setPecking(boolean pecking) {
        if (this.pecking != pecking) {
            shapes = null;
            Arrays.fill(labels, null);
        }
        this.pecking = pecking;
    }

    private Bitmap picture() {
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
    }

    private void drawPictures() {
        if (shapes == null) {
            shapes = picture();
            Canvas canvas = new Canvas(shapes);
            for (KeyBox k : keys) {
                boolean usual = k.kind == KeyBox.Kind.TEXT || k.kind == KeyBox.Kind.SPACE, bare = colors.bareBottom && k.bounds.bottom > height - 1;
                if (!bare) drawKey(canvas, k.bounds, usual ? colors.key : colors.special, usual ? colors.keyBottom : colors.specialBottom);
                if (k.kind == KeyBox.Kind.SPACE && !settings.borders && !settings.speed && !settings.compact) drawSpace(canvas, k.bounds);
                int outline = pecking ? colors.outline : bare ? 0 : colors.slideOutline;
                if (outline >>> 24 > 0) drawOutline(canvas, k.bounds, outline, 2);
            }
            shapesPaint = KeyMesh.paint(shapes);
        }
        int s = shift.ordinal();
        if (labels[s] == null) {
            labels[s] = picture();
            Canvas canvas = new Canvas(labels[s]);
            for (KeyBox k : keys) drawLabel(canvas, k);
            labelsPaint[s] = KeyMesh.paint(labels[s]);
        }
    }

    /** What is under the curve of the word: call this before drawLabels(). */
    void drawShapes(Canvas canvas, Pulls pulls) {
        drawPictures();
        if (colors.stripe >>> 24 > 0) {
            fill.setColor(colors.stripe);
            for (float y = row; y < height - 1; y += 2 * row) canvas.drawRect(0, y, width, y + row, fill);
        }
        boolean bent = isBent(canvas, pulls);
        if (bent) mesh.bend(pulls, settings.jiggle, settings.sink);
        if (bent) mesh.draw(canvas, shapesPaint);
        else canvas.drawBitmap(shapes, 0, 0, null);
        if (KeyMesh.POSSIBLE && canvas.isHardwareAccelerated() && settings.light > 0) drawLight(canvas, pulls);
    }

    void drawLabels(Canvas canvas, Pulls pulls) {
        if (isBent(canvas, pulls)) mesh.draw(canvas, labelsPaint[shift.ordinal()]);
        else canvas.drawBitmap(labels[shift.ordinal()], 0, 0, null);
    }

    private boolean isBent(Canvas canvas, Pulls pulls) {
        return mesh != null && canvas.isHardwareAccelerated() && (settings.jiggle != 0 || settings.sink != 0) && pulls.active();
    }

    /** The keys around a finger shine at their edges, in a ring that flares up and gets wider when it goes. */
    private void drawLight(Canvas canvas, Pulls pulls) {
        if (!pulls.active()) return;
        if (light == null) light = rainbow == null ? softLight() : rainbowLight();
        if (rainbow != null && lightColors != rainbow.shader) {
            lightColors = rainbow.shader;
            light.setShader(new ComposeShader(near, lightColors, PorterDuff.Mode.SRC_IN));
        }
        for (int i = 0; i < 2; ++i) {
            float activity = pulls.activity(i);
            if (activity == 0) continue;
            float radius = ((rainbow == null ? 90 : 120) + 60 * (1 - activity)) * unit;
            place.setScale(radius, radius);
            place.postTranslate(pulls.x(i) * unit, pulls.y(i) * unit);
            spot.setLocalMatrix(place);
            float strength = rainbow == null ? activity * (2 - 1.5f * activity) * settings.light : Math.min(activity * 1.7f * settings.light, 1);
            light.setAlpha(Math.round(255 * strength));
            if (isBent(canvas, pulls)) mesh.draw(canvas, light);
            else canvas.drawRect(0, 0, width, height, light);
        }
    }

    private Paint softLight() {
        Bitmap edges = picture();
        Canvas canvas = new Canvas(edges);
        line.setStrokeCap(Paint.Cap.BUTT);
        line.setColor(colors.light);
        line.setAlpha(7);
        for (int i = 1; i <= 20; ++i) {  // brighter to the outside
            line.setStrokeWidth(2 * i * unit);
            for (KeyBox k : keys) {
                shape(k.bounds, 0);
                canvas.save();
                canvas.clipRect(shape);
                canvas.drawRoundRect(shape, corner, corner, line);
                canvas.restore();
            }
        }
        spot = new RadialGradient(0, 0, 1, new int[] {0x00ffffff, 0x30ffffff, Color.WHITE, 0x00ffffff}, new float[] {0, 0.35f, 0.65f, 1}, Shader.TileMode.CLAMP);
        return near(edges);
    }

    /** Thin and bright, in the color of the place. */
    private Paint rainbowLight() {
        Bitmap edges = picture();
        Canvas canvas = new Canvas(edges);
        for (KeyBox k : keys) drawOutline(canvas, k.bounds, colors.light, 2.5f);
        spot = new RadialGradient(0, 0, 1, new int[] {Color.WHITE, Color.WHITE, 0x00ffffff}, new float[] {0, 0.55f, 1}, Shader.TileMode.CLAMP);
        lightColors = null;
        return near(edges);
    }

    /** Only where the spot is. */
    private Paint near(Bitmap edges) {
        Paint paint = KeyMesh.paint(edges);
        near = new ComposeShader(paint.getShader(), spot, PorterDuff.Mode.DST_IN);
        paint.setShader(near);
        return paint;
    }

    // Single keys

    private final RectF shape = new RectF();

    private void shape(RectF bounds, float smaller) {
        shape.set(bounds);
        shape.inset(gap + smaller, gap + smaller);
    }

    private void drawKey(Canvas canvas, RectF bounds, int top, int bottom) {
        if ((top | bottom) >>> 24 == 0) return;
        if (top != bottom) fill.setShader(new LinearGradient(0, bounds.top, 0, bounds.bottom, top, bottom, Shader.TileMode.CLAMP));
        drawShape(canvas, bounds, top != bottom ? 0xff000000 : top);
        fill.setShader(null);
        if (colors.shine == 0 && colors.shadow == 0) return;
        // As if the key was raised, and lit from above
        int[] edge = {Math.round(255 * colors.shine) << 24 | 0xffffff, 0x00ffffff, 0, Math.round(255 * colors.shadow) << 24};
        line.setShader(new LinearGradient(0, bounds.top + gap, 0, bounds.bottom - gap, edge, new float[] {0, 0.3f, 0.7f, 1}, Shader.TileMode.CLAMP));
        drawOutline(canvas, bounds, 0xff000000, 2);
        line.setShader(null);
    }

    void drawShape(Canvas canvas, RectF bounds, int color) {
        fill.setColor(color);
        shape(bounds, 0);
        canvas.drawRoundRect(shape, corner, corner, fill);
    }

    /** @param wide in units */
    private void drawOutline(Canvas canvas, RectF bounds, int color, float wide) {
        float half = wide / 2 * unit;
        shape(bounds, half);
        line.setColor(color);
        line.setStrokeWidth(wide * unit);
        canvas.drawRoundRect(shape, corner, corner, line);
    }

    /** The key is pressed or on. */
    void drawPressed(Canvas canvas, RectF bounds, int color) {
        if (rainbow != null) fill.setShader(rainbow.shader);
        drawShape(canvas, bounds, color);
        fill.setShader(null);
    }

    private void drawSpace(Canvas canvas, RectF bounds) {
        line.setColor(colors.hint);
        line.setStrokeWidth(2 * unit);
        line.setStrokeCap(Paint.Cap.ROUND);
        canvas.drawLine(bounds.left + bounds.width() * 0.2f, bounds.centerY(), bounds.right - bounds.width() * 0.2f, bounds.centerY(), line);
    }

    private void drawLabel(Canvas canvas, KeyBox k) {
        RectF b = k.bounds;
        int icon = icon(k.kind);
        if (icon != 0) {
            Drawable image = icons.get(icon);
            if (image == null) icons.put(icon, image = context.getDrawable(icon).mutate());
            image.setTint(k.kind == KeyBox.Kind.PECK && pecking ? colors.accent : colors.letters);
            int half = Math.round(size * 0.2f), x = Math.round(b.centerX()), y = Math.round(b.centerY());
            image.setBounds(x - half, y - half, x + half, y + half);
            image.draw(canvas);
            return;
        }
        String text = k.isLetter() && shift != Shift.NONE ? k.text.toUpperCase() : k.text;
        label.setTextSize(size * (text.length() > 1 ? 0.3f : settings.roundLetters ? 0.52f : 0.42f));
        float wide = label.measureText(text), room = b.width() - 4 * gap;
        if (wide > room) label.setTextSize(label.getTextSize() * room / wide);
        drawText(canvas, text, b.centerX(), b.centerY() + (k.hint.isEmpty() ? 0 : size * 0.03f), colors.letters);
        if (k.hint.isEmpty()) return;
        label.setTextSize(size * 0.2f);
        drawText(canvas, k.hint, b.centerX(), b.top + size * 0.2f, colors.hint);
    }

    /** In the space bar, or a part of it: words per minute, and below that how long it has been. */
    void drawSpeed(Canvas canvas, RectF bounds, float wordsPerMinute, double seconds) {
        int pale = colors.letters & 0xffffff | 0x80000000;
        String words = Math.round(wordsPerMinute) + " wpm";
        label.setTextSize(size * 0.56f);
        label.setTextSize(size * 0.56f * Math.min((bounds.width() - 4 * gap) / label.measureText(words), 1));
        drawText(canvas, words, bounds.centerX(), bounds.centerY() - size * 0.06f, pale);
        label.setTextSize(size * 0.17f);
        long all = Math.round(seconds);
        drawText(canvas, String.format(Locale.ROOT, "%d:%02d", all / 60, all % 60), bounds.centerX(), bounds.bottom - size * 0.2f, pale);
    }

    private int icon(KeyBox.Kind kind) {
        switch (kind) {
            case SHIFT: return shift == Shift.LOCK ? R.drawable.caps : R.drawable.shift;
            case BACKSPACE: return R.drawable.backspace;
            case EMOJI: return R.drawable.emoji;
            case NUMBERS: return R.drawable.numbers;
            case PECK: return R.drawable.peck;
            case ENTER: return enterIcon;
            default: return 0;
        }
    }

    private void drawText(Canvas canvas, String text, float x, float y, int color) {
        label.setColor(color);
        canvas.drawText(text, x, y - (label.ascent() + label.descent()) / 2, label);
    }

    /** One of a long press. */
    void drawChoice(Canvas canvas, RectF bounds, char c, boolean chosen) {
        drawShape(canvas, bounds, chosen ? colors.accent : colors.choice);
        label.setTextSize(size * (settings.roundLetters ? 0.52f : 0.42f));
        drawText(canvas, String.valueOf(shift == Shift.NONE ? c : Character.toUpperCase(c)), bounds.centerX(), bounds.centerY(), colors.text);
    }
}
