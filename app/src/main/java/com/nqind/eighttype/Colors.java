package com.nqind.eighttype;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Build;

final class Colors {
    final int background, key, special, text, hint, accent, choice;

    Colors(Context context, Settings settings) {
        boolean night = (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        boolean black = settings.theme.equals("black"), dark = black || (settings.theme.equals("system") ? night : settings.theme.equals("dark"));
        background = black ? 0xff000000 : dark ? 0xff202124 : 0xffe4e6ea;
        key = !settings.borders ? background : black ? 0xff141414 : dark ? 0xff3c4043 : 0xffffffff;
        special = !settings.borders || black ? background : dark ? 0xff2d2f33 : 0xffcfd3da;
        text = dark ? 0xffe8eaed : 0xff202124;
        hint = text & 0xffffff | 0x80000000;
        choice = dark ? 0xff5f6368 : 0xffc9d7ee;
        accent = accent(context, settings.accent, dark);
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
