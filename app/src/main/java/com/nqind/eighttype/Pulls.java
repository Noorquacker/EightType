package com.nqind.eighttype;

/**
 * What the fingers do to the keys around them: two of them pull the keys toward them, or push them away, and drag them along a bit.
 * It comes and goes smoothly. All lengths are in units, 54 of which are the usual height of a key.
 */
final class Pulls {
    /** One place where a finger is, or was a moment ago. */
    private static final class Pull {
        int pointer = -1;
        float x, y, activity;
        private float slowX, slowY;  // follow the finger
        private float firstX, firstY, dragX, dragY;  // how it moves, smoothed twice

        void update(float frames) {
            boolean down = pointer >= 0;
            activity += ((down ? 1 : 0) - activity) * (1 - (float) Math.pow(down ? 0.14 : 0.8, frames));
            float keep = (float) Math.pow(down ? 0.5 : 0.6, frames);
            slowX = x + (slowX - x) * keep;
            slowY = y + (slowY - y) * keep;
            float aheadX = down ? x - slowX : 0, aheadY = down ? y - slowY : 0;
            firstX = aheadX + (firstX - aheadX) * keep;
            firstY = aheadY + (firstY - aheadY) * keep;
            dragX = firstX + (dragX - firstX) * keep;
            dragY = firstY + (dragY - firstY) * keep;
        }
    }

    private static final float WIDEST = 50, REACH = 160, SINK = 27;
    /** near ^ 1.7, as that is needed for every point of every key on every frame */
    private static final float[] STRENGTH = new float[257];

    static {
        for (int i = 0; i < STRENGTH.length; ++i) STRENGTH[i] = (float) Math.pow(i / 256f, 1.7);
    }

    private final Pull[] pulls = {new Pull(), new Pull()};
    /** The results of at() */
    float x, y;

    /** A third finger takes the place of the weaker one. */
    void down(int pointer, float x, float y) {
        Pull p = pulls[0].pointer < 0 && (pulls[1].pointer >= 0 || pulls[0].activity <= pulls[1].activity) || pulls[1].pointer >= 0 ? pulls[0] : pulls[1];
        p.pointer = pointer;
        p.x = p.slowX = x;
        p.y = p.slowY = y;
        p.firstX = p.firstY = p.dragX = p.dragY = 0;
    }

    void move(int pointer, float x, float y) {
        for (Pull p : pulls) {
            if (p.pointer != pointer) continue;
            p.x = x;
            p.y = y;
        }
    }

    void up(int pointer) {
        for (Pull p : pulls) if (p.pointer == pointer) p.pointer = -1;
    }

    void update(float elapsed) {
        for (Pull p : pulls) p.update(elapsed * 60);
    }

    boolean active() {
        return activity(0) > 0 || activity(1) > 0;
    }

    /** 0 when it cannot be seen any more */
    float activity(int i) {
        return pulls[i].activity < 0.01f ? 0 : pulls[i].activity;
    }

    float x(int i) {
        return pulls[i].x;
    }

    float y(int i) {
        return pulls[i].y;
    }

    /** How far something at this place is moved. @param level how much; below 0 it is pushed away */
    void at(float atX, float atY, float level) {
        x = y = 0;
        for (int i = 0; i < 2; ++i) {
            float activity = activity(i);
            if (activity == 0) continue;
            Pull p = pulls[i];
            float dx = atX - p.x, dy = atY - p.y, distance = (float) Math.sqrt(dx * dx + dy * dy);
            float near = 1 - Math.abs(distance - WIDEST) / REACH;
            if (near <= 0.01f) continue;
            float strength = STRENGTH[(int) (near * 256)] * level * activity, toward = distance > 0.01f ? 2 / distance : 0;
            x += strength * (0.1f * p.dragX - toward * dx);
            y += strength * (0.1f * p.dragY - toward * dy);
        }
    }

    /** How deep a key sinks whose center is here. */
    float sink(float centerX, float centerY, float keyWidth) {
        float deep = 0;
        for (int i = 0; i < 2; ++i) {
            float activity = activity(i);
            if (activity == 0) continue;
            float distance = (float) Math.hypot(centerX - pulls[i].x, centerY - pulls[i].y);
            deep += SINK * activity * (float) Math.pow(Math.max(1 - Math.abs(distance - 10) / keyWidth, 0.01), 1.3);
        }
        return deep;
    }
}
