package com.nqind.noortype;

/**
 * How fast the user types, in words per minute: what is there of a line in the end, divided by the time from the first touch to the last one,
 * with all mistakes and their corrections. As usual, five characters are a word, and spaces are characters. As long as nothing is typed
 * in a line, it is the speed of the last one.
 */
final class Speed {
    private static final double WORD = 5;  // characters
    private static final double AT_LEAST = 1;  // seconds, or a single tap would be the fastest of all
    private static final double GIVEN_UP = 13;  // seconds without a touch, when all that was typed of a line is deleted

    private static final class Line {
        int there;  // characters that were not typed now
        int length;
        double started = -1, last;

        Line(int length) {
            there = this.length = length;
        }

        int typed() {
            return started < 0 ? 0 : length - there;
        }

        float wordsPerMinute() {
            return (float) (typed() / WORD * 60 / Math.max(last - started, AT_LEAST));
        }
    }

    private Line line = new Line(0);
    private Line previous;  // null if there is none
    private float speedBefore;
    private boolean away;  // the keyboard was closed, which is no time to type
    private double begun = -1, last;

    /** Of a finger, for anything that types, deletes or corrects. */
    void touch(double time) {
        if (begun < 0) begun = time;
        last = time;
        if (line.started < 0 || line.typed() <= 0 && time - line.last > GIVEN_UP) line.started = time;
        else if (away) line.started += time - line.last;
        away = false;
        line.last = Math.max(time, line.started);
    }

    /** @param length of the line now, 0 if it is blank */
    void write(int length) {
        line.length = length;
        line.there = Math.min(line.there, length);  // what is typed again counts
    }

    /** Some of the line was pasted, or is an emoji. write() comes after it. */
    void paste(int length) {
        line.there += length;
        line.length += length;
    }

    /** The cursor is in another line, or the text was sent. */
    void moveTo(int length) {
        if (line.typed() > 0) {
            previous = line;
            speedBefore = line.wordsPerMinute();
        }
        line = new Line(length);
    }

    /** The break before this line was deleted. */
    void join(int length) {
        Line before = previous;
        moveTo(length);
        if (before != null && before.length == length) line = before;
    }

    void close() {
        away = true;
        begun = -1;
    }

    float wordsPerMinute() {
        return line.typed() > 0 ? line.wordsPerMinute() : speedBefore;
    }

    /** Since the keyboard was opened, from the first touch to the last, breaks included. */
    double seconds() {
        return begun < 0 ? 0 : last - begun;
    }
}
