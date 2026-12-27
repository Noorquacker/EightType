package com.nqind.noortype;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import java.util.List;

/**
 * A few emoji above the finger that called them, as in Nintype 1. The one it is lifted from is taken, and anywhere else, none is.
 */
final class QuickEmoji {
    static final int COLUMNS = 8, MOST = 3 * COLUMNS;
    private static final double RISE = 0.12;  // seconds
    private static final float WIDEST = 1.4f;  // of a cell, in heights: thumbs do not reach far on wide screens

    /** Whether it waits for another touch if the finger was lifted before it came here. */
    final boolean stays;
    /** Whether the first ones are in the top row, or in the lowest, where the finger comes from */
    private final boolean fromTop;
    private final List<String> all;
    private final String none;  // to be said if there are none
    private final Colors colors;
    private final float unit, cellWidth, cellHeight;
    private final int rows;
    private final RectF bounds;
    private final double start;
    private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF cell = new RectF();
    private int chosen = -1;
    private boolean entered;

    /** @param x where its middle should be @param width of all keys @param bottom where the lowest row of keys begins */
    QuickEmoji(Colors colors, List<String> emoji, String none, boolean stays, boolean fromTop, float x, float width, float bottom, float row, float unit, double time) {
        this.colors = colors;
        this.none = none;
        this.stays = stays;
        this.fromTop = fromTop;
        this.unit = unit;
        all = emoji.subList(0, Math.min(emoji.size(), MOST));
        cellWidth = Math.min(width / COLUMNS, row * WIDEST);
        cellHeight = row;
        rows = Math.max((all.size() + COLUMNS - 1) / COLUMNS, 1);
        int columns = all.isEmpty() ? COLUMNS : Math.min(all.size(), COLUMNS);
        float wide = columns * cellWidth, left = Math.min(Math.max(x - wide / 2, 0), width - wide);
        bounds = new RectF(left, bottom - rows * row, left + wide, bottom);
        start = time;
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(colors.text);
    }

    boolean isEmpty() {
        return all.isEmpty();
    }

    /** The finger is there now. True if another one is chosen than before. */
    boolean move(float x, float y) {
        int old = chosen, column = (int) Math.floor((x - bounds.left) / cellWidth), row = (int) Math.floor((y - bounds.top) / cellHeight);
        int index = turned(row) * COLUMNS + column;
        chosen = bounds.contains(x, y) && index < all.size() ? index : -1;
        entered |= chosen >= 0;
        return chosen != old && chosen >= 0;
    }

    /** Another finger is there now, which decides. */
    void enter() {
        entered = true;
    }

    boolean waits() {
        return stays && !entered;
    }

    /** Or "" */
    String chosen() {
        return chosen < 0 ? "" : all.get(chosen);
    }

    boolean rises(double time) {
        return time - start < RISE;
    }

    void draw(Canvas canvas, double time) {
        float left = (float) Math.min(Math.max(1 - (time - start) / RISE, 0), 1), gap = 3 * unit, corner = 10 * unit;
        canvas.save();
        if (left > 0) canvas.clipRect(bounds);
        canvas.translate(0, left * left * bounds.height());
        fill.setColor(colors.background);
        canvas.drawRoundRect(bounds, corner, corner, fill);
        fill.setColor(colors.choice & 0xffffff | 0x60000000);
        canvas.drawRoundRect(bounds, corner, corner, fill);
        if (all.isEmpty()) {
            text.setTextSize(cellHeight * 0.25f);
            CharSequence fits = TextUtils.ellipsize(none, text, bounds.width() - 4 * gap, TextUtils.TruncateAt.END);
            drawText(canvas, fits.toString(), bounds.centerX(), bounds.centerY());
        }
        text.setTextSize(Math.min(cellWidth, cellHeight) * 0.6f);
        for (int i = 0; i < all.size(); ++i) {
            place(i);
            if (i == chosen) continue;
            drawText(canvas, all.get(i), cell.centerX(), cell.centerY());
        }
        if (chosen >= 0) {
            // Larger, and above the finger that is on it
            place(chosen);
            float size = Math.min(cellWidth, cellHeight), up = cellHeight * 1.1f, half = size * 0.68f;
            float x = Math.max(cell.centerX(), half);
            fill.setColor(colors.accent);
            canvas.drawRoundRect(cell.left + gap, cell.top + gap, cell.right - gap, cell.bottom - gap, corner, corner, fill);
            canvas.drawRoundRect(x - half, cell.centerY() - up - half, x + half, cell.centerY() - up + half, corner, corner, fill);
            text.setTextSize(size * 0.95f);
            drawText(canvas, all.get(chosen), x, cell.centerY() - up);
        }
        canvas.restore();
    }

    /** From rows of the list to rows from the top, and back */
    private int turned(int row) {
        return fromTop ? row : rows - 1 - row;
    }

    private void place(int i) {
        float x = bounds.left + i % COLUMNS * cellWidth, y = bounds.top + turned(i / COLUMNS) * cellHeight;
        cell.set(x, y, x + cellWidth, y + cellHeight);
    }

    private void drawText(Canvas canvas, String s, float x, float y) {
        canvas.drawText(s, x, y - (text.ascent() + text.descent()) / 2, text);
    }
}
