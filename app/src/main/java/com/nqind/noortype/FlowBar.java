package com.nqind.noortype;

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
 * The text as it is typed, as in Nintype: it flows to the left, each word with the two next best ones above and below. Swiped up or
 * down, a word trades places with the one that is there. While fingers swipe, a dot for each letter pushes the text along.
 *
 * As in Nintype 2, it can also be in the space bar. Then touches are for the keys, which call flick().
 */
final class FlowBar extends View {
    static final float HEIGHT = 64;  // units, all other lengths are in them, too
    private static final float HEIGHT_IN_SPACE_BAR = 74;  // smaller words, so that more of them fit

    interface Listener {
        /** Another word is chosen for one of the columns. */
        void onChoose(Column column, String text);

        /** The word itself was tapped. */
        void onTap(Column column);

        /** False if there is nothing to say about it. */
        boolean onHold(Column column);
    }

    /** A word and what else it could be. */
    static final class Column {
        enum Kind { DONE, OPEN }

        final Kind kind;
        /** Where it is in the text before the cursor; of a word that the cursor is in, that is where the cursor is. */
        final int start, end;
        final String word;
        /** What follows: spaces and punctuation */
        final String after;
        /** How often the same word comes again after it */
        final int later;
        /** The word first, then the others, the best first */
        private final List<String> all = new ArrayList<>();

        private String below = "", above = "";
        private float width, wordWidth;
        private final Ease x = new Ease();  // of its center, from the right end

        Column(Kind kind, int start, int end, String word, String after, List<String> others, int later) {
            this.kind = kind;
            this.start = start;
            this.end = end;
            this.word = word;
            this.after = after;
            this.later = later;
            all.add(word);
            for (String s : others) if (!all.contains(s)) all.add(s);
            if (all.size() > 1) below = all.get(1);
            if (all.size() > 2) above = all.get(2);
        }

        /** Words stay where they are when one of them is chosen: only that one trades places. */
        private void follow(Column old) {
            boolean up = word.equals(old.above), down = word.equals(old.below);
            String nextAbove = up ? old.word : old.above, nextBelow = down ? old.word : old.below;
            if (!up && !down && !word.equals(old.word) || !has(nextAbove) || !has(nextBelow)) return;
            above = nextAbove;
            below = nextBelow;
        }

        private boolean has(String s) {
            return s.isEmpty() || all.contains(s);
        }

        List<String> others() {
            return all.subList(1, all.size());
        }

        private boolean same(Column other) {
            return kind == other.kind && word.equals(other.word);
        }
    }

    private static final float SIZE = 20, LINE = 20, SPACE = 14, NARROWEST = 35, DOT = 8, FLOWER = 15, MARGIN = 4;
    private static final float PALE = 0.44f, MARK = 0.25f, SLACK = 40;
    private static final float FLICK = 8, MOVED = 12;  // when the finger is lifted, and before that
    private static final int HOLD = 400;  // ms
    private static final float BLINK = 0.3f, PULSE = 6;  // seconds: how long a chosen word blinks, and the cursor after a change

    private final Colors colors;
    private final Listener listener;
    private final boolean inSpaceBar;
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float unit = 1;

    private List<Column> done = new ArrayList<>();
    private Column open;
    private boolean gap;  // before the next word
    private int cursor = -1;  // letters of the last word before it, if it is in there
    private int letters;  // of the open word
    private final Ease dots = new Ease(), openWidth = new Ease(), shown = new Ease();
    private float scroll, scrolled;  // to older words; and before this touch
    private double lastFrame, changed, blinks;
    private String blinking = "";

    private Column touched;
    private float startX, startY;
    private boolean scrolling, swiped;  // what the finger does; the latter once
    private final Runnable hold = this::held;

    FlowBar(Context context, Settings settings, Colors colors, Listener listener) {
        super(context);
        inSpaceBar = settings.compact;
        this.colors = colors;
        this.listener = listener;
        text.setTypeface(settings.typeface(context));
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(colors.letters);
        fill.setColor(colors.letters);
    }

    private static double now() {
        return System.nanoTime() / 1e9;
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        unit = height / (inSpaceBar ? HEIGHT_IN_SPACE_BAR : HEIGHT);
        text.setTextSize(SIZE * unit);
        for (Column c : done) measure(c);
        if (open != null) measure(open);
        place(true);
    }

    // What it shows

    /**
     * @param done the words before the cursor, the last one last
     * @param open the word being typed, or null
     * @param gap whether the next word will get a space that is not in the text yet
     * @param cursor how many letters of the last word are before the cursor, if it is in there, otherwise -1
     */
    void show(List<Column> done, Column open, boolean gap, int cursor) {
        boolean first = this.done.isEmpty() && this.open == null;
        // Words that were there stay where they are for now, and so does the one that was open a moment ago.
        int off = offset(this.done, done);
        boolean over = open == null && this.open != null;
        float push = over ? push() - dots.value : 0;
        for (int i = 0; i < done.size(); ++i) {
            Column c = done.get(i), old = i + off < this.done.size() && i + off >= 0 ? this.done.get(i + off) : null;
            if (old == null && over && i == done.size() - 1) c.follow(this.open);
            else if (old != null) c.follow(old);
            measure(c);
            if (old != null) c.x.start(old.x, push);
            else c.x.jump(over && i == done.size() - 1 ? this.open.x.value - dots.value : 0);
        }
        if (open != null) measure(open);
        if (over) {  // the finished word itself keeps the others away now
            openWidth.jump(0);
            shown.jump(0);
        }
        this.done = done;
        this.open = open;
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
        c.width = c.word.isEmpty() ? 0 : Math.max(Math.max(c.wordWidth, NARROWEST), Math.max(text.measureText(c.below), text.measureText(c.above)) / unit);
    }

    private float widthAfter(String s) {
        int spaces = 0;
        for (int i = 0; i < s.length(); ++i) if (s.charAt(i) == ' ') ++spaces;
        return spaces * SPACE + (s.length() > spaces ? text.measureText(s.replace(" ", "")) / unit : 0);
    }

    /** Where everything has to go. @param atOnce without moving there */
    private void place(boolean atOnce) {
        if (open != null) openWidth.target = open.width + (letters > 0 ? FLOWER : 0) + (gap ? SPACE : 0);
        shown.target = open != null ? 1 : 0;
        if (shown.value == 0) openWidth.jump(openWidth.target);
        float right = 0;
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
        canvas.translate(getWidth() / unit - MARGIN + scroll, getHeight() / unit / 2);  // the right end of the line
        text.setTextSize(SIZE);
        float push = push();
        if (dots.value > 0.5f) drawDots(canvas);
        if (open != null) {
            float visible = (float) Math.pow(Math.min(Math.max(1 - dots.value / Math.max(push, 1), 0), 1), 1.8);
            drawColumn(canvas, open, -open.x.value, visible, time);
            drawLetters(canvas, -open.x.value - open.width / 2 - FLOWER / 2 + 1, visible);
        }
        for (Column c : done) {
            float x = -push - c.x.value;
            if (x + c.width < -scroll - getWidth() / unit || x - c.width > MARGIN - scroll) continue;
            // In the space bar there is more next to it, so words fade before they are cut.
            float out = inSpaceBar ? Math.max(c.width / 2 - x - getWidth() / unit + MARGIN - scroll, 0) : 0;
            drawColumn(canvas, c, x, Math.max(1 - 2 * out / Math.max(c.width, 1), 0), time);
            drawAfter(canvas, c.after, x + c.wordWidth / 2, x + c.width / 2);
        }
        Column last = done.isEmpty() ? null : done.get(done.size() - 1);
        float end = -push - (last != null ? last.x.value - last.width / 2 - widthAfter(last.after) : 0);
        if (gap) drawMark(canvas, end, 1);
        if (open == null && dots.value < 0.5f && last != null) {
            float x = cursor >= 0 ? -push - last.x.value - last.wordWidth / 2 + text.measureText(last.word.substring(0, cursor)) : end + (gap ? SPACE : 0);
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
        drawText(canvas, c.above, x, -LINE, PALE * strength);
        drawText(canvas, c.below, x, LINE, PALE * strength);
        // Like the original, a word that was just chosen blinks.
        boolean off = time - blinks < BLINK && c.word.equals(blinking) && (int) ((time - blinks) * 20) % 2 == 0;
        if (!off) drawText(canvas, c.word, x, 0, strength);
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

    private void swipe(Column c, boolean up) {
        String word = up ? c.above : c.below;
        release();
        if (word.isEmpty()) return;
        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        take(c, word);
    }

    private void take(Column c, String word) {
        blinking = word;
        blinks = now();
        listener.onChoose(c, word);
    }

    private void release() {
        removeCallbacks(hold);
        touched = null;
        scrolling = false;
        postInvalidateOnAnimation();
    }

    /** The word closest to `px` trades places with the one above or below, if there is one. */
    void flick(float px, boolean up) {
        Column c = find(px, Float.MAX_VALUE);
        if (c != null) swipe(c, up);
    }

    /** Whether there is a word right there, which is asked about then. */
    boolean hold(float px) {
        Column c = px < 0 || px > getWidth() ? null : find(px, SPACE / 2);
        return c != null && listener.onHold(c);
    }

    private Column find(float px, float slack) {
        float x = (px / unit) - (getWidth() / unit - MARGIN + scroll), least = slack;
        Column best = null;
        List<Column> all = new ArrayList<>(done);
        if (open != null) all.add(open);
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
        if (c != null && listener.onHold(c)) performHapticFeedback(HapticFeedbackConstants.LONG_PRESS);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (inSpaceBar) return false;
        float dx = (event.getX() - startX) / unit, dy = (event.getY() - startY) / unit;
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                release();
                swiped = false;
                startX = event.getX();
                startY = event.getY();
                scrolled = scroll;
                touched = find(startX, SLACK);
                if (touched != null) postDelayed(hold, HOLD);
                return true;
            case MotionEvent.ACTION_MOVE:
                if (!scrolling && !swiped && Math.hypot(dx, dy) > MOVED) {
                    removeCallbacks(hold);
                    scrolling = Math.abs(dx) >= Math.abs(dy);
                    swiped = !scrolling;
                    if (swiped && touched != null) swipe(touched, dy < 0);
                }
                if (scrolling) {
                    float length = done.isEmpty() ? 0 : done.get(0).x.target + done.get(0).width / 2 + openWidth.target;
                    scroll = Math.max(Math.min(scrolled + dx, length - getWidth() / unit + 2 * MARGIN), 0);
                    postInvalidateOnAnimation();
                }
                return true;
            case MotionEvent.ACTION_UP:
                Column c = touched;
                if (scrolling || swiped || c == null) {
                    release();
                } else if (Math.abs(dy) > FLICK && Math.abs(dy) > Math.abs(dx)) {
                    swipe(c, dy < 0);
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
        String word = y < -LINE / 2 && !c.above.isEmpty() ? c.above : y > LINE / 2 && !c.below.isEmpty() ? c.below : c.word;
        if (!word.equals(c.word)) take(c, word);
        else listener.onTap(c);
    }
}
