package com.nqind.noortype;

import android.content.Context;
import android.util.Log;
import com.nqind.noortype.engine.SwipeKeyboard.Suggestion;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Iterator;
import java.util.Locale;

/**
 * If the user wants that: what the fingers did for words that came out wrong, to make the engine better. It is only in a file of the
 * app, until the user exports it. engine/examples/replay.rs reads it.
 */
final class Misreadings {
    private static final int REMEMBERED = 20;  // words that can be corrected
    private static final double RETYPE = 13;  // seconds, as in the engine
    private static final long MOST = 5_000_000;  // bytes

    private static final class Word {
        final String guesses, strokes, keys;
        String text;
        double time;

        Word(String text, String guesses, String strokes, String keys) {
            this.keys = keys;
            this.text = text;
            this.guesses = guesses;
            this.strokes = strokes;
        }
    }

    private final Context context;
    private final ArrayDeque<Word> words = new ArrayDeque<>();
    private Word deleted;
    private String keys = "", written = "";  // the layout, and the one that is in the file

    Misreadings(Context context) {
        this.context = context;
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
        if (guesses.length == 0 || strokes.count() == 0) return;
        String got = guesses[0].text;
        Word word = new Word(got, list(guesses), strokes.toString(), keys);
        if (deleted != null && now - deleted.time < RETYPE && !deleted.text.equals(text)) write(deleted, "retyped", text);
        deleted = null;
        change(word, text);
        words.addLast(word);
        if (words.size() > REMEMBERED) words.removeFirst();
    }

    private static String list(Suggestion[] guesses) {
        StringBuilder out = new StringBuilder();
        for (Suggestion s : guesses) out.append(out.length() > 0 ? "|" : "").append(s.text);
        return out.toString();
    }

    void replace(String from, String to) {
        for (Iterator<Word> i = words.descendingIterator(); i.hasNext();) {
            Word w = i.next();
            if (!w.text.equals(from)) continue;
            change(w, to);
            return;
        }
    }

    private void change(Word word, String to) {
        if (!word.text.equalsIgnoreCase(to)) write(word, "chosen", to);  // other capitals are no other word
        word.text = to;
    }

    /** Another word will follow, which is the one that was meant. */
    void delete(String text, double now) {
        for (Iterator<Word> i = words.descendingIterator(); i.hasNext();) {
            Word w = i.next();
            if (!w.text.equals(text)) continue;
            i.remove();
            deleted = w;
            deleted.time = now;
            return;
        }
    }

    /** The same for a word that was not done yet. */
    void delete(Suggestion[] guesses, Strokes strokes, double now) {
        if (guesses.length == 0 || strokes.count() == 0) return;
        deleted = new Word(guesses[0].text, list(guesses), strokes.toString(), keys);
        deleted.time = now;
    }

    void forget() {
        words.clear();
        deleted = null;
    }

    private void write(Word word, String how, String meant) {
        File file = file(context);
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
