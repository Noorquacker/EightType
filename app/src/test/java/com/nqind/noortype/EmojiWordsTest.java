package com.nqind.noortype;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.Before;
import org.junit.Test;

public final class EmojiWordsTest {
    private static final String CAT = "\ud83d\udc08", BLACK_CAT = CAT + "\u200d\u2b1b", DOG = "\ud83d\udc15", PIZZA = "\ud83c\udf55", RED_HEART = "\u2764\ufe0f";
    private EmojiWords words;
    private Set<String> all;

    @Before
    public void read() throws Exception {
        List<String> lines = CharactersTest.read("emoji_words.tsv");
        all = new HashSet<>();
        for (String line : lines) all.add(line.split("\t")[0]);
        words = new EmojiWords(String.join("\n", lines), all);
    }

    private List<String> find(String text, boolean unfinished) {
        return words.find(text, unfinished, Collections.emptyList(), 24);
    }

    @Test
    public void wholeWords() {
        assertEquals(CAT, find("cat", false).get(0));
        assertEquals(CAT, find("Cat!", false).get(0));
        assertTrue(find("cat", false).contains(BLACK_CAT));
        assertEquals(BLACK_CAT, find("black cat", false).get(0));
        assertEquals(RED_HEART, find("red heart", false).get(0));
        assertTrue(find("ca", false).isEmpty());
        assertTrue(find("vumpix", false).isEmpty() && find(" . ", false).isEmpty() && find("", true).isEmpty());
    }

    @Test
    public void otherFormsOfWords() {
        assertEquals(DOG, find("dogs", false).get(0));
        assertEquals(DOG, find("dog\u2019s", false).get(0));
        assertEquals(find("love", false), find("loved", false));
        assertEquals(find("party", false), find("parties", false));
    }

    @Test
    public void beginningsWhileTyping() {
        assertEquals(PIZZA, find("piz", true).get(0));
        assertEquals(RED_HEART, find("red hea", true).get(0));
    }

    @Test
    public void onlyWhatThePhoneHasAndRecentOnesFirst() {
        all.remove(CAT);
        assertFalse(new EmojiWords(CAT + "\tcat\tpet", all).find("cat", false, Collections.emptyList(), 9).contains(CAT));
        List<String> usual = find("happy", false);
        String third = usual.get(2);
        assertEquals(third, words.find("happy", false, Arrays.asList(third), 24).get(0));
        assertEquals(5, words.find("happy", false, Collections.emptyList(), 5).size());
    }
}
