package com.nqind.eighttype;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

final class Colors {
    final int background, key, special, text, hint, accent, choice;
    /** Of what is on the keys and in the bar */
    final int letters;
    /** Of the upper edge of keys, or 0 */
    final int edge;
    /** Of the keys in peck mode */
    final int outline;
    /** Like the one Nintype starts with: cloth, and keys that hardly stand out from it */
    final boolean classic, dark;
    /** Black, with everything that fingers leave behind in all colors, as Nintype has it, too */
    final boolean rainbow;
    /** Of the background; it only changes from top to bottom in the classic theme. */
    final int bottom;
    /** What fingers leave behind, and the light on the edges of keys */
    final int touch, light;
    /** The inside of the disc at the finger */
    final int disc;
    /** Of a key that is pressed or on */
    final int pressed;
    /** Of the letters of a word, in turn */
    final int[] palette = {0xfff0502a, 0xff7cb800, 0xff0aa0ea, 0xfffbb30c};

    Colors(Context context, Settings settings) {
        boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        rainbow = settings.theme.equals("rainbow");
        boolean black = rainbow || settings.theme.equals("black");
        classic = settings.theme.equals("classic");
        dark = black || (classic || settings.theme.equals("system") ? night : settings.theme.equals("dark"));
        background = classic ? (dark ? 0xff332f2c : 0xffc0c5cd) : black ? 0xff000000 : dark ? 0xff202124 : 0xffe4e6ea;
        bottom = !classic ? background : dark ? 0xff211f1b : 0xffd3d5d9;
        // In the classic theme these are the top and the bottom of every key, and the background is seen through them.
        key = !settings.borders ? (classic ? 0 : background) : classic ? (dark ? 0x10ffffff : 0x70ffffff) : rainbow ? background : black ? 0xff141414 : dark ? 0xff3c4043 : 0xffffffff;
        special = classic ? (!settings.borders ? 0 : dark ? 0x08ffffff : 0x40ffffff) : !settings.borders || black ? background : dark ? 0xff2d2f33 : 0xffcfd3da;
        text = classic && dark ? 0xfff6f5f2 : dark ? 0xffe8eaed : 0xff202124;
        letters = rainbow ? 0xff6c6c6c : text;
        edge = rainbow && settings.borders ? 0xff464646 : 0;
        hint = letters & 0xffffff | 0x80000000;
        outline = text & 0xffffff | 0x70000000;
        choice = dark ? 0xff5f6368 : 0xffc9d7ee;
        accent = accent(context, settings.accent, dark);
        touch = classic ? text : rainbow ? 0xffffffff : accent;
        pressed = classic ? touch & 0xffffff | 0x38000000 : rainbow ? 0xb0ffffff : accent;
        light = !dark ? 0xffa08040 : classic ? 0xfff2e6c4 : rainbow ? 0xffffffff : accent;
        disc = classic && dark ? 0xff55504a : background;
    }

    private static int accent(Context context, String name, boolean dark) {
        switch (name) {
            case "system":
                if (Build.VERSION.SDK_INT >= 31) return context.getColor(dark ? android.R.color.system_accent1_300 : android.R.color.system_accent1_400);
                break;
            case "green": return 0xff6fbf73;
            case "orange": return 0xfff0a35e;
            case "red": return 0xffe57373;
            case "pink": return 0xfff08bb4;
            case "purple": return 0xffb39ddb;
            default: break;
        }
        return 0xff7da7f0;
    }
}
