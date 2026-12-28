import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import com.nqind.noortype.engine.SwipeKeyboard;

/** Uses the binding as an app would, on a screen of 1080 pixels with keys that are higher than wide. */
public final class SwipeKeyboardTest {
    static final float KEY = 108, ROW = 160, TOP = 40;
    static final String[] ROWS = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    static final float[] LEFT = {0, KEY / 2, 1.5f * KEY};
    static double now = 1.7e9;
    static int failures = 0;

    static void check(boolean ok, String what) {
        if (ok) return;
        System.out.println("failed: " + what);
        ++failures;
    }

    static float[] center(char c) {
        for (int row = 0; row < 3; ++row) {
            int i = ROWS[row].indexOf(c);
            if (i >= 0) return new float[] {LEFT[row] + (i + 0.5f) * KEY, TOP + (row + 0.5f) * ROW};
        }
        throw new IllegalArgumentException();
    }

    static void swipe(SwipeKeyboard k, String word) {
        Random random = new Random(word.hashCode());
        now += 0.5;
        float[] at = center(word.charAt(0));
        k.down(7, at[0], at[1], now);
        for (int i = 0; i < word.length(); ++i) {
            float[] to = center(word.charAt(i));
            for (int step = 1; step <= 14; ++step) {
                float f = Math.min(step / 11f, 1), smooth = f * f * (3 - 2 * f);
                now += 0.008;
                k.move(7, at[0] + (to[0] - at[0]) * smooth + (float) random.nextGaussian() * 3, at[1] + (to[1] - at[1]) * smooth + (float) random.nextGaussian() * 3, now);
                if (step % 2 == 0) k.frame(now);
            }
            at = to;
        }
        check(k.isTouching(), "touching");
        k.up(7, at[0], at[1], now += 0.01);
        check(!k.isTouching(), "not touching");
    }

    static String hold(SwipeKeyboard k, char key, String choice, String symbols) {
        float[] at = center(key);
        now += 0.5;
        k.down(3, at[0], at[1], now);
        for (int i = 0; i < 40 && !k.isHeld(3, 0.34f); ++i) k.frame(now += 1 / 60.0);
        String[] choices = k.startChoices(3, key, symbols);
        float[] bounds = k.choiceBounds();
        int wanted = Arrays.asList(choices).indexOf(choice);
        check(wanted >= 0 && bounds.length == 4 * choices.length, "choices " + Arrays.toString(choices));
        float x = (bounds[4 * wanted] + bounds[4 * wanted + 2]) / 2, y = (bounds[4 * wanted + 1] + bounds[4 * wanted + 3]) / 2 + ROW;
        if (choice.equals("\u00e9")) check(Math.abs(x - at[0] - KEY) < 4 && Math.abs(y - at[1]) < 4, "what the words have comes first " + x + " " + y);
        int selected = -1;
        for (int i = 1; i <= 10; ++i) {
            selected = k.moveChoice(at[0] + (x - at[0]) * i / 10, at[1] + (y - at[1]) * i / 10);
            k.frame(now += 1 / 60.0);
        }
        check(selected == wanted, "selected " + selected);
        return k.finishChoice(3, now);
    }

    static void setLayout(SwipeKeyboard k) {
        int[] letters = new int[29];
        float[] bounds = new float[4 * 29];
        int n = 0;
        for (int row = 0; row < 3; ++row)
            for (int i = 0; i < ROWS[row].length(); ++i, ++n) {
                letters[n] = ROWS[row].charAt(i);
                float x = LEFT[row] + i * KEY, y = TOP + row * ROW;
                System.arraycopy(new float[] {x, y, x + KEY, y + ROW}, 0, bounds, 4 * n, 4);
            }
        System.arraycopy(new float[] {0, TOP + 2 * ROW, 1.5f * KEY, TOP + 3 * ROW}, 0, bounds, 4 * n++, 4);  // shift
        System.arraycopy(new float[] {8.5f * KEY, TOP + 2 * ROW, 1080, TOP + 3 * ROW}, 0, bounds, 4 * n++, 4);  // backspace
        letters[n] = ' ';
        System.arraycopy(new float[] {2.5f * KEY, TOP + 3 * ROW, 7.5f * KEY, TOP + 4 * ROW}, 0, bounds, 4 * n, 4);
        k.setLayout(letters, bounds, 1080);
    }

    public static void main(String[] args) {
        byte[] words = ("hello\t170\nhell\t150\nworld\t215\nword\t210\nkeyboard\t150\nquick\t170\nbrown\t165\nfox\t140\njumps\t120\nlazy\t130\n"
                + "dog\t180\nmagic\t150\nit's\t230\nsee\t230\nyou\t250\nsoon\t200\nson\t120\ncaf\u00e9\t140\n").getBytes(StandardCharsets.UTF_8);
        byte[] saved;
        try (SwipeKeyboard k = new SwipeKeyboard(words)) {
            setLayout(k);
            k.setTextBefore("", now);
            for (String word : new String[] {"hello", "world", "keyboard", "quick", "brown", "fox", "jumps", "lazy", "dog", "magic", "cafe"}) {
                swipe(k, word);
                SwipeKeyboard.Suggestion[] all = k.suggestions(3, now);
                String want = word.equals("cafe") ? "caf\u00e9" : word;
                if (word.equals("hello")) want = "Hello";
                check(all.length > 0 && all[0].text.equals(want), word + " gave " + (all.length > 0 ? all[0].text + " " + all[0].score : "nothing"));
                k.commit(want, now);
            }
            k.endSentence('!', now);
            check(k.shift() == SwipeKeyboard.Shift.NEXT, "shift after a sentence");
            k.setShift(SwipeKeyboard.Shift.LOCK);
            swipe(k, "fox");
            check(k.suggestions(1, now)[0].text.equals("FOX"), "caps lock");
            k.clear();
            check(k.suggestions(1, now).length == 0, "clear");
            swipe(k, "fox");
            float[] f = center('f');
            k.down(1, f[0], f[1], now);
            check(k.letters()[0] >= 3 && k.letters()[1] == 1, "letters " + Arrays.toString(k.letters()));
            k.cancel(1);
            k.clear();
            check(k.letters()[0] == 0 && k.letters()[1] == 0, "no letters");
            // Strokes that mean nothing do not spoil the next word.
            swipe(k, "zqpmwoxk");
            check(k.suggestions(1, now).length == 0, "nonsense");
            k.nextWord();
            swipe(k, "fox");
            check(k.suggestions(1, now)[0].text.equals("FOX"), "a word after nonsense");
            k.clear();
            k.setConventional(true);
            swipe(k, "fox");
            swipe(k, "dog");
            check(k.suggestions(1, now)[0].text.equals("FOX DOG") && k.strokeCount() == 2, "two swipes, two words");
            check(k.settleWord(false, now) == 1 && k.strokeCount() == 1, "the first one is done");
            k.commit("FOX", now);
            check(k.suggestions(1, now)[0].text.equals("DOG") && k.settleWord(true, now) == 0, "the second one is left");
            k.setConventional(false);
            k.clear();
            check(k.insertWord("", "Hi").insert.equals("Hi") && k.insertWord("Hi", "you").insert.equals(" you"), "spaces");
            check(k.needsSpace("Hi you", "it") && !k.needsSpace("Hi you ", "it"), "needs a space");
            check(!k.needsSpace("Hi John", "\u2019s") && k.needsSpace("Hi John", "\u2019cause"), "endings belong to the word before");
            k.resetSpacing();
            check(!k.needsSpace("Hi \ud83d\ude00", "it"), "no space after something else");
            k.expectSpace();
            check(k.needsSpace("Hi \ud83d\ude00", "it"), "but after an emoji");
            check(k.insertSpace("Hi you", 1).insert.equals(" "), "space");
            SwipeKeyboard.Edit end = k.insertSpace("Hi you ", 1.2);
            check(end.remove == 1 && end.insert.equals(". "), "double space");
            k.startCursor(0, 0, 100, 100);
            check(k.moveCursor(-25, 0)[0] == SwipeKeyboard.CursorStep.LEFT, "cursor");
            check(k.backspaceDown(500, 0, 100).length == 0, "backspace");
            check(k.backspaceUp()[0] == SwipeKeyboard.BackspaceStep.DELETE_WORD, "backspace tapped");
            check(!k.undo(), "nothing to undo");
            swipe(k, "fox");
            check(k.undo() && !k.undo(), "undo");
            check(k.suggestionsFor("nothing", 0)[0].equals("nothing"), "suggestions for a word that was not typed");
            k.setShift(SwipeKeyboard.Shift.NONE);
            check(hold(k, 'e', "\u00e9", "").isEmpty() && k.suggestions(1, now)[0].text.equals("\u00e9"), "accent");
            k.clear();
            check(hold(k, 'e', "3", "3#").equals("3") && k.suggestions(1, now).length == 0, "symbol");
            k.rateWord(SwipeKeyboard.Rating.LEARN, "NASA");
            k.rateWord(SwipeKeyboard.Rating.NEVER_SUGGEST, "son");
            SwipeKeyboard.ChangedWord[] changed = k.changedWords();
            int seen = 0;
            for (SwipeKeyboard.ChangedWord w : changed) if (w.byHand && (w.text.equals("NASA") || w.text.equals("son") && w.status.score == 0)) ++seen;
            check(seen == 2 && k.wordStatus("nasa").known && !k.wordStatus("nobody").known, "words by hand");
            check(k.writtenAs("nasa", "").equals("NASA") && k.writtenAs("Nobody", "Hi. ").equals("nobody") && k.writtenAs("Nobody", "Hi ").equals("Nobody"), "written as");
            for (String word : new String[] {"see", "you", "soon"}) {
                swipe(k, word);
                k.commit(word, now);
            }
            k.deleteLast(now);
            swipe(k, "soon");
            k.commit("soon", now);
            k.replaceLast("\ud83d\ude42", now);  // whatever
            k.replaceLast("soon", now);
            k.endSentence('.', now);
            saved = k.save();
        }
        try (SwipeKeyboard k = new SwipeKeyboard(words)) {
            setLayout(k);
            k.load(saved);
            k.setTextBefore("I will see you ", now);
            check(Arrays.asList(k.nextPhrases(3)).contains("soon"), "next phrase " + Arrays.toString(k.nextPhrases(3)));
            swipe(k, "wo");
            check(Arrays.asList(k.completions(5, now)).contains("world"), "completion " + Arrays.toString(k.completions(5, now)));
        }
        SwipeKeyboard closed = new SwipeKeyboard(words);
        closed.close();
        closed.close();
        try {
            closed.frame(now);
            check(false, "used after it was closed");
        } catch (IllegalStateException expected) {
        }
        try (SwipeKeyboard k = new SwipeKeyboard("not a list \u0000 \ud83d".getBytes(StandardCharsets.UTF_8))) {
            // Without a layout
            k.down(0, 5, 5, now);
            k.up(0, Float.NaN, Float.POSITIVE_INFINITY, now + 0.1);
            check(k.suggestions(3, now).length == 0 && k.startChoices(0, -1, "").length == 0, "nothing to say");
            k.setTextBefore("\ud83d", now);  // half an emoji
            k.commit("\ud83d\ude42\u0000", now);
        }
        System.out.println(failures == 0 ? "ok" : failures + " failures");
        System.exit(failures == 0 ? 0 : 1);
    }
}
