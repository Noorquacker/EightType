package com.nqind.noortype;

/**
 * The keyboard around one thumb, as in Nintype: the far side hangs down, and the lower a row, the shorter it is. The third next to the thumb
 * hardly changes, as the thumb gets everywhere there. Everything else goes on with straight rows; only what is drawn is bent, and touches
 * are straightened. The free corner below is for other keys.
 */
final class Arc {
    private static final float SHORTER = 0.25f;  // at the end of the letters, of the width
    /** But lower rows are spread again, away from the thumb: by how much, for places among the letters, from 0 to 1 */
    private static final float[] PLACES = {0.25f, 0.5f, 0.75f}, SPREAD = {0, 0.05f, 0.07f};
    private static final double CURVE = 2.3;
    private static final int LETTER_ROWS = 3, STEPS = 12;

    /** The thumb is at the left. */
    final boolean left;
    private final float width, top, row, lower;
    /** The results of bend() and straighten() */
    float x, y;

    /** @param top of the first row of letters @param bend how much lower the far side is, in rows */
    Arc(boolean left, float width, float top, float row, float bend) {
        this.left = left;
        this.width = width;
        this.top = top;
        this.row = row;
        lower = bend * row;
    }

    /** From straight rows to the screen */
    void bend(float fromX, float fromY) {
        bend(fromX, fromY, fromY);
    }

    /** The same for a part of something that stays upright. @param middle of it, from top to bottom */
    void bend(float fromX, float fromY, float middle) {
        float thumb = left ? 0 : width;
        x = thumb + (fromX - thumb) * wide(down(middle));
        y = fromY + hangs(fromX);
    }

    /** And back. How low it hangs depends on the place in the row, and that on the row, so it comes closer step by step. */
    void straighten(float fromX, float fromY) {
        float thumb = left ? 0 : width, wantedX = fromX, wantedY = fromY;
        x = fromX;
        for (int i = 0; i < STEPS; ++i) {
            y = wantedY - hangs(x);
            x = thumb + (wantedX - thumb) / wide(down(y));
        }
    }

    /** Where the lowest row of letters ends on the screen */
    float edge(float atX) {
        float thumb = left ? 0 : width;
        return top + LETTER_ROWS * row + hangs(thumb + (atX - thumb) / wide(1 - 0.5f / LETTER_ROWS));
    }

    /** From 0 above the letters to 1 below them */
    private float down(float y) {
        return Math.min(Math.max((y - top) / (LETTER_ROWS * row), 0), 1);
    }

    /** How long a row is there, where 1 is the usual length */
    private static float wide(float down) {
        float spread = SPREAD[SPREAD.length - 1];
        for (int i = PLACES.length - 2; i >= 0 && down < PLACES[i + 1]; --i) {
            float part = Math.max((down - PLACES[i]) / (PLACES[i + 1] - PLACES[i]), 0);
            spread = SPREAD[i] + (SPREAD[i + 1] - SPREAD[i]) * part;
        }
        return (1 - SHORTER * down) * (1 + spread);
    }

    private float hangs(float x) {
        float far = Math.min(Math.max(left ? x / width : 1 - x / width, 0), 1);
        return lower * (float) Math.pow(far, CURVE);
    }
}
