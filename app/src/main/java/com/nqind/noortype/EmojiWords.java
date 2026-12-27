package com.nqind.noortype;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Finds emoji by their names and other words for them. */
final class EmojiWords {
    private static final int WHOLE_NAME = 100, WHOLE_WORD = 60, PART = 40, BEGINNING = 20;
    private static final int RECENT = 15;  // more for those: less than between two of the above
    private static final int VARIANT = 5;  // less for "man running" than for "running"
    private static final int SHORTEST = 3;  // letters, of a word that endings are taken from

    private static final class Entry {
        final String emoji, name;
        final String[] others;  // each may be several words

        Entry(String emoji, String name, String[] others) {
            this.emoji = emoji;
            this.name = name;
            this.others = others;
        }
    }

    private static final class Found implements Comparable<Found> {
        final String emoji;
        final int score;

        Found(String emoji, int score) {
            this.emoji = emoji;
            this.score = score;
        }

        @Override
        public int compareTo(Found other) {
            return other.score - score;
        }
    }

    private final List<Entry> all = new ArrayList<>();

    /** @param lines an emoji, a tab, its name, a tab, and other words with | in between @param shown the ones that the phone has */
    EmojiWords(String lines, Collection<String> shown) {
        for (String line : lines.split("\n")) {
            String[] parts = line.split("\t", -1);
            if (parts.length == 3 && shown.contains(parts[0])) all.add(new Entry(parts[0], parts[1], parts[2].split("\\|")));
        }
    }

    /** The best first. @param unfinished whether the last word may only be the beginning of one */
    List<String> find(String text, boolean unfinished, Collection<String> recent, int most) {
        String wanted = text.toLowerCase(Locale.ROOT).replace('\u2019', '\'').replaceAll("[\\s.,:;!?\"()]+", " ").trim();
        if (wanted.isEmpty()) return new ArrayList<>();
        List<Found> found = find(wanted, unfinished, recent, true);
        if (found.isEmpty()) found = find(wanted, unfinished, recent, false);
        found.sort(null);  // equal ones stay in the order of Unicode, which has the faces first
        List<String> out = new ArrayList<>();
        for (Found f : found.subList(0, Math.min(most, found.size()))) out.add(f.emoji);
        return out;
    }

    /** @param every whether all words have to fit, or any */
    private List<Found> find(String wanted, boolean unfinished, Collection<String> recent, boolean every) {
        List<Set<String>> words = new ArrayList<>();
        for (String word : wanted.split(" ")) words.add(forms(word));
        List<Found> found = new ArrayList<>();
        for (Entry e : all) {
            int score = Math.max(whole(e, wanted), average(e, words, unfinished, every));
            if (score == 0) continue;
            found.add(new Found(e.emoji, score + (recent.contains(e.emoji) ? RECENT : 0) - (e.emoji.indexOf('\u200d') >= 0 ? VARIANT : 0)));
        }
        return found;
    }

    private static int average(Entry e, List<Set<String>> words, boolean unfinished, boolean every) {
        int sum = 0;
        for (int i = 0; i < words.size(); ++i) {
            int one = score(e, words.get(i), unfinished && i == words.size() - 1);
            if (one == 0 && every) return 0;
            sum += one;
        }
        return sum / words.size();
    }

    private static int whole(Entry e, String text) {
        if (e.name.equals(text)) return WHOLE_NAME;
        for (String s : e.others) if (s.equals(text)) return WHOLE_WORD;
        return 0;
    }

    private static int score(Entry e, Set<String> forms, boolean unfinished) {
        int best = 0;
        for (String form : forms) {
            best = Math.max(best, whole(e, form));
            if (best < WHOLE_WORD && hasWord(e.name, form, false)) best = WHOLE_WORD;
            for (String s : e.others) if (best < PART && hasWord(s, form, false)) best = PART;
        }
        if (best > 0 || !unfinished) return best;
        String start = forms.iterator().next();
        if (hasWord(e.name, start, true)) return BEGINNING + 1;
        for (String s : e.others) if (hasWord(s, start, true)) return BEGINNING;
        return 0;
    }

    /** @param begins whether it may go on */
    private static boolean hasWord(String text, String word, boolean begins) {
        for (int at = text.indexOf(word); at >= 0; at = text.indexOf(word, at + 1)) {
            int end = at + word.length();
            if ((at == 0 || text.charAt(at - 1) == ' ') && (begins || end == text.length() || text.charAt(end) == ' ')) return true;
        }
        return false;
    }

    /** The word, and what it may be a form of: cats, kisses, parties, loved, running */
    private static Set<String> forms(String word) {
        Set<String> all = new LinkedHashSet<>();
        all.add(word);
        if (word.endsWith("'s")) all.add(word.substring(0, word.length() - 2));
        for (String ending : new String[] {"s", "es", "ed", "ing"}) {
            int left = word.length() - ending.length();
            if (!word.endsWith(ending) || left < SHORTEST) continue;
            String stem = word.substring(0, left);
            all.add(stem);
            if (!ending.equals("s")) all.add(stem + "e");
            if (stem.endsWith("i")) all.add(stem.substring(0, left - 1) + "y");
            if (stem.charAt(left - 1) == stem.charAt(left - 2)) all.add(stem.substring(0, left - 1));
        }
        return all;
    }
}
