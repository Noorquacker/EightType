package com.nqind.noortype;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import com.nqind.noortype.Theme.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

/** Those that come with the app, and those of the user. Each has an id, which is what the settings say. */
final class Themes {
    static final String CLASSIC = "classic";
    /** Before the name of an own one. That is its id, and the name of the setting that has it as text, so the keyboard notices changes. */
    private static final String OWN = "theme/";

    private Themes() {}

    static boolean isNight(Context context) {
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
    }

    /** The one to be shown now. */
    static Theme current(Context context, Settings settings) {
        boolean night = isNight(context);
        return get(context, night && !settings.nightTheme.isEmpty() ? settings.nightTheme : settings.theme, night, settings.accent);
    }

    static boolean isOwn(String id) {
        return id.startsWith(OWN);
    }

    /** @param night for those that look different then @param accent for all that are not the user's */
    static Theme get(Context context, String id, boolean night, String accent) {
        String text = isOwn(id) ? Settings.preferences(context).getString(id, "") : "";
        Theme own = Theme.read(text);
        return own != null ? own : builtIn(context, id, night, accent);
    }

    /** For people */
    static String title(Context context, String id) {
        if (isOwn(id)) return id.substring(OWN.length());
        String[] ids = builtIn(context), titles = context.getResources().getStringArray(R.array.themes);
        for (int i = 0; i < ids.length; ++i) if (ids[i].equals(id)) return titles[i];
        return id;
    }

    static String[] builtIn(Context context) {
        return context.getResources().getStringArray(R.array.themes_values);
    }

    static List<String> own(Context context) {
        List<String> out = new ArrayList<>();
        for (String name : new TreeSet<>(Settings.preferences(context).getAll().keySet())) if (isOwn(name)) out.add(name);
        return out;
    }

    /** Also if it was there. @return its id */
    static String save(Context context, Theme theme) {
        String id = OWN + theme.name;
        Settings.preferences(context).edit().putString(id, theme.write()).apply();
        return id;
    }

    /** With another name if there is one like that. @return its id */
    static String add(Context context, Theme theme) {
        return save(context, new Theme(freeName(context, theme.name), theme));
    }

    private static String freeName(Context context, String wanted) {
        String start = wanted.isEmpty() ? context.getString(R.string.my_theme) : wanted, name = start;
        for (int i = 2; Settings.preferences(context).contains(OWN + name); ++i) name = start + " " + i;
        return name;
    }

    /** The settings follow. @return its new id */
    static String rename(Context context, String id, String name) {
        String wanted = Theme.cleaned(name);
        if (wanted.isEmpty() || id.equals(OWN + wanted)) return id;
        Theme old = Theme.read(Settings.preferences(context).getString(id, ""));
        if (old == null) return id;
        String next = add(context, new Theme(wanted, old));
        replace(context, id, next, next);
        return next;
    }

    static void delete(Context context, String id) {
        replace(context, id, CLASSIC, "");
    }

    private static void replace(Context context, String id, String theme, String nightTheme) {
        SharedPreferences all = Settings.preferences(context);
        SharedPreferences.Editor edit = all.edit().remove(id);
        if (id.equals(all.getString(Settings.THEME, ""))) edit.putString(Settings.THEME, theme);
        if (id.equals(all.getString(Settings.NIGHT_THEME, ""))) edit.putString(Settings.NIGHT_THEME, nightTheme);
        edit.apply();
    }

    /** All colors at once. @param hue in degrees @param saturation and @param brightness from 0 to 2, 1 for no change */
    static Theme changed(Theme theme, float hue, float saturation, float brightness) {
        Theme out = new Theme(theme.name, theme);
        float[] hsv = new float[3];
        for (Part p : Part.values()) {
            if (!p.isColor()) continue;
            int color = theme.get(p);
            Color.colorToHSV(color, hsv);
            hsv[0] = (hsv[0] + hue + 360) % 360;
            hsv[1] = Math.min(hsv[1] * saturation, 1);
            hsv[2] = Math.min(hsv[2] * brightness, 1);
            out.set(p, Color.HSVToColor(color >>> 24, hsv));
        }
        return out;
    }

    private static Theme builtIn(Context context, String id, boolean night, String accentName) {
        boolean rainbow = id.equals("rainbow"), black = rainbow || id.equals("black"), light = id.equals("light");
        boolean dark = black || id.equals("dark") || !light && night;
        int accent = accent(context, accentName, dark);
        if (!black && !light && !id.equals("dark") && !id.equals("system")) return classic(id, dark, accent);
        int background = black ? 0xff000000 : dark ? 0xff202124 : 0xffe4e6ea, text = dark ? 0xffe8eaed : 0xff202124, letters = rainbow ? 0xffffffff : text;
        int key = rainbow ? 0xff070707 : black ? 0xff141414 : dark ? 0xff3c4043 : 0xffffffff, special = black ? 0 : dark ? 0xff2d2f33 : 0xffcfd3da;
        return new Theme(id)
                .set(Part.BACKGROUND, background).set(Part.BACKGROUND_BOTTOM, background)
                .set(Part.KEY, key).set(Part.KEY_BOTTOM, key).set(Part.SPECIAL, special).set(Part.SPECIAL_BOTTOM, special)
                .set(Part.PRESSED, rainbow ? 0xb0ffffff : accent)
                .set(Part.PECK_OUTLINE, text & 0xffffff | 0x70000000)
                .set(Part.CORNER, rainbow ? 90 : 65)
                .set(Part.BARE_BOTTOM, rainbow ? 1 : 0).set(Part.RAINBOW, rainbow ? 1 : 0)
                .set(Part.LETTERS, letters).set(Part.HINTS, letters & 0xffffff | (rainbow ? 0x45000000 : 0x80000000)).set(Part.TEXT, text)
                .set(Part.ACCENT, accent).set(Part.CHOICE, dark ? 0xff5f6368 : 0xffc9d7ee)
                .set(Part.TOUCH, rainbow ? 0xffffffff : accent).set(Part.DISC, background)
                .set(Part.LIGHT, !dark ? 0xffa08040 : rainbow ? 0xffffffff : accent);
    }

    /** Like the one Nintype starts with: cloth, and keys that hardly stand out from it. */
    private static Theme classic(String id, boolean dark, int accent) {
        int key = dark ? 0x10ffffff : 0x70ffffff, bottom = dark ? 0x08ffffff : 0x40ffffff, text = dark ? 0xfff6f5f2 : 0xff202124, background = dark ? 0xff332f2c : 0xffc0c5cd;
        return new Theme(id)
                .set(Part.BACKGROUND, background).set(Part.BACKGROUND_BOTTOM, dark ? 0xff211f1b : 0xffd3d5d9).set(Part.CLOTH, dark ? 90 : 50)
                .set(Part.KEY, key).set(Part.KEY_BOTTOM, bottom).set(Part.SPECIAL, key).set(Part.SPECIAL_BOTTOM, bottom)
                .set(Part.PRESSED, text & 0xffffff | 0x38000000)
                .set(Part.PECK_OUTLINE, text & 0xffffff | 0x70000000)
                .set(Part.CORNER, 80).set(Part.GAP, 30)
                .set(Part.LETTERS, text).set(Part.HINTS, text & 0xffffff | 0x80000000).set(Part.TEXT, text)
                .set(Part.ACCENT, accent).set(Part.CHOICE, dark ? 0xff5f6368 : 0xffc9d7ee)
                .set(Part.TOUCH, text).set(Part.DISC, dark ? 0xff55504a : background)
                .set(Part.LIGHT, dark ? 0xfff2e6c4 : 0xffa08040);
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
