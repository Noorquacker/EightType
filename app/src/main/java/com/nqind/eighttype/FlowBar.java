package com.nqind.eighttype;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/**
 * The text as it is typed, as in Nintype: it flows to the left, each word with what else it could have been above and below. A word is
 * a wheel: dragged up or down it turns into the others. While fingers swipe, a dot for each letter pushes the text along.
 */
final class FlowBar extends View {
    static final int HEIGHT = 64;  // units, all other lengths are in them, too

    interface Listener {
        /** Another word is chosen for one of the columns. */
        void onChoose(Column column, String text);

        /** The word itself was tapped, or held. */
        void onAsk(Column column);
    }

    /** A word and what else it could be, or what comes next. */
    static final class Column {
        enum Kind { DONE, OPEN, NEXT }

        final Kind kind;
        /** Where it is in the text before the cursor; of a word that the cursor is in, that is where the cursor is. */
        final int start, end;
        final String word;
        /** What follows: spaces and punctuation */
        final String after;
        /** The word first, then the others, the best first */
        private final List<String> all = new ArrayList<>();

        private float width, wordWidth;
        private final Ease x = new Ease();  // of its center, from the right end

        Column(Kind kind, int start, int end, String word, String after, List<String> others) {
            this.kind = kind;
            this.start = start;
            this.end = end;
            this.word = word;
            this.after = after;
            all.add(word);
            for (String s : others) if (!all.contains(s)) all.add(s);
        }

        List<String> others() {
            return all.subList(1, all.size());
        }

        /** So many places below the word, or above it if negative. The best is below, the next one above, and so on, all around. */
        private String at(int place) {
            int n = all.size(), i = Math.floorMod(place, n);
            return all.get(i <= n / 2 ? Math.max(2 * i - 1, 0) : 2 * (n - i));
        }

        private boolean same(Column other) {
            return kind == other.kind && word.equals(other.word);
        }
    }

    /** Goes to its target smoothly, but not at once. */
    private static final class Ease {
        float value, target;
        private float middle;

        void jump(float to) {
            value = middle = target = to;
        }

        /** Goes on from where another one is. */
        void start(Ease other, float by) {
            value = other.value + by;
            middle = other.middle + by;
            target = value;
        }

        /** @param part of the way in a sixtieth of a second */
        void step(float part, float frames) {
            float left = (float) Math.pow(1 - part, frames);
            middle = target + (middle - target) * left;
            value = middle + (value - middle) * left;
            if (Math.abs(value - target) < 0.05f && Math.abs(middle - target) < 0.05f) jump(target);
        }

        boolean rests() {
            return value == target;
        }
    }

    private static final float SIZE = 20, LINE = 20, SPACE = 14, NARROWEST = 35, DOT = 8, FLOWER = 15, MARGIN = 4;
    private static final float PALE = 0.44f, MARK = 0.25f, SLACK = 40;
    private static final float FLICK = 8, MOVED = 10;  // for one place on the wheel, and until a touch is no tap any more
    private static final int HOLD = 400;  // ms
    private static final float BLINK = 0.3f, PULSE = 6;  // seconds: how long a chosen word blinks, and the cursor after a change

    private final Colors colors;
    private final Listener listener;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float unit = 1;

    private List<Column> done = new ArrayList<>();
    private Column open, next;
    private boolean gap;  // before the next word
    private int cursor = -1;  // letters of the last word before it, if it is in there
    private int letters;  // of the open word
    private final Ease dots = new Ease(), openWidth = new Ease(), shown = new Ease();
    private float scroll, scrolled;  // to older words; and before this touch
    private double lastFrame, changed, blinks;
    private String blinking = "";

    private Column touched;
    private float startX, startY, turn;  // of the wheel, in places
    private int place;
    private boolean turning, scrolling;
    private final Runnable hold = this::held;

    FlowBar(Context context, Settings settings, Colors colors, Listener listener) {
        super(context);
        this.colors = colors;
        this.listener = listener;
        text.setTypeface(settings.typeface(context));
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(colors.text);
        fill.setColor(colors.text);
    }

    private static double now() {
        return System.nanoTime() / 1e9;
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        unit = height / (float) HEIGHT;
        text.setTextSize(SIZE * unit);
        for (Column c : done) measure(c);
        if (open != null) measure(open);
        if (next != null) measure(next);
        place(true);
    }

    // What it shows

    /**
     * @param done the words before the cursor, the last one last
     * @param open the word being typed, or null
     * @param next what may come next, or null
     * @param gap whether the next word will get a space that is not in the text yet
     * @param cursor how many letters of the last word are before the cursor, if it is in there, otherwise -1
     */
    void show(List<Column> done, Column open, Column next, boolean gap, int cursor) {
        boolean first = this.done.isEmpty() && this.open == null;
        // Words that were there stay where they are for now, and so does the one that was open a moment ago.
        int off = offset(this.done, done);
        boolean over = open == null && this.open != null;
        float push = over ? push() - dots.value : 0;
        for (int i = 0; i < done.size(); ++i) {
            Column c = done.get(i), old = i + off < this.done.size() && i + off >= 0 ? this.done.get(i + off) : null;
            measure(c);
            if (old != null) c.x.start(old.x, push);
            else c.x.jump(over && i == done.size() - 1 ? this.open.x.value - dots.value : 0);
        }
        if (open != null) measure(open);
        if (next != null) measure(next);
        if (over) {  // the finished word itself keeps the others away now
            openWidth.jump(0);
            shown.jump(0);
        }
        this.done = done;
        this.open = open;
        this.next = next;
        this.gap = gap;
        this.cursor = cursor;
        scroll = 0;
        follow(over);
        changed = now();
        place(first && done.size() > 1);
    }

    /** The word that a finger is on may be another object now. @param over whether the open word was finished */
    private void follow(boolean over) {
        Column old = touched, found = null;
        if (old == null) return;
        if (old.kind == Column.Kind.OPEN) found = over && !done.isEmpty() ? done.get(done.size() - 1) : open;
        for (Column c : done) if (old.kind == Column.Kind.DONE && c.start == old.start) found = c;
        if (found == null || !found.word.equals(old.word)) release();
        else touched = found;
    }

    /** @param done of the open word, @param now under the fingers */
    void setLetters(int done, int now) {
        float target = now == 0 ? 0 : Math.min(Math.max(now * DOT, DOT), 8 * DOT);
        if (letters == done && dots.target == target) return;
        letters = done;
        dots.target = target;
        place(false);
    }

    /** By how many places the words moved in the list, as old ones fall out of it */
    private static int offset(List<Column> old, List<Column> all) {
        int best = 0, most = -1;
        for (int off = 0; off < 4; ++off) {
            int same = 0;
            for (int i = 0; i < all.size() && i + off < old.size(); ++i) if (all.get(i).same(old.get(i + off))) ++same;
            if (same > most) {
                most = same;
                best = off;
            }
        }
        return best;
    }

    /** How far the open word, or the dots, keep the others away from the right end */
    private float push() {
        return Math.max(dots.value, shown.value * openWidth.value);
    }

    private void measure(Column c) {
        c.wordWidth = text.measureText(c.word) / unit;
        c.width = c.word.isEmpty() ? 0 : Math.max(Math.max(c.wordWidth, NARROWEST), Math.max(text.measureText(c.at(1)), text.measureText(c.at(-1))) / unit);
        if (c.kind == Column.Kind.NEXT) c.width += SPACE;
    }

    private float widthAfter(String s) {
        int spaces = 0;
        for (int i = 0; i < s.length(); ++i) if (s.charAt(i) == ' ') ++spaces;
        return spaces * SPACE + (s.length() > spaces ? text.measureText(s.replace(" ", "")) / unit : 0);
    }

    /** Not while something else is being typed */
    private boolean showsNext() {
        return next != null && dots.target == 0;
    }

    /** Where everything has to go. @param atOnce without moving there */
    private void place(boolean atOnce) {
        if (open != null) openWidth.target = open.width + (letters > 0 ? FLOWER : 0) + (gap ? SPACE : 0);
        shown.target = open != null ? 1 : 0;
        if (shown.value == 0) openWidth.jump(openWidth.target);
        float right = showsNext() ? next.width : 0;
        if (next != null) next.x.jump(next.width / 2);
        if (open != null) open.x.jump(open.width / 2);
        else if (gap) right += SPACE;
        for (int i = done.size() - 1; i >= 0; --i) {
            Column c = done.get(i);
            right += widthAfter(c.after);
            c.x.target = right + c.width / 2;
            right += c.width;
            if (atOnce) c.x.jump(c.x.target);
        }
        postInvalidateOnAnimation();
    }

    // Drawing

    @Override
    protected void onDraw(Canvas canvas) {
        double time = now();
        float frames = (float) Math.min(time - lastFrame, 0.1) * 60;
        lastFrame = time;
        dots.step(0.2f, frames);
        openWidth.step(0.2f, frames);
        shown.step(0.35f, frames);
        boolean moving = !dots.rests() || !openWidth.rests() || !shown.rests() || time - blinks < BLINK;
        for (Column c : done) {
            c.x.step(0.34f, frames);
            moving |= !c.x.rests();
        }

        canvas.save();
        canvas.clipRect(0, 0, getWidth(), getHeight());
        canvas.scale(unit, unit);
        canvas.translate(getWidth() / unit - MARGIN + scroll, HEIGHT / 2f);  // the right end of the line
        text.setTextSize(SIZE);
        float push = push();
        if (dots.value > 0.5f) drawDots(canvas);
        if (open != null) {
            float visible = (float) Math.pow(Math.min(Math.max(1 - dots.value / Math.max(push, 1), 0), 1), 1.8);
            drawColumn(canvas, open, -open.x.value, visible, time);
            drawLetters(canvas, -open.x.value - open.width / 2 - FLOWER / 2 + 1, visible);
        }
        if (showsNext()) drawColumn(canvas, next, -next.x.value + SPACE / 2, PALE, time);
        for (Column c : done) {
            float x = -push - c.x.value;
            if (x + c.width < -scroll - getWidth() / unit || x - c.width > MARGIN - scroll) continue;
            drawColumn(canvas, c, x, 1, time);
            drawAfter(canvas, c.after, x + c.wordWidth / 2, x + c.width / 2);
        }
        Column last = done.isEmpty() ? null : done.get(done.size() - 1);
        float end = -push - (last != null ? last.x.value - last.width / 2 - widthAfter(last.after) : showsNext() ? next.width : 0);
        if (gap) drawMark(canvas, end, 1);
        if (open == null && dots.value < 0.5f && (last != null || next != null)) {
            float x = cursor >= 0 && last != null ? -push - last.x.value - last.wordWidth / 2 + text.measureText(last.word.substring(0, cursor)) : end + (gap ? SPACE : 0);
            boolean pulses = time - changed < PULSE;
            fill.setAlpha(Math.round(255 * (0.5f + (pulses ? 0.3f * (float) Math.cos((time - changed) * 5) : 0))));
            canvas.drawRect(x - 3, -15, x - 1, 13, fill);
            if (pulses && !moving) postInvalidateDelayed(50);
        }
        text.setTextSize(SIZE * unit);
        canvas.restore();
        if (moving) postInvalidateOnAnimation();
    }

    private void drawColumn(Canvas canvas, Column c, float x, float strength, double time) {
        if (c.word.isEmpty()) return;
        boolean held = c == touched && !scrolling;
        if (held) {
            fill.setAlpha(38);
            box.set(x - c.width / 2 - 4, -LINE * 1.45f, x + c.width / 2 + 4, LINE * 1.5f);
            canvas.drawRoundRect(box, 6, 6, fill);
        }
        float turned = held && turning ? turn : 0;
        int middle = Math.round(turned);
        for (int i = middle - 2; i <= middle + 2; ++i) {
            if (c.all.size() == 1 && i != 0 || c.all.size() == 2 && !turning && i != 0 && i != 1) continue;
            float y = (i - turned) * LINE, away = Math.abs(i - turned);
            if (away > 1.6f) continue;
            float alpha = away < 1 ? 1 - (1 - PALE) * away : PALE * (1 - (away - 1) / 0.6f);
            // Like the original, a word that was just chosen blinks.
            if (i == 0 && time - blinks < BLINK && c.word.equals(blinking) && (int) ((time - blinks) * 20) % 2 == 0) continue;
            drawText(canvas, c.at(i), x, y, alpha * strength);
        }
    }

    private void drawText(Canvas canvas, String s, float x, float y, float alpha) {
        text.setAlpha(Math.round(255 * alpha));
        canvas.drawText(s, x, y - (text.ascent() + text.descent()) / 2, text);
    }

    /** @param word where the word ends: punctuation is right behind it, everything else @param x behind the column */
    private void drawAfter(Canvas canvas, String s, float word, float x) {
        int close = s.indexOf(' ') < 0 ? s.length() : s.indexOf(' ');
        if (close > 0) {
            float width = text.measureText(s, 0, close);
            drawText(canvas, s.substring(0, close), word + width / 2, 0, 1);
            x += width;
        }
        for (int i = close, end; i < s.length(); i = end) {
            if (s.charAt(i) == ' ') {
                drawMark(canvas, x, 1);
                x += SPACE;
                end = i + 1;
                continue;
            }
            end = s.indexOf(' ', i) < 0 ? s.length() : s.indexOf(' ', i);
            float width = text.measureText(s, i, end);
            drawText(canvas, s.substring(i, end), x + width / 2, 0, 1);
            x += width;
        }
    }

    /** A space */
    private void drawMark(Canvas canvas, float x, float alpha) {
        fill.setAlpha(Math.round(255 * MARK * alpha));
        box.set(x + 0.5f, 9, x + SPACE - 0.5f, 12);
        canvas.drawRoundRect(box, 1.5f, 1.5f, fill);
    }

    /** One for each letter under the fingers. When they go, they become lines. */
    private void drawDots(Canvas canvas) {
        fill.setAlpha(255);
        float wide = dots.value >= dots.target + 0.5f && dots.target == 0 ? Math.max(dots.value / (8 * DOT), 0.15f) : 1;
        for (float at = 0; at < dots.value; at += DOT) {
            float size = 2.6f * Math.min((dots.value - at) / DOT, 1);
            canvas.save();
            canvas.translate(-at - DOT / 2, 0);
            canvas.scale(wide, Math.min(1 / wide, 4));
            canvas.drawCircle(0, 0, size, fill);
            canvas.restore();
        }
    }

    /** How many letters the open word has so far, as a flower of dots next to it. */
    private void drawLetters(Canvas canvas, float x, float alpha) {
        fill.setAlpha(Math.round(255 * 0.8f * alpha));
        for (int i = 0; i < Math.min(letters, 7); ++i) {
            double angle = i * Math.PI / 3;
            float far = i == 0 ? 0 : 4.8f;
            canvas.drawCircle(x + far * (float) Math.cos(angle), far * (float) Math.sin(angle), 1.9f, fill);
        }
    }

    // Touches

    /** The word that is open or was typed last, for a finger that slides elsewhere. False if there is nothing to choose. */
    boolean startTurning() {
        Column c = open != null ? open : done.isEmpty() ? null : done.get(done.size() - 1);
        if (c == null || c.all.size() < 2) return false;
        release();
        touched = c;
        turning = true;
        postInvalidateOnAnimation();
        return true;
    }

    /** @param by places on the wheel, since the start; above 0 for what is below the word */
    void turn(float by) {
        if (!turning) return;
        turn = by;
        if (Math.round(turn) != place) {
            place = Math.round(turn);
            performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        }
        postInvalidateOnAnimation();
    }

    /** The finger is gone. @param choose whether it chose something */
    void endTurning(boolean choose) {
        Column c = touched;
        String word = choose && turning && c != null ? c.at(place) : "";
        release();
        if (!word.isEmpty() && !word.equals(c.word)) take(c, word);
    }

    private void take(Column c, String word) {
        blinking = word;
        blinks = now();
        listener.onChoose(c, word);
    }

    private void release() {
        removeCallbacks(hold);
        touched = null;
        turning = scrolling = false;
        turn = place = 0;
        postInvalidateOnAnimation();
    }

    private Column find(float px) {
        float x = (px / unit) - (getWidth() / unit - MARGIN + scroll), least = SLACK;
        Column best = null;
        List<Column> all = new ArrayList<>(done);
        if (open != null) all.add(open);
        if (showsNext()) all.add(next);
        float push = push();
        for (Column c : all) {
            float center = c.kind == Column.Kind.DONE ? -push - c.x.value : -c.x.value, away = Math.abs(x - center) - c.width / 2;
            if (away >= least || c.word.isEmpty()) continue;
            least = away;
            best = c;
        }
        return best;
    }

    private void held() {
        Column c = touched;
        release();
        if (c == null || c.kind == Column.Kind.NEXT) return;
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
        listener.onAsk(c);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        float dx = (event.getX() - startX) / unit, dy = (event.getY() - startY) / unit;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                release();
                startX = event.getX();
                startY = event.getY();
                scrolled = scroll;
                touched = find(startX);
                if (touched != null) postDelayed(hold, HOLD);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!turning && !scrolling && Math.hypot(dx, dy) > MOVED) {
                    removeCallbacks(hold);
                    turning = touched != null && touched.all.size() > 1 && Math.abs(dy) > Math.abs(dx);
                    scrolling = !turning;
                }
                if (turning) turn(-dy / LINE);
                if (scrolling) {
                    float length = done.isEmpty() ? 0 : done.get(0).x.target + done.get(0).width / 2 + openWidth.target;
                    scroll = Math.max(Math.min(scrolled + dx, length - getWidth() / unit + 2 * MARGIN), 0);
                    postInvalidateOnAnimation();
                }
                return true;
            case MotionEvent.ACTION_UP:
                Column c = touched;
                if (turning) {
                    if (place == 0 && Math.abs(dy) > FLICK) place = dy < 0 ? 1 : -1;
                    endTurning(true);
                } else if (scrolling || c == null) {
                    release();
                } else {
                    tap(c, (event.getY() / unit) - HEIGHT / 2f);
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                release();
                return true;
            default:
                return false;
        }
    }

    /** @param y from the middle */
    private void tap(Column c, float y) {
        release();
        int row = Math.abs(y) < LINE / 2 || c.all.size() < (y < 0 ? 3 : 2) ? 0 : y < 0 ? -1 : 1;
        if (row != 0 || c.kind == Column.Kind.NEXT) take(c, c.at(row));
        else listener.onAsk(c);
    }
}
