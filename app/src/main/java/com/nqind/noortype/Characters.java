package com.nqind.noortype;

import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;

/**
 * What looks like one character in a text, and what is a word there. Many emoji are made of several others: a black cat is a cat, an
 * invisible joiner and a black square. Old versions of Android do not know all of these, so what belongs together is decided here.
 */
final class Characters {
    private static final char JOINER = '\u200d', AS_EMOJI = '\ufe0f', KEYCAP = '\u20e3';
    private static final int FIRST_SYMBOL = 0x2190;  // the ones before, such as ™ and °, belong to the text

    /** A run of letters, or a single emoji. */
    static final class Word {
        final int start, end;
        final boolean emoji;

        Word(int start, int end, boolean emoji) {
            this.start = start;
            this.end = end;
            this.emoji = emoji;
        }
    }

    private Characters() {}

    static List<String> split(String text) {
        List<String> out = new ArrayList<>();
        BreakIterator breaks = BreakIterator.getCharacterInstance();
        breaks.setText(text);
        int start = 0;
        for (int at = breaks.next(); at != BreakIterator.DONE; at = breaks.next()) {
            if (at < text.length() && belongTogether(text, start, at)) continue;
            out.add(text.substring(start, at));
            start = at;
        }
        return out;
    }

    /** Whether what follows `at` still is a part of what begins at `start`. */
    private static boolean belongTogether(String text, int start, int at) {
        int next = text.codePointAt(at);
        // Some languages use it between letters as well. Some of the arrows are for mathematics.
        if (text.charAt(at - 1) == JOINER && (isSymbol(next) || Character.getType(next) == Character.MATH_SYMBOL)) return true;
        if (isFlagLetter(next)) return at - start == 2 && isFlagLetter(text.codePointAt(start));
        return next == JOINER || next == AS_EMOJI || next == KEYCAP
                || next >= 0x1f3fb && next <= 0x1f3ff  // colors of skin
                || next >= 0xe0020 && next <= 0xe007f;  // the names of regions with a flag
    }

    /** Two of these are the flag of a country. */
    private static boolean isFlagLetter(int c) {
        return c >= 0x1f1e6 && c <= 0x1f1ff;
    }

    /** Where the last one starts. */
    static int last(String text) {
        List<String> all = split(text);
        return all.isEmpty() ? 0 : text.length() - all.get(all.size() - 1).length();
    }

    /** @param one of split() */
    static boolean isEmoji(String one) {
        return one.indexOf(AS_EMOJI) >= 0 || one.indexOf(KEYCAP) >= 0 || isSymbol(one.codePointAt(0));
    }

    private static boolean isSymbol(int c) {
        return c > 0xffff ? !Character.isLetterOrDigit(c) : c >= FIRST_SYMBOL && Character.getType(c) == Character.OTHER_SYMBOL;
    }

    private static boolean isLetter(String one) {
        int c = one.codePointAt(0);
        return Character.isLetterOrDigit(c) || c == '\'' || c == '\u2019';
    }

    /** In their order. Spaces and punctuation are left out. */
    static List<Word> words(String text) {
        List<Word> out = new ArrayList<>();
        int at = 0, start = -1;  // of the letters before
        for (String one : split(text)) {
            boolean emoji = isEmoji(one), letter = !emoji && isLetter(one);
            if (letter && start < 0) start = at;
            if (!letter && start >= 0) {
                out.add(new Word(start, at, false));
                start = -1;
            }
            at += one.length();
            if (emoji) out.add(new Word(at - one.length(), at, true));
        }
        if (start >= 0) out.add(new Word(start, at, false));
        return out;
    }

    /** The word that the text ends with, or null. */
    static Word lastWord(String text) {
        List<Word> all = words(text);
        Word last = all.isEmpty() ? null : all.get(all.size() - 1);
        return last != null && last.end == text.length() ? last : null;
    }

    /** Where the letters end that the text begins with. */
    static int endOfLetters(String text) {
        List<Word> all = words(text);
        return all.isEmpty() || all.get(0).start > 0 || all.get(0).emoji ? 0 : all.get(0).end;
    }

    /** Where to go back to for one step of deleting words: with the spaces behind it, one word, emoji or mark. */
    static int beforeLastWord(String text) {
        int end = text.length();
        while (end > 0 && text.charAt(end - 1) == ' ') --end;
        String rest = text.substring(0, end);
        Word word = lastWord(rest);
        return word != null ? word.start : last(rest);
    }
}
