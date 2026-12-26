package com.nqind.eighttype;

import com.nqind.eighttype.engine.SwipeKeyboard;
import java.util.ArrayList;
import java.util.List;

/** What the fingers did for the word that is pecked, in case that one of them slides after all. Then the engine gets to know it. */
final class Pecks {
    private static final class Stroke {
        final int pointer;
        final List<double[]> points = new ArrayList<>();  // x, y, time
        boolean lifted;

        Stroke(int pointer) {
            this.pointer = pointer;
        }
    }

    private final List<Stroke> strokes = new ArrayList<>();

    void down(int pointer, float x, float y, double time) {
        cancel(pointer);
        Stroke s = new Stroke(pointer);
        s.points.add(new double[] {x, y, time});
        strokes.add(s);
    }

    /** @return how far the finger is from where it began */
    double move(int pointer, float x, float y, double time) {
        Stroke s = touching(pointer);
        if (s == null) return 0;
        s.points.add(new double[] {x, y, time});
        return Math.hypot(x - s.points.get(0)[0], y - s.points.get(0)[1]);
    }

    void up(int pointer, float x, float y, double time) {
        if (touching(pointer) == null) return;
        move(pointer, x, y, time);
        touching(pointer).lifted = true;
    }

    void cancel(int pointer) {
        strokes.remove(touching(pointer));
    }

    /** The last letter is deleted. */
    void undo() {
        for (int i = strokes.size() - 1; i >= 0; --i) {
            if (!strokes.get(i).lifted) continue;
            strokes.remove(i);
            return;
        }
    }

    /** The word is done. Fingers that are still down belong to the next one. */
    void next() {
        strokes.removeIf(s -> s.lifted);
    }

    void clear() {
        strokes.clear();
    }

    /** Letters that are done */
    int count() {
        int count = 0;
        for (Stroke s : strokes) if (s.lifted) ++count;
        return count;
    }

    /** Whether this finger would begin another word in slide mode. */
    boolean startsNewWord(SwipeKeyboard keyboard, int pointer) {
        double[] start = touching(pointer).points.get(0);
        return keyboard.startsNewWord((float) start[0], (float) start[1], start[2]);
    }

    /** The engine forgets the fingers that are down. */
    void takeAway(SwipeKeyboard keyboard) {
        for (Stroke s : strokes) if (!s.lifted) keyboard.cancel(s.pointer);
    }

    /** @param lifted the ones that are done, or those of the fingers that are down */
    void tell(SwipeKeyboard keyboard, boolean lifted) {
        for (Stroke s : strokes) {
            if (s.lifted != lifted) continue;
            int last = s.points.size() - 1;
            for (int i = 0; i <= last; ++i) {
                double[] p = s.points.get(i);
                if (i == 0) keyboard.down(s.pointer, (float) p[0], (float) p[1], p[2]);
                else if (i < last || !lifted) keyboard.move(s.pointer, (float) p[0], (float) p[1], p[2]);
                else keyboard.up(s.pointer, (float) p[0], (float) p[1], p[2]);
            }
        }
    }

    private Stroke touching(int pointer) {
        for (Stroke s : strokes) if (s.pointer == pointer && !s.lifted) return s;
        return null;
    }
}
