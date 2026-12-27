package com.nqind.noortype;

/**
 * The keyboard around one thumb, as in Nintype: the far side hangs down, and the lower a row, the closer it is to the thumb. Everything
 * else goes on with straight rows; only what is drawn is bent, and touches are straightened. The free corner below is for other keys.
 */
final class Arc {
    /** What the lowest row of letters is shorter, of the width; it is one row lower at its far end. */
    static final float SHORTER = 0.25f;
    private static final double CURVE = 2.3;
    private static final int LETTER_ROWS = 3, STEPS = 12;

    /** The thumb is at the left. */
    final boolean left;
    private final float width, top, row;
    /** The results of bend() and straighten() */
    float x, y;

    /** @param top of the first row of letters */
    Arc(boolean left, float width, float top, float row) {
        this.left = left;
        this.width = width;
        this.top = top;
        this.row = row;
    }

    /** From straight rows to the screen */
    void bend(float fromX, float fromY) {
        float far = far(fromX);
        x = fromX + (left ? -1 : 1) * SHORTER * width * down(fromY) * far;
        y = fromY + hangs(far);
    }

    /** And back. How low it hangs depends on the place in the row, and that on the row, so it comes closer step by step. */
    void straighten(float fromX, float fromY) {
        float thumb = left ? 0 : width, wantedX = fromX, wantedY = fromY;
        x = fromX;
        for (int i = 0; i < STEPS; ++i) {
            y = wantedY - hangs(far(x));
            x = thumb + (wantedX - thumb) / (1 - SHORTER * down(y));
        }
    }

    /** Where the letters end on the screen */
    float edge(float atX) {
        float thumb = left ? 0 : width;
        return top + LETTER_ROWS * row + hangs(far(thumb + (atX - thumb) / (1 - SHORTER)));
    }

    /** From 0 at the thumb to 1 */
    private float far(float x) {
        return Math.min(Math.max(left ? x / width : 1 - x / width, 0), 1);
    }

    /** From 0 above the letters to 1 below them */
    private float down(float y) {
        return Math.min(Math.max((y - top) / (LETTER_ROWS * row), 0), 1);
    }

    private float hangs(float far) {
        return row * (float) Math.pow(far, CURVE);
    }
}
