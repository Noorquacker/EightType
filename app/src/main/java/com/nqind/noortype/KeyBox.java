package com.nqind.noortype;

import android.graphics.RectF;

/**
 * One key: what it does, what is on it, and where it is. With an Arc, `bounds` is its place in the straight rows, which the engine knows, and
 * the rest is about the screen.
 */
final class KeyBox {
    enum Kind { TEXT, SHIFT, BACKSPACE, SYMBOLS, MORE, NUMBERS, EMOJI, SPACE, PECK, ENTER }

    final Kind kind;
    final String text;
    final RectF bounds;
    private final boolean letter;
    String hint = "";
    /** If it is not bent like the others; of the space bar, what is a rectangle of it */
    RectF place;
    /** Its middle on the screen */
    float x, y;

    KeyBox(Kind kind, String text, boolean letter, RectF bounds) {
        this.kind = kind;
        this.letter = letter;
        this.text = text;
        this.bounds = bounds;
    }

    void setMiddle(Arc arc) {
        x = place != null ? place.centerX() : bounds.centerX();
        y = place != null ? place.centerY() : bounds.centerY();
        if (arc == null || place != null) return;
        arc.bend(x, y);
        x = arc.x;
        y = arc.y;
    }

    boolean isLetter() {
        return kind == Kind.TEXT && letter;
    }
}
