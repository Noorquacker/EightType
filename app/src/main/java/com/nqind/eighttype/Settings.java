package com.nqind.eighttype;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Typeface;
import android.os.Build;
import android.util.DisplayMetrics;

/** What the user chose, as of now. The names and values are those of res/xml/settings.xml. */
final class Settings {
    static final String AUTOSPACE = "pauses", PECK = "peck", SPEED = "speed", COMPACT = "compact";

    final boolean autospace, peck, curlyQuotes, phrases, borders, hints, numberRow, speed, sound, ticks, clipboard, misread, compact, period, flicks;
    final float pause, hold;  // seconds
    final float barHeight;  // 1 is usual
    private final float height;  // of a row, as a part of the keyboard's width
    private final int rows;
    final String bar;  // "flow", "slots" or "list"
    final String capitals, theme, accent, vibration;

    // What moves
    final boolean trail, cursor;
    final float jiggle;  // see Pulls
    final float sink, light;  // from 0 to 1
    final String curve;  // "off", "colorful", "plain" or "thin"

    final boolean roundLetters;
    private static Typeface round;

    Settings(Context context) {
        SharedPreferences s = preferences(context);
        update(s);
        autospace = s.getBoolean(AUTOSPACE, true);
        peck = s.getBoolean(PECK, false);
        pause = s.getInt("pause", 250) / 1000f;
        hold = s.getInt("hold", 340) / 1000f;
        capitals = s.getString("capitals", "always");
        curlyQuotes = s.getBoolean("quotes", true);
        phrases = s.getBoolean("phrases", true);
        bar = s.getString("bar", "flow");
        compact = s.getBoolean(COMPACT, false);
        period = s.getBoolean("period", true);
        flicks = s.getBoolean("flicks", false);
        theme = s.getString("theme", "classic");
        accent = s.getString("accent", "blue");
        borders = s.getBoolean("borders", true);
        hints = s.getBoolean("hints", true);
        trail = s.getBoolean("trail", true);
        cursor = s.getBoolean("cursor", true);
        jiggle = s.getInt("jiggle", 3);
        sink = s.getInt("sink", 0) / 100f;
        light = s.getInt("light", 60) / 100f;
        curve = s.getString("curve", "colorful");
        roundLetters = s.getBoolean("round", true);
        ticks = s.getBoolean("ticks", false);
        numberRow = s.getBoolean("numbers", false);
        speed = s.getBoolean(SPEED, false);
        misread = s.getBoolean("misread", false);
        height = s.getInt("height", 170) / 1000f;
        barHeight = s.getInt("bar_height", 100) / 100f;
        rows = numberRow ? 5 : 4;
        vibration = s.getString("vibration", "system");
        sound = s.getBoolean("sound", false);
        clipboard = s.getBoolean("clipboard", true);
    }

    /** What older versions left. */
    private static void update(SharedPreferences s) {
        final int version = 5;  // the versionCode that changed something last
        if (s.getInt("version", 0) >= version) return;
        SharedPreferences.Editor edit = s.edit().putInt("version", version);
        // Before 0.0.4 there was only a switch for the slots.
        if (s.contains("slots")) edit.putString("bar", s.getBoolean("slots", false) ? "slots" : "flow").remove("slots");
        // The settings screen stores all defaults when it is opened. This one was another one, and hardly anybody's choice.
        if ("field".equals(s.getString("capitals", ""))) edit.putString("capitals", "always");
        edit.apply();
    }

    /** In pixels. The keyboard leaves half of the screen free, also when that is wide. */
    float rowHeight(DisplayMetrics screen) {
        return Math.min(screen.widthPixels * height, screen.heightPixels * 0.44f / rows);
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
