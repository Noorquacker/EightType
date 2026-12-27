package com.nqind.noortype;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.graphics.Rect;
import android.view.View;
import android.view.animation.AccelerateInterpolator;
import android.view.animation.DecelerateInterpolator;

/** Moves a panel over the keys like a window blind: down to cover them, and up again. It is never seen above them. */
final class Blind {
    private static final int DOWN = 300, UP = 200;  // ms

    private final View panel;
    private final int width, height;
    private final Rect visible = new Rect();
    private ValueAnimator moving;

    Blind(View panel, int width, int height) {
        this.panel = panel;
        this.width = width;
        this.height = height;
    }

    void down(Runnable then) {
        place(-height);
        move(0, then);
    }

    /** From where it is now. What was to follow the way down does not happen any more. */
    void up(Runnable then) {
        move(-height, then);
    }

    private void move(float to, Runnable then) {
        if (moving != null) {
            moving.removeAllListeners();
            moving.cancel();
        }
        ValueAnimator next = ValueAnimator.ofFloat(panel.getTranslationY(), to);
        moving = next;
        next.setDuration(to == 0 ? DOWN : UP);
        next.setInterpolator(to == 0 ? new DecelerateInterpolator(2) : new AccelerateInterpolator(1.5f));
        next.addUpdateListener(a -> place((float) a.getAnimatedValue()));
        next.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                then.run();
            }
        });
        // After the first layout of the panel, which takes longer than a frame
        panel.post(() -> {
            if (moving == next) next.start();
        });
    }

    private void place(float y) {
        panel.setTranslationY(y);
        visible.set(0, Math.round(-y), width, height);
        panel.setClipBounds(y == 0 ? null : visible);
    }
}
