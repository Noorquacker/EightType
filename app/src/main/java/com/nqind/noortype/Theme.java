package com.nqind.noortype;

import java.util.Locale;

/** Colors and sizes of the keyboard. Written as text, with a line for each, it can be shared. */
final class Theme {
    enum Kind { SOLID, COLOR, NUMBER, SWITCH }  // the first is a color as well, but nothing is seen through it

    /** In the order of the editor. The values are for what a text does not mention. */
    enum Part {
        BACKGROUND("background", R.string.part_background, Kind.SOLID, 0xff202124),
        BACKGROUND_BOTTOM("background-bottom", R.string.part_background_bottom, Kind.SOLID, 0xff202124),
        STRIPE("stripe", R.string.part_stripe, Kind.COLOR, 0),
        CLOTH("cloth", R.string.part_cloth, 0, 200, 10, 0),

        KEY("key", R.string.part_key, Kind.COLOR, 0xff3c4043),
        KEY_BOTTOM("key-bottom", R.string.part_key_bottom, Kind.COLOR, 0xff3c4043),
        SPECIAL("other-key", R.string.part_special, Kind.COLOR, 0xff2d2f33),
        SPECIAL_BOTTOM("other-key-bottom", R.string.part_special_bottom, Kind.COLOR, 0xff2d2f33),
        PRESSED("pressed", R.string.part_pressed, Kind.COLOR, 0xff7da7f0),
        SLIDE_OUTLINE("outline-slide", R.string.part_slide_outline, Kind.COLOR, 0),
        PECK_OUTLINE("outline-peck", R.string.part_peck_outline, Kind.COLOR, 0x70e8eaed),
        CORNER("corner", R.string.part_corner, 0, 400, 5, 65),
        GAP("gap", R.string.part_gap, 0, 80, 2, 22),
        SHINE("shine", R.string.part_shine, 0, 1000, 50, 0),
        SHADOW("shadow", R.string.part_shadow, 0, 1000, 50, 0),
        BARE_BOTTOM("bare-bottom-row", R.string.part_bare_bottom, Kind.SWITCH, 0),

        LETTERS("letters", R.string.part_letters, Kind.COLOR, 0xffe8eaed),
        HINTS("hints", R.string.part_hints, Kind.COLOR, 0x80e8eaed),
        TEXT("text", R.string.part_text, Kind.COLOR, 0xffe8eaed),
        ACCENT("accent", R.string.part_accent, Kind.COLOR, 0xff7da7f0),
        CHOICE("choice", R.string.part_choice, Kind.COLOR, 0xff5f6368),

        RAINBOW("rainbow", R.string.part_rainbow, Kind.SWITCH, 0),
        TOUCH("touch", R.string.part_touch, Kind.COLOR, 0xff7da7f0),
        DISC("disc", R.string.part_disc, Kind.COLOR, 0xff202124),
        LIGHT("light", R.string.part_light, Kind.COLOR, 0xff7da7f0),
        CURVE_1("curve-1", R.string.part_curve_1, Kind.COLOR, 0xfff0502a),
        CURVE_2("curve-2", R.string.part_curve_2, Kind.COLOR, 0xff7cb800),
        CURVE_3("curve-3", R.string.part_curve_3, Kind.COLOR, 0xff0aa0ea),
        CURVE_4("curve-4", R.string.part_curve_4, Kind.COLOR, 0xfffbb30c);

        final String key;
        final int label;
        final Kind kind;
        final int least, most, step;  // of a number, in tenths
        private final int usual;

        Part(String key, int label, Kind kind, int usual) {
            this(key, label, kind, 0, 1, 1, usual);
        }

        Part(String key, int label, int least, int most, int step, int usual) {
            this(key, label, Kind.NUMBER, least, most, step, usual);
        }

        Part(String key, int label, Kind kind, int least, int most, int step, int usual) {
            this.key = key;
            this.label = label;
            this.kind = kind;
            this.least = least;
            this.most = most;
            this.step = step;
            this.usual = usual;
        }

        boolean isColor() {
            return kind == Kind.SOLID || kind == Kind.COLOR;
        }
    }

    private static final String TITLE = "NoorType theme", NAME = "name";
    private static final int LONGEST = 40;  // name

    final String name;
    private final int[] values = new int[Part.values().length];  // colors, tenths, and 0 or 1

    Theme(String name) {
        this.name = cleaned(name);
        for (Part p : Part.values()) values[p.ordinal()] = p.usual;
    }

    Theme(String name, Theme like) {
        this.name = cleaned(name);
        System.arraycopy(like.values, 0, values, 0, values.length);
    }

    /** It is part of a line of text, and of the name of a setting. */
    static String cleaned(String name) {
        String out = name.replaceAll("\\p{Cntrl}+", " ").trim();
        if (out.length() <= LONGEST) return out;
        return out.substring(0, Character.isHighSurrogate(out.charAt(LONGEST - 1)) ? LONGEST - 1 : LONGEST).trim();
    }

    /** A color, or 0 and 1 */
    int get(Part part) {
        return values[part.ordinal()];
    }

    float number(Part part) {
        return get(part) / 10f;
    }

    /** What is out of range is brought back into it. */
    Theme set(Part part, int value) {
        values[part.ordinal()] = part.kind == Kind.SOLID ? value | 0xff000000 : part.kind == Kind.COLOR ? value : Math.min(Math.max(value, part.least), part.most);
        return this;
    }

    String write() {
        StringBuilder out = new StringBuilder(TITLE).append('\n').append(NAME).append(": ").append(name).append('\n');
        for (Part p : Part.values()) out.append(p.key).append(": ").append(write(p)).append('\n');
        return out.toString();
    }

    private String write(Part part) {
        int value = get(part);
        switch (part.kind) {
            case SWITCH: return value != 0 ? "on" : "off";
            case NUMBER: return value % 10 == 0 ? String.valueOf(value / 10) : value / 10 + "." + value % 10;
            default: return color(value);
        }
    }

    /** #rrggbb, with the opacity before that if something is seen through it, as Android has it */
    static String color(int value) {
        return value >>> 24 == 0xff ? String.format(Locale.ROOT, "#%06x", value & 0xffffff) : String.format(Locale.ROOT, "#%08x", value);
    }

    /** @throws NumberFormatException */
    static int color(String text) {
        String digits = text.startsWith("#") ? text.substring(1) : text;
        if (digits.length() != 6 && digits.length() != 8) throw new NumberFormatException(text);
        int value = Integer.parseUnsignedInt(digits, 16);
        return digits.length() == 6 ? value | 0xff000000 : value;
    }

    /** Null if it is no theme. What is not known, maybe because it is from a later version, is left out. */
    static Theme read(String text) {
        int start = text.indexOf(TITLE);  // people write something above it
        if (start < 0) return null;
        String[] lines = text.substring(start + TITLE.length()).split("\\R");
        String name = "";
        for (String line : lines) if (line.trim().startsWith(NAME + ":")) name = line.substring(line.indexOf(':') + 1);
        Theme theme = new Theme(name);
        for (String line : lines) {
            int colon = line.indexOf(':');
            if (colon < 0) continue;
            String key = line.substring(0, colon).trim(), value = line.substring(colon + 1).trim();
            for (Part p : Part.values()) if (p.key.equals(key)) theme.read(p, value);
        }
        return theme;
    }

    private void read(Part part, String value) {
        try {
            if (part.isColor()) set(part, color(value));
            else if (part.kind == Kind.SWITCH) set(part, value.equals("on") ? 1 : 0);
            else set(part, (int) Math.max(Math.min(Math.round(Double.parseDouble(value) * 10), part.most), part.least));
        } catch (NumberFormatException e) {
            // Somebody edited it. It stays as usual.
        }
    }
}
