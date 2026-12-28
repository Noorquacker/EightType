package com.nqind.noortype;

import android.content.Context;
import android.util.Log;
import com.nqind.noortype.engine.SwipeKeyboard.Suggestion;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;

/**
 * If the user wants that: what the fingers did for words that came out wrong, to make the engine better. It is only in a file of the
 * app, until the user exports it. engine/examples/replay.rs reads it.
 *
 * A word that is deleted and typed again, maybe several times, is only written once it stays: what it is then was meant by all tries.
 */
final class Misreadings {
    private static final int REMEMBERED = 20;  // words that can be corrected
    private static final double RETYPE = 13;  // seconds from one try to the next, as in the engine
    private static final long MOST = 5_000_000;  // bytes

    private static final class Word {
        final String guesses, strokes, keys;
        String text;

        Word(String text, String guesses, String strokes, String keys) {
            this.keys = keys;
            this.text = text;
            this.guesses = guesses;
            this.strokes = strokes;
        }
    }

    private final File file;
    private final ArrayDeque<Word> words = new ArrayDeque<>();
    private final List<Word> tries = new ArrayList<>();  // of the same word, all deleted
    private Word last;  // that was typed after them, null if it was deleted as well
    private double time;  // of the last thing that happened to them
    private String keys = "", written = "";  // the layout, and the one that is in the file

    Misreadings(File file) {
        this.file = file;
    }

    static File file(Context context) {
        return new File(context.getFilesDir(), "misread");
    }

    void setLayout(int[] letters, float[] bounds, float width) {
        StringBuilder out = new StringBuilder("keys\t").append(width);
        for (int i = 0; i < letters.length; ++i) {
            if (letters[i] == 0) continue;
            out.append('\t').append(letters[i]);
            for (int k = 0; k < 4; ++k) out.append(',').append(bounds[4 * i + k]);
        }
        keys = out.toString();
    }

    /** A word is done. @param guesses what the engine made of it, the best first @param text what the user took */
    void add(Suggestion[] guesses, String text, Strokes strokes, double now) {
        if (guesses.length == 0 || strokes.count() == 0) {
            addOther(text, now);
            return;
        }
        Word word = new Word(guesses[0].text, list(guesses), strokes.toString(), keys);
        follow(word, now);
        change(word, text);
        words.addLast(word);
        if (words.size() > REMEMBERED) words.removeFirst();
    }

    /** One that was pecked or offered. It only says what was meant before. */
    void addOther(String text, double now) {
        follow(new Word(text, "", "", keys), now);
    }

    private void follow(Word word, double now) {
        if (last != null || now - time > RETYPE) endTries();
        last = word;
        time = now;
    }

    private static String list(Suggestion[] guesses) {
        StringBuilder out = new StringBuilder();
        for (Suggestion s : guesses) out.append(out.length() > 0 ? "|" : "").append(s.text);
        return out.toString();
    }

    void replace(String from, String to) {
        Word word = find(from);
        if (word != null) change(word, to);
        else if (last != null && last.text.equals(from)) last.text = to;
    }

    private void change(Word word, String to) {
        if (!word.text.equalsIgnoreCase(to)) write(word, "chosen", to);  // other capitals are no other word
        word.text = to;
    }

    /** Another word will follow, which is the one that was meant. */
    void delete(String text, double now) {
        Word word = last != null && last.text.equals(text) ? last : find(text);
        if (word == null) return;
        if (word != last || now - time > RETYPE) endTries();  // it is another one, further back, or was fine for a while
        words.remove(word);
        last = null;
        if (!word.strokes.isEmpty()) tries.add(word);
        time = now;
    }

    private Word find(String text) {
        for (Iterator<Word> i = words.descendingIterator(); i.hasNext();) {
            Word w = i.next();
            if (w.text.equals(text)) return w;
        }
        return null;
    }

    /** The same for a word that was not done yet. It comes again for each stroke that is taken back. */
    void delete(Suggestion[] guesses, Strokes strokes, double now) {
        if (guesses.length == 0 || strokes.count() == 0) return;
        if (last != null || now - time > RETYPE) endTries();
        time = now;
        String done = strokes.toString();
        if (!tries.isEmpty() && tries.get(tries.size() - 1).strokes.startsWith(done)) return;  // the rest of the same try
        tries.add(new Word(guesses[0].text, list(guesses), done, keys));
    }

    /** The last word stays, or there is none. Also when more is deleted than that word, as what comes next is another one. */
    void endTries() {
        for (Word w : tries) {
            if (last != null) {
                if (!w.text.equalsIgnoreCase(last.text)) write(w, "retyped", last.text);
            } else if (tries.size() > 1) {  // a single one may just not be wanted any more
                write(w, "erased", "");
            }
        }
        tries.clear();
        last = null;
    }

    void forget() {
        endTries();
        words.clear();
    }

    private void write(Word word, String how, String meant) {
        if (file.length() > MOST) return;
        String line = String.format(Locale.ROOT, "word\t%s\t%s\t%s\t%s%s\n", how, word.text, meant, word.guesses, word.strokes);
        if (!file.exists()) written = "";
        if (!written.equals(word.keys)) line = word.keys + "\n" + line;
        try (FileOutputStream out = new FileOutputStream(file, true)) {
            out.write(line.getBytes("UTF-8"));
            written = word.keys;
        } catch (IOException e) {
            Log.w("Misreadings", "cannot save a swipe", e);
        }
    }
}
