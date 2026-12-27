package com.nqind.noortype;

import android.content.SharedPreferences;
import android.util.DisplayMetrics;

/** How large the keyboard is, and where its keys are. There is one for upright and one for wide screens. */
final class Shape {
    enum Kind { FULL, ONE_HAND, SPLIT }

    private static final String WIDE = "wide_", KIND = "layout", HAND = "hand", LEFT = "hand_left", GAP = "gap", HEIGHT = "height", RAISE = "raise";
    private static final int USUAL_HAND = 85, USUAL_GAP = 20, USUAL_WIDE_GAP = 35, USUAL_HEIGHT = 170, USUAL_WIDE_HEIGHT = 440;
    private static final float HIGHEST = 0.44f;  // of an upright screen, for all rows together

    final boolean wide;
    final Kind kind;
    /** Its width for one hand, in percent of the screen's, and whether it is at the left */
    final int hand;
    final boolean left;
    /** Between the halves, in percent of the width */
    final int gap;
    /** Of a row in thousandths of the screen's width, or of all rows in thousandths of its height if it is wide */
    final int height;
    /** The room below the keys, in dp */
    final int raise;

    private Shape(boolean wide, Kind kind, int hand, boolean left, int gap, int height, int raise) {
        this.wide = wide;
        this.kind = kind;
        this.hand = within(hand, 50, 95);
        this.left = left;
        this.gap = within(gap, 6, wide ? 60 : 40);  // or the keys get too narrow
        this.height = wide ? within(height, 250, 620) : within(height, 100, 220);
        this.raise = within(raise, 0, 120);
    }

    private static int within(int value, int least, int most) {
        return Math.min(Math.max(value, least), most);
    }

    static Shape usual(boolean wide) {
        return new Shape(wide, Kind.FULL, USUAL_HAND, false, wide ? USUAL_WIDE_GAP : USUAL_GAP, wide ? USUAL_WIDE_HEIGHT : USUAL_HEIGHT, 0);
    }

    static boolean isWide(DisplayMetrics screen) {
        return screen.widthPixels > screen.heightPixels;
    }

    /** Whether a setting is about this. */
    static boolean isPart(String setting) {
        String name = setting.startsWith(WIDE) ? setting.substring(WIDE.length()) : setting;
        return name.equals(KIND) || name.equals(HAND) || name.equals(LEFT) || name.equals(GAP) || name.equals(HEIGHT) || name.equals(RAISE);
    }

    static Shape read(SharedPreferences s, boolean wide) {
        String start = wide ? WIDE : "", name = s.getString(start + KIND, "");
        Shape usual = usual(wide);
        Kind kind = name.equals("one_hand") ? Kind.ONE_HAND : name.equals("split") ? Kind.SPLIT : Kind.FULL;
        return new Shape(wide, kind, s.getInt(start + HAND, usual.hand), s.getBoolean(start + LEFT, usual.left), s.getInt(start + GAP, usual.gap),
                s.getInt(start + HEIGHT, usual.height), s.getInt(start + RAISE, usual.raise));
    }

    void write(SharedPreferences s) {
        String start = wide ? WIDE : "", name = kind == Kind.ONE_HAND ? "one_hand" : kind == Kind.SPLIT ? "split" : "full";
        s.edit().putString(start + KIND, name).putInt(start + HAND, hand).putBoolean(start + LEFT, left).putInt(start + GAP, gap)
                .putInt(start + HEIGHT, height).putInt(start + RAISE, raise).apply();
    }

    Shape with(Kind kind) {
        return new Shape(wide, kind, hand, left, gap, height, raise);
    }

    Shape withHand(int hand, boolean left) {
        return new Shape(wide, Kind.ONE_HAND, hand, left, gap, height, raise);
    }

    Shape withGap(int gap) {
        return new Shape(wide, Kind.SPLIT, hand, left, gap, height, raise);
    }

    Shape withRaise(int raise) {
        return new Shape(wide, kind, hand, left, gap, height, raise);
    }

    /** @param row its height in pixels */
    Shape withRowHeight(float row, int rows, DisplayMetrics screen) {
        float part = wide ? row * rows / screen.heightPixels : row / screen.widthPixels;
        return new Shape(wide, kind, hand, left, gap, Math.round(1000 * part), raise);
    }

    /** In pixels. Upright, the keyboard leaves half of the screen free in any case. */
    float rowHeight(int rows, DisplayMetrics screen) {
        if (wide) return screen.heightPixels * height / 1000f / rows;
        return Math.min(screen.widthPixels * height / 1000f, screen.heightPixels * HIGHEST / rows);
    }

    /** Where the only one is: -1 at the left, 1 at the right, 0 if there are two */
    int thumb() {
        return kind != Kind.ONE_HAND ? 0 : left ? -1 : 1;
    }

    /** What the gap takes of the width, from 0 to 1 */
    float gapPart() {
        return kind == Kind.SPLIT ? gap / 100f : 0;
    }
}
