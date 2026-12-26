package com.nqind.eighttype;

import android.graphics.RectF;

/** One key: what it does, what is on it, and where it is. */
final class KeyBox {
    enum Kind { TEXT, SHIFT, BACKSPACE, SYMBOLS, MORE, NUMBERS, EMOJI, SPACE, PECK, ENTER }

    final Kind kind;
    final String text;
    final RectF bounds;
    private final boolean letter;
    String hint = "";

    KeyBox(Kind kind, String text, boolean letter, RectF bounds) {
        this.kind = kind;
        this.letter = letter;
        this.text = text;
        this.bounds = bounds;
    }

    boolean isLetter() {
        return kind == Kind.TEXT && letter;
    }
}
