package com.nqind.noortype;

import static org.junit.Assert.assertEquals;

import com.nqind.noortype.engine.SwipeKeyboard.Suggestion;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public final class MisreadingsTest {
    @Rule
    public final TemporaryFolder folder = new TemporaryFolder();
    private File file;
    private Misreadings all;
    private double now = 1000;

    @Before
    public void start() {
        file = new File(folder.getRoot(), "misread");
        all = new Misreadings(file);
        all.setLayout(new int[] {'a'}, new float[] {0, 0, 1, 1}, 1);
    }

    private static Suggestion[] read(String word) {
        return new Suggestion[] {new Suggestion(word, 1, false)};
    }

    /** Each word moves in its own way. */
    private static Strokes swipe(String word, int count) {
        Strokes s = new Strokes();
        for (int i = 0; i < count; ++i) {
            s.down(0, word.hashCode() % 1000, i, i);
            s.up(0, word.length(), i, i + 0.5);
        }
        return s;
    }

    private void type(String word) {
        all.add(read(word), word, swipe(word, 1), ++now);
    }

    private void eraseOpen(String word) {
        all.delete(read(word), swipe(word, 1), ++now);
    }

    private void erase(String word) {
        all.delete(word, ++now);
    }

    /** How, what it was, and what was meant */
    private void saved(String... expected) throws IOException {
        List<String> found = new ArrayList<>();
        if (file.exists()) {
            for (String line : Files.readAllLines(file.toPath())) {
                String[] f = line.split("\t");
                if (f[0].equals("word")) found.add((f[1] + " " + f[2] + " " + f[3]).trim());
            }
        }
        assertEquals(Arrays.asList(expected), found);
    }

    @Test
    public void allTriesAreSavedWithTheWordThatStayed() throws IOException {
        type("keyword");
        erase("keyword");
        type("Newbury");
        erase("Newbury");
        eraseOpen("keyed");
        type("keyboard");
        saved();  // it may still be wrong
        type("and");
        saved("retyped keyword keyboard", "retyped Newbury keyboard", "retyped keyed keyboard");
        all.forget();
        saved("retyped keyword keyboard", "retyped Newbury keyboard", "retyped keyed keyboard");
    }

    @Test
    public void givingUpIsSavedAsWell() throws IOException {
        eraseOpen("keyword");
        eraseOpen("Newbury");
        all.forget();
        saved("erased keyword", "erased Newbury");
    }

    @Test
    public void aSingleDeletedWordIsNoMistake() throws IOException {
        type("hello");
        erase("hello");
        all.forget();
        saved();
    }

    @Test
    public void wordsThatAreDeletedOneAfterAnotherAreNoTries() throws IOException {
        type("one");
        type("two");
        erase("two");
        erase("one");
        type("three");
        all.forget();
        saved("retyped one three");
    }

    @Test
    public void whatComesAfterMoreIsDeletedIsAnotherWord() throws IOException {
        type("good");
        erase("good");
        all.endTries();
        type("so");
        all.forget();
        saved();
    }

    @Test
    public void takingBackAWordStrokeByStrokeIsOneTry() throws IOException {
        for (int left = 3; left > 0; --left) all.delete(read("abc".substring(0, left)), swipe("abc", left), ++now);
        type("abd");
        all.forget();
        saved("retyped abc abd");
    }

    @Test
    public void whatIsPeckedInTheEndWasMeant() throws IOException {
        eraseOpen("keyword");
        eraseOpen("Newbury");
        all.addOther("Noorquacker", ++now);
        all.forget();
        saved("retyped keyword Noorquacker", "retyped Newbury Noorquacker");
    }

    @Test
    public void theBarCanChangeTheLastTry() throws IOException {
        eraseOpen("keyword");
        type("Newbury");
        all.replace("Newbury", "keyboard");
        type("and");
        saved("chosen Newbury keyboard", "retyped keyword keyboard");
    }

    @Test
    public void aWordAfterALongBreakIsAnotherOne() throws IOException {
        eraseOpen("keyword");
        now += 60;
        type("hello");
        all.forget();
        saved();
    }
}
