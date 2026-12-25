package com.nqind.eighttype;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.DisplayMetrics;

/** What the user chose, as of now. The names and values are those of res/xml/settings.xml. */
final class Settings {
    static final String AUTOSPACE = "pauses", PECK = "peck";

    final boolean autospace, peck, curlyQuotes, phrases, slots, borders, hints, trail, numberRow, sound, clipboard;
    final float pause, hold;  // seconds
    private final float height;  // of a row, as a part of the keyboard's width
    private final int rows;
    final String capitals, theme, accent, vibration;

    Settings(Context context) {
        SharedPreferences s = preferences(context);
        autospace = s.getBoolean(AUTOSPACE, true);
        peck = s.getBoolean(PECK, false);
        pause = s.getInt("pause", 250) / 1000f;
        hold = s.getInt("hold", 340) / 1000f;
        capitals = s.getString("capitals", "field");
        curlyQuotes = s.getBoolean("quotes", true);
        phrases = s.getBoolean("phrases", true);
        slots = s.getBoolean("slots", false);
        theme = s.getString("theme", "system");
        accent = s.getString("accent", "blue");
        borders = s.getBoolean("borders", true);
        hints = s.getBoolean("hints", true);
        trail = s.getBoolean("trail", true);
        numberRow = s.getBoolean("numbers", false);
        height = s.getInt("height", 170) / 1000f;
        rows = numberRow ? 5 : 4;
        vibration = s.getString("vibration", "system");
        sound = s.getBoolean("sound", false);
        clipboard = s.getBoolean("clipboard", true);
    }

    /** In pixels. The keyboard leaves half of the screen free, also when that is wide. */
    float rowHeight(DisplayMetrics screen) {
        return Math.min(screen.widthPixels * height, screen.heightPixels * 0.44f / rows);
    }

    static SharedPreferences preferences(Context context) {
        return context.getSharedPreferences("settings", Context.MODE_PRIVATE);
    }

    static void set(Context context, String name, boolean on) {
        preferences(context).edit().putBoolean(name, on).apply();
    }
}
