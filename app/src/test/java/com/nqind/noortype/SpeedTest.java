package com.nqind.noortype;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public final class SpeedTest {
    private final Speed speed = new Speed();

    /** From a touch to another one, after which the line is that long */
    private void type(double from, double to, int length) {
        speed.touch(from);
        speed.touch(to);
        speed.write(length);
    }

    private void shows(double expected) {
        assertEquals(expected, speed.wordsPerMinute(), 0.01);
    }

    @Test
    public void fiveCharactersAreAWord() {
        shows(0);
        type(100, 106, 10);
        shows(20);
    }

    @Test
    public void mistakesTakeTimeButAreNoWords() {
        type(0, 2, 10);
        type(2, 4, 19);
        type(4, 5, 10);  // deleted
        type(5, 7, 18);
        type(7, 8, 10);
        type(8, 12, 20);
        shows(20);
    }

    @Test
    public void theFirstWordMayBeWrongAsWell() {
        type(0, 2, 5);
        type(3, 4, 0);
        shows(0);
        type(5, 6, 10);
        shows(20);
    }

    @Test
    public void aLineThatWasGivenUpTakesNoTime() {
        type(0, 2, 5);
        type(3, 4, 0);
        type(100, 106, 10);
        shows(20);
    }

    @Test
    public void blankLinesShowTheLastOne() {
        type(0, 6, 10);
        for (int i = 0; i < 3; ++i) {
            speed.moveTo(0);
            speed.write(0);
            shows(20);
        }
        type(20, 26, 20);
        shows(40);
        type(27, 28, 0);
        shows(20);
    }

    @Test
    public void itStaysWhenAMessageIsSentAndTheKeyboardCloses() {
        type(0, 6, 10);
        speed.moveTo(0);
        speed.close();
        shows(20);
        type(500, 506, 20);
        shows(40);
    }

    @Test
    public void theTimeWithoutAKeyboardDoesNotCount() {
        type(0, 3, 5);
        speed.close();
        type(1000, 1003, 10);
        shows(20);
    }

    @Test
    public void whatWasThereBeforeOrIsPastedWasNotTyped() {
        type(0, 6, 10);
        speed.moveTo(100);
        shows(20);
        type(10, 16, 120);
        shows(40);
        speed.paste(500);
        speed.write(620);
        shows(40);
    }

    @Test
    public void aLineGoesOnWhenTheBreakAfterItIsDeleted() {
        type(0, 3, 10);
        speed.moveTo(0);
        speed.touch(4);
        speed.join(10);
        shows(40);
        type(5, 6, 20);
        shows(40);
    }
}
