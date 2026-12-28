package com.nqind.noortype;

import com.nqind.noortype.engine.SwipeKeyboard;
import java.util.ArrayList;
import java.util.List;

/**
 * What the fingers did for the word that is being typed. In peck mode the engine only gets to know it if one of them slides after all;
 * see also Misreadings.
 */
final class Strokes {
    private static final class Stroke {
        final int pointer;
        final List<double[]> points = new ArrayList<>();  // x, y, time
        boolean lifted;

        Stroke(int pointer) {
            this.pointer = pointer;
        }

        double end() {
            return points.get(points.size() - 1)[2];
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

    /** Whether the finger went straight up or down so far. @param aside how far it may be from the line, in pixels */
    boolean goesStraight(int pointer, boolean up, float aside) {
        Stroke s = touching(pointer);
        if (s == null) return false;
        int way = up ? -1 : 1;
        double[] from = s.points.get(0), to = s.points.get(s.points.size() - 1);
        double dx = to[0] - from[0], far = way * (to[1] - from[1]);
        if (far <= 0 || Math.abs(dx) > far * 0.6) return false;
        for (double[] p : s.points) {
            double gone = way * (p[1] - from[1]), along = Math.min(Math.max(gone / far, 0), 1);
            if (Math.abs(p[0] - from[0] - dx * along) > aside || gone < -aside || gone > far + aside) return false;
        }
        return true;
    }

    float[] start(int pointer) {
        double[] p = touching(pointer).points.get(0);
        return new float[] {(float) p[0], (float) p[1]};
    }

    float[] end(int pointer) {
        List<double[]> points = touching(pointer).points;
        double[] p = points.get(points.size() - 1);
        return new float[] {(float) p[0], (float) p[1]};
    }

    /** The fingers that are down */
    int[] touching() {
        return strokes.stream().filter(s -> !s.lifted).mapToInt(s -> s.pointer).toArray();
    }

    boolean isTouching(int pointer) {
        return touching(pointer) != null;
    }

    /** As if all fingers were lifted now, where they are. */
    void liftAll(SwipeKeyboard keyboard, double time) {
        for (Stroke s : strokes) {
            if (s.lifted) continue;
            double[] last = s.points.get(s.points.size() - 1);
            keyboard.up(s.pointer, (float) last[0], (float) last[1], time);
            s.lifted = true;
        }
    }

    void cancel(int pointer) {
        strokes.remove(touching(pointer));
    }

    /** Like the engine's undo(): the last stroke that was lifted, with those that overlap. */
    void undo() {
        double start = Double.MAX_VALUE;
        for (Stroke last; (last = lastLifted()) != null && last.end() > start || start == Double.MAX_VALUE && last != null;) {
            start = Math.min(start, last.points.get(0)[2]);
            strokes.remove(last);
        }
    }

    private Stroke lastLifted() {
        Stroke last = null;
        for (Stroke s : strokes) if (s.lifted && (last == null || s.end() > last.end())) last = s;
        return last;
    }

    /** In peck mode, the last letter is deleted. */
    void undoLetter() {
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

    /** The last stroke turned out to belong to the next word: takes it away, to be put back when this one is done. */
    Object takeLast() {
        Stroke last = lastLifted();
        strokes.remove(last);
        return last;
    }

    void putBack(Object stroke) {
        strokes.add((Stroke) stroke);
    }

    /** The same for several: the last ones that were lifted. */
    List<Object> takeLast(int count) {
        List<Object> last = new ArrayList<>();
        while (last.size() < count) last.add(0, takeLast());
        return last;
    }

    /** Those that were lifted, each after a tab: the finger, and x, y and milliseconds of each point. */
    @Override
    public String toString() {
        StringBuilder out = new StringBuilder();
        double start = Double.MAX_VALUE;
        for (Stroke s : strokes) if (s.lifted) start = Math.min(start, s.points.get(0)[2]);
        for (Stroke s : strokes) {
            if (!s.lifted) continue;
            out.append('\t').append(s.pointer);
            for (double[] p : s.points) {
                out.append(' ').append(Math.round(p[0] * 10) / 10.0).append(',').append(Math.round(p[1] * 10) / 10.0).append(',').append(Math.round((p[2] - start) * 10000) / 10.0);
            }
        }
        return out.toString();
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
