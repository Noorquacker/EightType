package com.nqind.noortype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.Test;

public final class CharactersTest {
    private static final String BLACK_CAT = "\ud83d\udc08\u200d\u2b1b";
    private static final String FAMILY = "\ud83d\udc68\u200d\ud83d\udc69\u200d\ud83d\udc67\u200d\ud83d\udc66";  // man, woman, girl, boy
    private static final String[] PARTS = {
        BLACK_CAT, FAMILY,
        "\ud83d\udc4d\ud83c\udffd",  // thumbs up with a skin tone
        "\ud83d\udc69\ud83c\udffd\u200d\ud83d\ude80",  // astronaut with a skin tone
        "\ud83e\uddd1\ud83c\udffb\u200d\ud83e\udd1d\u200d\ud83e\uddd1\ud83c\udfff",  // two people with two skin tones
        "\ud83c\uddeb\ud83c\uddf7",  // flag of France
        "\ud83c\udff4\udb40\udc67\udb40\udc62\udb40\udc65\udb40\udc6e\udb40\udc67\udb40\udc7f",  // flag of England
        "\ud83c\udff3\ufe0f\u200d\ud83c\udf08",  // rainbow flag
        "\u2764\ufe0f\u200d\ud83d\udd25",  // heart on fire
        "\ud83c\udfc3\ud83c\udffd\u200d\u2640\ufe0f\u200d\u27a1\ufe0f",  // woman running to the right
        "\u2764\ufe0f", "\u263a\ufe0f", "\u2b1b", "\u26bd", "1\ufe0f\u20e3", "\ud83d\ude00",
        "\ud83e\udeea",  // one of 2025, which this Java does not know
    };

    private static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        for (Characters.Word w : Characters.words(text)) out.add(text.substring(w.start, w.end));
        return out;
    }

    private static String backspace(String text) {
        return text.substring(0, Characters.last(text));
    }

    private static String deleteWord(String text) {
        return text.substring(0, Characters.beforeLastWord(text));
    }

    @Test
    public void emojiOfSeveralPartsAreOne() {
        for (String s : PARTS) {
            assertEquals(Arrays.asList(s), Characters.split(s));
            assertEquals(Arrays.asList(s, s), Characters.split(s + s));
            assertEquals(Arrays.asList("Hi", s), words("Hi " + s + " "));
            assertEquals(Arrays.asList("Hi", s, s, "ok"), words("Hi" + s + s + "ok"));
        }
        assertEquals(Arrays.asList(PARTS), Characters.split(String.join("", PARTS)));
    }

    @Test
    public void backspaceTakesOneWholeEmoji() {
        for (String s : PARTS) {
            assertEquals("Hi " + BLACK_CAT, backspace("Hi " + BLACK_CAT + s));
            assertEquals("Hi " + BLACK_CAT, deleteWord("Hi " + BLACK_CAT + s));
            assertEquals("Hi ", deleteWord("Hi " + s + " "));
            assertEquals(s, deleteWord(s + "ok"));
        }
    }

    @Test
    public void lettersAndMarks() {
        assertEquals("caf", backspace("cafe\u0301"));  // an accent of its own
        assertEquals("", backspace("a"));
        assertEquals("", backspace(""));
        assertEquals("", deleteWord(""));
        assertEquals("", deleteWord("   "));
        assertEquals("well, ", deleteWord("well, don\u2019t  "));
        assertEquals("well", deleteWord("well, "));
        assertEquals("NoorType", deleteWord("NoorType\u2122"));
        assertEquals(Arrays.asList("It's", "20", "NoorType", "\ud835\udc9c"), words("“It's” 20° NoorType™ (\ud835\udc9c)"));
        assertEquals(Arrays.asList("cafe\u0301"), words("cafe\u0301!"));
        assertEquals(2, words("\u0646\u200d \u0646\u200d\u0646").size());  // letters that join stay in their word
    }

    @Test
    public void wordsAtTheCursor() {
        assertNull(Characters.lastWord("Hi "));
        assertNull(Characters.lastWord(""));
        assertEquals(3, Characters.lastWord("Hi there").start);
        assertEquals(3, Characters.lastWord("Hi " + FAMILY).start);
        assertEquals(2, Characters.endOfLetters("ok" + BLACK_CAT));
        assertEquals(0, Characters.endOfLetters(BLACK_CAT + "ok"));
        assertEquals(0, Characters.endOfLetters(" ok"));
    }

    /** All that the app has: emoji.tsv is one long text for each category, emoji_words.tsv has a line for each. */
    @Test
    public void everyEmojiOfTheApp() throws Exception {
        List<String> split = new ArrayList<>(), lines = new ArrayList<>();
        for (String line : read("emoji.tsv")) split.addAll(Characters.split(line.split("\t")[1]));
        for (String line : read("emoji_words.tsv")) lines.add(line.split("\t")[0]);
        assertEquals(lines, split);
        for (String s : lines) assertEquals(s, "", deleteWord(s));
    }

    static List<String> read(String asset) throws Exception {
        return Files.readAllLines(Paths.get("src/main/assets", asset), StandardCharsets.UTF_8);
    }
}
