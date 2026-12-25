package com.nqind.eighttype;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Paint;
import android.icu.lang.UCharacter;
import android.icu.lang.UProperty;
import android.icu.text.BreakIterator;
import android.os.Build;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** The emoji that the phone can show, by category, and the ones used last. */
final class Emoji {
    static final int TONES = 6;  // the first is no skin tone
    private static final int MOST_RECENT = 48;

    static final class Category {
        final String name;
        private String text;  // until it is needed
        private List<String> all;

        Category(String name, String text) {
            this.name = name;
            this.text = text;
        }

        List<String> all() {
            if (all != null) return all;
            Paint paint = new Paint();
            all = new ArrayList<>();
            for (String s : split(text)) if (paint.hasGlyph(s)) all.add(s);
            text = null;
            return all;
        }
    }

    final List<Category> categories = new ArrayList<>();
    private final SharedPreferences saved;
    private final List<String> recent = new ArrayList<>();

    Emoji(Context context) {
        saved = context.getSharedPreferences("emoji", Context.MODE_PRIVATE);
        for (String s : saved.getString("recent", "").split(" ")) if (!s.isEmpty()) recent.add(s);
        try (InputStream in = context.getAssets().open("emoji.tsv")) {
            for (String line : new String(Learned.readAll(in), StandardCharsets.UTF_8).split("\n")) {
                int tab = line.indexOf('\t');
                categories.add(new Category(line.substring(0, tab), line.substring(tab + 1)));
            }
        } catch (IOException e) {
            throw new IllegalStateException("the emoji are part of the app", e);
        }
    }

    List<String> recent() {
        return new ArrayList<>(recent);
    }

    void used(String emoji) {
        recent.remove(emoji);
        recent.add(0, emoji);
        if (recent.size() > MOST_RECENT) recent.remove(MOST_RECENT);
        saved.edit().putString("recent", String.join(" ", recent)).apply();
    }

    int tone() {
        return saved.getInt("tone", 0);
    }

    void setTone(int tone) {
        saved.edit().putInt("tone", tone).apply();
    }

    static boolean hasTones(String emoji) {
        return Build.VERSION.SDK_INT >= 26 && UCharacter.hasBinaryProperty(emoji.codePointAt(0), UProperty.EMOJI_MODIFIER_BASE);
    }

    /** With another color of skin, if there is one. */
    static String toned(String emoji, int tone) {
        if (tone == 0 || !hasTones(emoji)) return emoji;
        int first = Character.charCount(emoji.codePointAt(0)), rest = first;
        if (rest < emoji.length() && emoji.charAt(rest) == '\ufe0f') ++rest;
        String out = emoji.substring(0, first) + new String(Character.toChars(0x1f3fb + tone - 1)) + emoji.substring(rest);
        return new Paint().hasGlyph(out) ? out : emoji;
    }

    /** Into what looks like single characters. */
    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        BreakIterator breaks = BreakIterator.getCharacterInstance();
        breaks.setText(text);
        for (int from = breaks.first(), to = breaks.next(); to != BreakIterator.DONE; from = to, to = breaks.next()) out.add(text.substring(from, to));
        return out;
    }

    /** Where the last of them starts. */
    static int lastCharacter(String text) {
        BreakIterator breaks = BreakIterator.getCharacterInstance();
        breaks.setText(text);
        return Math.max(breaks.preceding(text.length()), 0);
    }
}
