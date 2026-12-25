package com.nqind.eighttype;

import android.view.MotionEvent;
import android.view.View;

/** Makes a button act when it is pressed, and again and again while it is held. */
final class Repeating {
    private static final int FIRST = 400, NEXT = 55;  // milliseconds

    private Repeating() {}

    static void set(View view, Runnable action) {
        Runnable again = new Runnable() {
            @Override
            public void run() {
                action.run();
                view.postDelayed(this, NEXT);
            }
        };
        view.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                action.run();
                v.postDelayed(again, FIRST);
            } else if (event.getActionMasked() == MotionEvent.ACTION_UP || event.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                v.removeCallbacks(again);
            }
            return true;
        });
    }
}
