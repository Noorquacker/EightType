package com.nqind.noortype;

import static com.nqind.noortype.engine.SwipeKeyboard.Shift.LOCK;
import static com.nqind.noortype.engine.SwipeKeyboard.Shift.NEXT;
import static com.nqind.noortype.engine.SwipeKeyboard.Shift.NONE;
import static org.junit.Assert.assertEquals;

import com.nqind.noortype.engine.SwipeKeyboard.Shift;
import org.junit.Test;

public final class ShiftTapsTest {
    private final ShiftTaps taps = new ShiftTaps();

    @Test
    public void slowTapsNeverLock() {
        assertEquals(NEXT, taps.tap(NONE, 1));
        assertEquals(NONE, taps.tap(NEXT, 1.3));
        assertEquals(NEXT, taps.tap(NONE, 3));
    }

    @Test
    public void twoQuickTapsLockWhateverItWas() {
        for (Shift before : Shift.values()) {
            ShiftTaps taps = new ShiftTaps();
            assertEquals(LOCK, taps.tap(taps.tap(before, 1), 1.2));
        }
    }

    @Test
    public void oneTapEndsTheLock() {
        assertEquals(NONE, taps.tap(LOCK, 1));
        Shift locked = taps.tap(NONE, 1.2);
        assertEquals(LOCK, locked);
        assertEquals(NONE, taps.tap(locked, 1.4));  // a third quick one
    }

    @Test
    public void aLetterInBetweenMakesThemTwoSingleTaps() {
        assertEquals(NEXT, taps.tap(NONE, 1));
        taps.interrupt();
        assertEquals(NEXT, taps.tap(NONE, 1.2));
    }
}
