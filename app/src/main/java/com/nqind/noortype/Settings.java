package com.nqind.noortype;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.util.DisplayMetrics;

/** What the user chose, as of now. The names and values are those of res/xml/settings.xml. */
final class Settings {
    static final String AUTOSPACE = "pauses", PECK = "peck", SPEED = "speed", COMPACT = "compact", THEME = "theme", NIGHT_THEME = "night_theme";

    final boolean autospace, conventional, peck, curlyQuotes, phrases, borders, hints, numberRow, speed, sound, ticks, clipboard, misread, period, flicks, emojify;
    final boolean arc;  // for one hand
    final float bend;  // of the arc, in rows
    /** Whether the words are in the space bar. In an arc, there is no room for them. */
    final boolean compact, compactWanted;
    final float pause, hold;  // seconds
    final float barHeight;  // 1 is usual
    private final Shape upright, wide;
    final int rows;
    final String bar;  // "flow", "slots" or "list"
    final String capitals, accent, vibration;
    final String theme, nightTheme;  // see Themes; the latter is for dark mode, or empty if it is the same

    // What moves
    final boolean trail, cursor, blind;
    final float jiggle;  // see Pulls
    final float sink, light;  // from 0 to 1
    final String curve;  // "off", "colorful", "plain" or "thin"

    final boolean roundLetters;
    private static Typeface round;

    Settings(Context context) {
        SharedPreferences s = preferences(context);
        autospace = s.getBoolean(AUTOSPACE, true);
        conventional = autospace && s.getBoolean("conventional", false);
        peck = s.getBoolean(PECK, false);
        pause = s.getInt("pause", 250) / 1000f;
        hold = s.getInt("hold", 340) / 1000f;
        capitals = s.getString("capitals", "always");
        curlyQuotes = s.getBoolean("quotes", true);
        phrases = s.getBoolean("phrases", true);
        bar = s.getString("bar", "flow");
        period = s.getBoolean("period", true);
        flicks = s.getBoolean("flicks", false);
        emojify = s.getBoolean("emojify", true);
        theme = s.getString(THEME, Themes.CLASSIC);
        nightTheme = s.getString(NIGHT_THEME, "");
        accent = s.getString("accent", "blue");
        borders = s.getBoolean("borders", true);
        hints = s.getBoolean("hints", true);
        trail = s.getBoolean("trail", true);
        cursor = s.getBoolean("cursor", true);
        blind = s.getBoolean("blind", true);
        jiggle = s.getInt("jiggle", 3);
        sink = s.getInt("sink", 0) / 100f;
        light = s.getInt("light", 60) / 100f;
        curve = s.getString("curve", "colorful");
        roundLetters = s.getBoolean("round", true);
        ticks = s.getBoolean("ticks", false);
        numberRow = s.getBoolean("numbers", false);
        speed = s.getBoolean(SPEED, false);
        misread = s.getBoolean("misread", false);
        upright = Shape.read(s, false);
        wide = Shape.read(s, true);
        arc = KeyMesh.POSSIBLE && s.getBoolean("arc", true);
        bend = s.getInt("bend", 100) / 100f;
        compactWanted = s.getBoolean(COMPACT, false);
        compact = compactWanted && !(arc && shape(context.getResources().getDisplayMetrics()).kind == Shape.Kind.ONE_HAND);
        barHeight = s.getInt("bar_height", 100) / 100f;
        rows = numberRow ? 5 : 4;
        vibration = s.getString("vibration", "system");
        sound = s.getBoolean("sound", false);
        clipboard = s.getBoolean("clipboard", true);
    }

    Shape shape(DisplayMetrics screen) {
        return Shape.isWide(screen) ? wide : upright;
    }

    /** In pixels */
    float rowHeight(DisplayMetrics screen) {
        return shape(screen).rowHeight(rows, screen);
    }

    /** For a picture of it that is this wide */
    float rowHeight(int width) {
        return width * upright.height / 1000f;
    }

    /** Of what is on the keys and in the bar. */
    Typeface typeface(Context context) {
        if (!roundLetters) return Typeface.DEFAULT;
        if (round == null) {
            String file = "font/quicksand.ttf";
            round = Build.VERSION.SDK_INT < 26 ? Typeface.createFromAsset(context.getAssets(), file)
                    : new Typeface.Builder(context.getAssets(), file).setFontVariationSettings("'wght' 380").build();
        }
        return round;
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static void set(Context context, String name, boolean on) {
        preferences(context).edit().putBoolean(name, on).apply();
    }
}
