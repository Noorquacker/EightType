package com.nqind.eighttype;

import java.util.ArrayDeque;

/**
 * How fast the user types, in words per minute, counted as Nintype does: five letters are a word, spaces are not counted, and it is the
 * average of the last seconds. After a break it starts over.
 */
final class Speed {
    private static final double BREAK = 3, LAST = 7;  // seconds
    /** The first word began a moment before it was done. */
    private static final double HEAD_START = 0.6, AT_LEAST = 1.5;

    private static final class Word {
        final int letters;
        final double time;  // when it was done

        Word(int letters, double time) {
            this.letters = letters;
            this.time = time;
        }
    }

    private final ArrayDeque<Word> words = new ArrayDeque<>();
    private Word open;  // may still change
    private double started = -1, last;

    /** What is typed so far of the word that is not finished yet. */
    void type(int letters, double time) {
        if (started < 0) started = time;
        open = new Word(letters, time);
        last = time;
        if (!words.isEmpty() && time - words.getLast().time > BREAK) words.clear();
    }

    /** It is finished, maybe as another one. */
    void finish(int letters) {
        if (open == null) return;
        words.addLast(new Word(letters, open.time));
        while (words.getLast().time - words.getFirst().time > LAST) words.removeFirst();
        open = null;
    }

    /** Something was deleted, so it says nothing any more. */
    void startOver() {
        words.clear();
        open = null;
    }

    void reset() {
        startOver();
        started = -1;
    }

    /** 0 if nothing was typed lately. */
    float wordsPerMinute() {
        int letters = open == null ? 0 : open.letters, count = words.size() + (open == null ? 0 : 1);
        if (count == 0) return 0;
        for (Word w : words) letters += w.letters;
        double from = words.isEmpty() ? open.time : words.getFirst().time, to = open == null ? words.getLast().time : open.time;
        double time = to - from + HEAD_START;
        return (float) (letters * 12 / (count == 1 ? Math.max(time, AT_LEAST) : time));
    }

    /** From the first word to the last, breaks included. */
    double seconds() {
        return started < 0 ? 0 : last - started;
    }
}
