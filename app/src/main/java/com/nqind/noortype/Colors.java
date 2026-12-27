package com.nqind.noortype;

import com.nqind.noortype.Theme.Part;

/** What is drawn with: a theme, and what the settings make of it. */
final class Colors {
    /** The background and the keys may change from top to bottom. */
    final int background, bottom, key, keyBottom, special, specialBottom;
    /** On every second row */
    final int stripe;
    /** Of what is on the keys and in the bar */
    final int letters, hint;
    /** In panels, on what can be pressed there */
    final int text, choice;
    /** Of what is chosen */
    final int accent;
    /** Of the keys, in peck mode and in slide mode */
    final int outline, slideOutline;
    /** What fingers leave behind, and the light on the edges of keys */
    final int touch, light;
    /** The inside of the disc at the finger */
    final int disc;
    /** Of a key that is pressed or on */
    final int pressed;
    /** Of the letters of a word, in turn */
    final int[] palette;
    /** Everything that fingers leave behind is in all colors, as Nintype has it, too. */
    final boolean rainbow;
    /** The keys of the bottom row have no shapes. */
    final boolean bareBottom;
    /** Units; see KeyPainter */
    final float corner, gap;
    /** From 0 to 1: the upper edge of keys, and the lower one */
    final float shine, shadow;
    /** How much of its threads can be seen, or 0 */
    final float cloth;

    Colors(Theme t, Settings settings) {
        background = t.get(Part.BACKGROUND);
        bottom = t.get(Part.BACKGROUND_BOTTOM);
        stripe = t.get(Part.STRIPE);
        cloth = t.number(Part.CLOTH);
        key = settings.borders ? t.get(Part.KEY) : 0;
        keyBottom = settings.borders ? t.get(Part.KEY_BOTTOM) : 0;
        special = settings.borders ? t.get(Part.SPECIAL) : 0;
        specialBottom = settings.borders ? t.get(Part.SPECIAL_BOTTOM) : 0;
        pressed = t.get(Part.PRESSED);
        slideOutline = settings.borders ? t.get(Part.SLIDE_OUTLINE) : 0;
        outline = t.get(Part.PECK_OUTLINE);
        corner = t.number(Part.CORNER);
        gap = t.number(Part.GAP);
        shine = t.number(Part.SHINE) / 100;
        shadow = t.number(Part.SHADOW) / 100;
        bareBottom = t.get(Part.BARE_BOTTOM) != 0;
        letters = t.get(Part.LETTERS);
        hint = t.get(Part.HINTS);
        text = t.get(Part.TEXT);
        accent = t.get(Part.ACCENT);
        choice = t.get(Part.CHOICE);
        rainbow = t.get(Part.RAINBOW) != 0;
        touch = t.get(Part.TOUCH);
        disc = t.get(Part.DISC);
        light = t.get(Part.LIGHT);
        palette = new int[] {t.get(Part.CURVE_1), t.get(Part.CURVE_2), t.get(Part.CURVE_3), t.get(Part.CURVE_4)};
    }
}
