package com.nqind.noortype;

import com.nqind.noortype.engine.SwipeKeyboard.Shift;

/** What shift becomes when it is tapped: on and off in turn, and twice in a row always is for capitals only. */
final class ShiftTaps {
    private static final double TWICE = 0.25;  // seconds

    private double last = Double.NEGATIVE_INFINITY;

    /** @param now what can be seen on the key */
    Shift tap(Shift now, double time) {
        boolean twice = time - last < TWICE;
        last = twice ? Double.NEGATIVE_INFINITY : time;
        return twice ? Shift.LOCK : now == Shift.NONE ? Shift.NEXT : Shift.NONE;
    }

    /** Another key was pressed. */
    void interrupt() {
        last = Double.NEGATIVE_INFINITY;
    }
}
