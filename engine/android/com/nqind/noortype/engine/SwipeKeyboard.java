package com.nqind.noortype.engine;

/**
 * The swipe engine for a keyboard on Android (see keyboard.rs). Use it from the thread that gets the touches: a search takes
 * about a millisecond, and others would have to wait for it.
 *
 * <p>After close(), every method throws an IllegalStateException.
 *
 * <p>Times are in seconds, from one clock for everything: {@code System.currentTimeMillis() / 1000.0}. For touches, take
 * the event's time and add the difference between this clock and {@code SystemClock.uptimeMillis()}.
 */
public final class SwipeKeyboard implements AutoCloseable {
    static {
        System.loadLibrary("noortype_engine");
    }

    public static final class Suggestion {
        public final String text;
        public final float score;
        /** The letters that were tapped, whether they are a word or not. */
        public final boolean literal;

        public Suggestion(String text, float score, boolean literal) {
            this.text = text;
            this.score = score;
            this.literal = literal;
        }
    }

    public enum Shift { NONE, NEXT, LOCK }

    private long handle;

    /** @param words lines of a word, a tab and a score from 0 to 255 for how common it is, in UTF-8 */
    public SwipeKeyboard(byte[] words) {
        handle = create(words);
    }

    /**
     * To be called before anything else, and whenever the keys move.
     *
     * @param letters the letter of each key, ' ' for the space bar, 0 for keys that do not write
     * @param bounds left, top, right and bottom of each key in pixels
     */
    public void setLayout(int[] letters, float[] bounds, float width) {
        if (bounds.length != 4 * letters.length) throw new IllegalArgumentException("four bounds for each key");
        setLayout(handle, letters, bounds, width);
    }

    /** What the user typed before, without what this object remembers. Do it before the first word. */
    public void load(byte[] saved) {
        load(handle, saved);
    }

    public byte[] save() {
        return save(handle);
    }

    // Touches on letters, in pixels. Those on other keys do not belong here.

    public void down(int pointer, float x, float y, double time) {
        touch(handle, 0, pointer, x, y, time);
    }

    /** With the historical positions of a MotionEvent, too. */
    public void move(int pointer, float x, float y, double time) {
        touch(handle, 1, pointer, x, y, time);
    }

    public void up(int pointer, float x, float y, double time) {
        touch(handle, 2, pointer, x, y, time);
    }

    public void cancel(int pointer) {
        touch(handle, 3, pointer, 0, 0, 0);
    }

    /** For every frame while {@link #isTouching()}, from a Choreographer: resting on a key makes no events. */
    public void frame(double time) {
        frame(handle, time);
    }

    // Long press. On every frame, ask isHeld(); if it is, show startChoices(), and from then on send the finger's moves to
    // moveChoice() and its end to finishChoice(), or cancel(), instead of move() and up().

    /** Whether the only finger rests where it touched down for long enough, 0.34 seconds in the original. */
    public boolean isHeld(int pointer, float seconds) {
        return isHeld(handle, pointer, seconds);
    }

    /**
     * What the key may stand for: its letter, accents, the ones that are common in the word list next to it, and the symbols,
     * which are in a row of their own above.
     *
     * @param letter of the key, in lower case; digits and punctuation marks have something to offer, too
     */
    public String[] startChoices(int pointer, int letter, String symbols) {
        return startChoices(handle, pointer, letter, symbols);
    }

    /**
     * The same after a flick up or down from a key, for any of them. Wherever the finger is by now, it is on the first of the symbols and
     * goes on from there; back over the key it is on none of them, or on what the letter itself offers.
     *
     * @param keyX the middle of the key, as keyY
     * @param letter of the key, or 0 if there only are the symbols
     */
    public String[] startFlick(float keyX, float keyY, boolean down, int letter, String symbols, float x, float y) {
        return startFlick(handle, keyX, keyY, down, letter, symbols, x, y);
    }

    /** The digit and the symbols that the original has above the letters of the top row; for startChoices(). */
    public static native String topRowSymbols(int column);

    /** Left, top, right and bottom of each choice, in pixels. The ones of the upper keys are above the keyboard. */
    public float[] choiceBounds() {
        return choiceBounds(handle);
    }

    /** Gives the index of the selected one, or -1 if the finger went away from them. */
    public int moveChoice(float x, float y) {
        return moveChoice(handle, x, y);
    }

    /** Letters go on with the word. What cannot be part of a word is returned instead, for insertCharacter(); otherwise "". */
    public String finishChoice(int pointer, double time) {
        return finishChoice(handle, pointer, time);
    }

    // The end of a word. With pauses, no space bar is needed: ask startsNewWord() before each down(), startedNewWord() after each
    // up() and finishedByPause() on every frame, and commit() the word if one says yes.

    /** @param seconds how short a pause ends a word if the fingers slide, 0.25 is usual. Taps have more time. */
    public void setPauses(boolean on, float seconds) {
        setPauses(handle, on, seconds);
    }

    /**
     * Instead of pauses: a swipe after a swipe is another word, and among taps the dictionary says where words begin. The best
     * suggestion may be several words then; see settleWord().
     */
    public void setConventional(boolean on) {
        setConventional(handle, on);
    }

    /** How many strokes the word being typed has, without the fingers that are down */
    public int strokeCount() {
        return strokeCount(handle);
    }

    /**
     * If the best suggestion is several words: leaves only the strokes of the first one. commit() it, and the others are there again.
     *
     * @param all or only the words before the last swipe, as taps after it may still turn out to be something else
     * @return how many strokes wait for the commit(), 0 if nothing changed
     */
    public int settleWord(boolean all, double now) {
        return settleWord(handle, all, now);
    }

    public boolean startsNewWord(float x, float y, double time) {
        return startsNewWord(handle, x, y, time);
    }

    /**
     * To be asked before a down() that does not start a new word: whether it is the third one, while the best suggestion already is
     * two words. If so, take the suggestions again, commit() the first one, which is the first word alone, and take them once more.
     */
    public boolean firstWordDone(float x, float y, double time) {
        return firstWordDone(handle, x, y, time);
    }

    /** How many seconds after the last up() another touch starts a new word. Negative while letters are tapped slowly. */
    public float pauseNeeded() {
        return pauseNeeded(handle);
    }

    /** Whether the last stroke belongs to the next word. It is left out of the suggestions until commit(), and stays after that. */
    public boolean startedNewWord() {
        return startedNewWord(handle);
    }

    public boolean finishedByPause(double time) {
        return finishedByPause(handle, time);
    }

    // The backspace key. Each step has to be done: tapped, held or dragged to the left it deletes, to the right it restores.

    public enum BackspaceStep { DELETE_WORD, DELETE_LETTER, RESTORE }

    public BackspaceStep[] backspaceDown(float x, float y, float keyWidth) {
        return backspace(0, x, y, keyWidth);
    }

    public BackspaceStep[] backspaceMove(float x, float y) {
        return backspace(1, x, y, 0);
    }

    public BackspaceStep[] backspaceUp() {
        return backspace(2, 0, 0, 0);
    }

    public void backspaceCancel() {
        backspace(3, 0, 0, 0);
    }

    /** @param elapsed seconds since the last frame */
    public BackspaceStep[] backspaceFrame(float elapsed) {
        return backspace(4, 0, 0, elapsed);
    }

    private BackspaceStep[] backspace(int action, float x, float y, float value) {
        int[] steps = backspace(handle, action, x, y, value);
        BackspaceStep[] out = new BackspaceStep[steps.length];
        for (int i = 0; i < steps.length; ++i) out[i] = BackspaceStep.values()[steps[i]];
        return out;
    }

    // Moving the cursor by dragging, from the space bar for example.

    public enum CursorStep { LEFT, RIGHT, UP, DOWN }

    /** @param keyWidth of a letter */
    public void startCursor(float x, float y, float keyWidth, float keyHeight) {
        startCursor(handle, x, y, keyWidth, keyHeight);
    }

    public CursorStep[] moveCursor(float x, float y) {
        int[] steps = moveCursor(handle, x, y);
        CursorStep[] out = new CursorStep[steps.length];
        for (int i = 0; i < steps.length; ++i) out[i] = CursorStep.values()[steps[i]];
        return out;
    }

    public boolean isTouching() {
        return isTouching(handle);
    }

    /** Forgets the word being typed. */
    public void clear() {
        clear(handle);
    }

    /** How many letters the word seems to have so far: [0] in the strokes that are done, [1] under the fingers. To show progress. */
    public int[] letters() {
        return letters(handle);
    }

    /** Forgets it, but not the stroke that startedNewWord() found. For strokes that are over and mean nothing. */
    public void nextWord() {
        nextWord(handle);
    }

    // Words. Best called when no finger is down any more.

    public Suggestion[] suggestions(int most, double now) {
        float[] scores = new float[2 * most];
        String[] texts = suggestions(handle, most, now, scores);
        Suggestion[] out = new Suggestion[texts.length];
        for (int i = 0; i < texts.length; ++i) out[i] = new Suggestion(texts[i], scores[2 * i], scores[2 * i + 1] != 0);
        return out;
    }

    /** Longer words that begin like what is being typed. */
    public String[] completions(int most, double now) {
        return completions(handle, most, now);
    }

    /** Phrases that may come next, while nothing is being typed. */
    public String[] nextPhrases(int most) {
        return nextPhrases(handle, most);
    }

    /** The cursor went elsewhere, or the text was changed by somebody else: tells what is before it. */
    public void setTextBefore(String text, double now) {
        setTextBefore(handle, text, now);
    }

    /** The user goes on with this word. */
    public void commit(String text, double now) {
        commit(handle, 0, text, now);
    }

    /** Another suggestion is chosen for the word committed last. */
    public void replaceLast(String text, double now) {
        commit(handle, 1, text, now);
    }

    /** The same for a word that was typed letter by letter without the engine. The text may be another one. */
    public void commitPecked(String pecked, String text, double now) {
        commitPecked(handle, pecked, text, now);
    }

    /**
     * What any word in the text could be instead; it comes first itself. If it was typed here lately, that is what it was
     * suggested with.
     * @param later how often the same word comes again after it
     */
    public String[] suggestionsFor(String written, int later) {
        return suggestionsFor(handle, written, later);
    }

    /** One of suggestionsFor() is chosen. The text around does not change. */
    public void replace(String from, String to, int later, double now) {
        replace(handle, from, to, later, now);
    }

    /** The word committed last is deleted. */
    public void deleteLast(double now) {
        commit(handle, 2, "", now);
    }

    /** Takes back the last strokes of the word being typed. False if there is none; then it is about deleteLast(). */
    public boolean undo() {
        return undo(handle);
    }

    /** After one of . ? ! */
    public void endSentence(char mark, double now) {
        commit(handle, 3, String.valueOf(mark), now);
    }

    // What the user says about a word. It counts more than what is learned from typing.

    public enum Rating { LEARN, UP, DOWN, FAVORITE, NEVER_SUGGEST }

    public static final class WordStatus {
        public final boolean known;
        /** How common it is, from 0 to 1; 0 if it is not to be suggested. */
        public final float score;
        /** If it was only typed a few times and may be forgotten: how far it got on the way to 9. Otherwise 0. */
        public final int points;

        WordStatus(float score, int points) {
            known = score >= 0;
            this.score = Math.max(score, 0);
            this.points = points;
        }
    }

    public WordStatus wordStatus(String word) {
        float[] values = wordStatus(handle, word);
        return new WordStatus(values[0], (int) values[1]);
    }

    /**
     * How a word is written within a sentence, with straight quotes: as the dictionary has it, or if it is not known, as it is here
     * after this text, but without a capital that only starts the sentence.
     */
    public String writtenAs(String word, String textBefore) {
        return writtenAs(handle, word, textBefore);
    }

    public static final class ChangedWord {
        public final String text;
        public final WordStatus status;
        /** The user rated or learned it by hand. */
        public final boolean byHand;

        ChangedWord(String line) {
            String[] parts = line.split("\t");
            text = parts[0];
            status = new WordStatus(Integer.parseInt(parts[1]) / 255f, Integer.parseInt(parts[2]));
            byHand = parts[3].equals("1");
        }
    }

    /** The words that are not as they were in the word list, in alphabetical order. */
    public ChangedWord[] changedWords() {
        String[] lines = changedWords(handle);
        ChangedWord[] out = new ChangedWord[lines.length];
        for (int i = 0; i < lines.length; ++i) out[i] = new ChangedWord(lines[i]);
        return out;
    }

    /** @param capitals at the start of sentences */
    public void setWriting(boolean capitals, boolean curlyQuotes) {
        setWriting(handle, capitals, curlyQuotes);
    }

    /** With LEARN, the word is written like this from now on: "word", "Word" or "WORD". */
    public void rateWord(Rating rating, String word) {
        rateWord(handle, rating.ordinal(), word);
    }

    // Spaces. They come when they are needed: before the next word, not after the last one.

    /** What to do at the cursor: first remove so many characters before it, then insert the text. */
    public static final class Edit {
        public final int remove;
        public final String insert;

        public Edit(int remove, String insert) {
            this.remove = remove;
            this.insert = insert;
        }
    }

    public Edit insertWord(String textBefore, String word) {
        return insertion(0, textBefore, word, 0);
    }

    /** Whether insertWord() will start with a space, to show the word while it is typed. */
    public boolean needsSpace(String textBefore, String word) {
        return needsSpace(handle, textBefore, word);
    }

    /** The space bar. Twice in a row ends the sentence. */
    public Edit insertSpace(String textBefore, double now) {
        return insertion(1, textBefore, "", now);
    }

    /** Punctuation, digits, symbols; not letters. */
    public Edit insertCharacter(String textBefore, String character) {
        return insertion(2, textBefore, character, 0);
    }

    /** To be called when something is deleted, or the cursor moves. */
    public void resetSpacing() {
        resetSpacing(handle);
    }

    /** To be called after inserting something else that is like a word, such as an emoji: the next word gets a space. */
    public void expectSpace() {
        expectSpace(handle);
    }

    private Edit insertion(int kind, String textBefore, String text, double now) {
        int[] remove = new int[1];
        String insert = insertion(handle, kind, textBefore, text, now, remove);
        return new Edit(remove[0], insert);
    }

    public Shift shift() {
        return Shift.values()[shift(handle)];
    }

    /** What the shift key does. Sentences start with a capital by themselves. */
    public void setShift(Shift shift) {
        setShift(handle, shift.ordinal());
    }

    @Override
    public void close() {
        if (handle != 0) destroy(handle);
        handle = 0;
    }

    private static native long create(byte[] words);
    private static native void destroy(long handle);
    private static native void setLayout(long handle, int[] letters, float[] bounds, float width);
    private static native void load(long handle, byte[] saved);
    private static native byte[] save(long handle);
    private static native void touch(long handle, int action, int pointer, float x, float y, double time);
    private static native void frame(long handle, double time);
    private static native boolean isTouching(long handle);
    private static native boolean isHeld(long handle, int pointer, float seconds);
    private static native String[] startChoices(long handle, int pointer, int letter, String symbols);
    private static native String[] startFlick(long handle, float keyX, float keyY, boolean down, int letter, String symbols, float x, float y);
    private static native float[] choiceBounds(long handle);
    private static native int moveChoice(long handle, float x, float y);
    private static native String finishChoice(long handle, int pointer, double time);
    private static native void clear(long handle);
    private static native void nextWord(long handle);
    private static native int[] letters(long handle);
    private static native String[] suggestions(long handle, int most, double now, float[] scores);
    private static native String[] completions(long handle, int most, double now);
    private static native String[] nextPhrases(long handle, int most);
    private static native void setTextBefore(long handle, String text, double now);
    private static native void commit(long handle, int action, String text, double now);
    private static native String insertion(long handle, int kind, String textBefore, String text, double now, int[] remove);
    private static native boolean needsSpace(long handle, String textBefore, String word);
    private static native void resetSpacing(long handle);
    private static native void expectSpace(long handle);
    private static native void setPauses(long handle, boolean on, float seconds);
    private static native void setConventional(long handle, boolean on);
    private static native int strokeCount(long handle);
    private static native int settleWord(long handle, boolean all, double now);
    private static native boolean startedNewWord(long handle);
    private static native boolean firstWordDone(long handle, float x, float y, double time);
    private static native float pauseNeeded(long handle);
    private static native float[] wordStatus(long handle, String word);
    private static native String writtenAs(long handle, String word, String textBefore);
    private static native String[] changedWords(long handle);
    private static native void setWriting(long handle, boolean capitals, boolean curlyQuotes);
    private static native void rateWord(long handle, int rating, String word);
    private static native boolean startsNewWord(long handle, float x, float y, double time);
    private static native boolean finishedByPause(long handle, double time);
    private static native void startCursor(long handle, float x, float y, float keyWidth, float keyHeight);
    private static native int[] moveCursor(long handle, float x, float y);
    private static native int[] backspace(long handle, int action, float x, float y, float value);
    private static native String[] suggestionsFor(long handle, String written, int later);
    private static native void replace(long handle, String from, String to, int later, double now);
    private static native void commitPecked(long handle, String pecked, String text, double now);
    private static native boolean undo(long handle);
    private static native int shift(long handle);
    private static native void setShift(long handle, int shift);
}
