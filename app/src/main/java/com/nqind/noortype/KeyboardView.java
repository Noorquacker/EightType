package com.nqind.noortype;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.RectF;
import android.util.SparseArray;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import com.nqind.noortype.KeyBox.Kind;
import com.nqind.noortype.engine.SwipeKeyboard.Shift;
import java.util.ArrayList;
import java.util.List;

/** The keys: where they are, what is done with them, which goes to the listener, and everything that moves on them. */
final class KeyboardView extends View implements Choreographer.FrameCallback {
    enum Action { DOWN, MOVE, UP, CANCEL }

    /** Times in seconds, on the clock of {@code System.currentTimeMillis()}. */
    interface Listener {
        /** @param keyWidth of a letter */
        void onLayout(int[] letters, float[] bounds, float width, float keyWidth);

        void onLetters(Action action, int pointer, float x, float y, double time);

        /** A digit or symbol, which may be held for others. */
        void onSymbol(Action action, int pointer, String text, float x, float y, double time);

        void onBackspace(Action action, int pointer, float x, float y, float keyWidth);

        /** The space bar is dragged. */
        void onCursor(Action action, float x, float y, float keyWidth, float keyHeight);

        /** On the space bar, if the words are there. False if this field has none, so that the cursor may move. */
        boolean onFlick(float x, boolean up);

        /** The same place is held. False if there is no word, so that the menu comes. */
        boolean onHoldWord(float x);

        /** Shift was flicked down, or enter up, for this mark. False if that means nothing in this field. */
        boolean onMark(String mark);

        /** The same while the finger is still down. True if there is a menu now, and the finger only is for that, see onChoice(). */
        boolean onFlickedKey(int pointer, float keyX, float keyY, boolean down, String mark, float x, float y, double time);

        void onChoice(Action action, int pointer, float x, float y, double time);

        /** Enter is held or flicked down, or the space bar is held where no word is, while the words are there. */
        void onMenu();

        /** The newest first */
        List<String> recentEmoji();

        /** One of these was chosen. */
        void onQuickEmoji(String emoji, double time);

        void onKey(Kind key, String text, double time);

        void onFrame(double time, float elapsed);
    }

    private static final String[] LETTERS = {"qwertyuiop", "asdfghjkl'", "zxcvbnm"};
    private static final float APOSTROPHE = 33 / 54f;  // its width, of a letter's; the engine expects that much
    private static final String DIGITS = "1234567890", MARKS = ".,?!'";
    // As in Nintype
    private static final String[] SYMBOLS = {DIGITS, "-/:;()$&@\""}, MORE = {"[]{}#%^*+=", "_\\|~<>£€¥•"}, NUMBERS = {"()123= ", "%/456-+", ".789", "*0#"};
    private static final double FLASH = 0.2;
    private static final float HOLD_MENU = 1.5f;  // times longer than letters: thumbs may rest there
    private static final float SLOWEST = 10;  // that is shown as a speed
    private static final float TICK = 20, SLIDE = 16, FLICK = 12;  // units; see KeyPainter. The last ones are where a tap ends, and when it is lifted.

    enum Page { LETTERS, SYMBOLS, MORE, NUMBERS }

    /** What a finger does belongs to the key it went down on. */
    private static final class Finger {
        final KeyBox key;
        final float startX, startY;
        float x, y, untilTick;
        boolean dragged, done;  // the latter: whatever else it does means nothing
        boolean chooses;  // in a menu
        boolean fixed;  // from now on its way is as straight as on the screen, by this much elsewhere
        float offsetX, offsetY;

        Finger(KeyBox key, float x, float y) {
            this.key = key;
            startX = this.x = x;
            startY = this.y = y;
        }
    }

    private final Listener listener;
    private final double clock = System.currentTimeMillis() / 1000.0 - System.nanoTime() / 1e9;
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private List<KeyBox> keys = new ArrayList<>();
    private Page page = Page.LETTERS;
    private String enterLabel = "";
    private int enterIcon = R.drawable.enter;
    private final Settings settings;
    private Colors colors;
    private final Feedback feedback;
    private float rowHeight;
    private float gapPart;  // of the width, in the middle of a split keyboard
    private float key;  // the width of a letter
    private int thumb;  // see Shape
    private Arc arc;  // or null
    private float choicesX, choicesY;  // how far they are from where the engine has them
    private Shift shift = Shift.NONE;
    private boolean pecking;
    private double lastFrame;
    private boolean running, resting;  // whether frames come, and whether they are only needed for what still moves
    private String[] choices;  // of a long press
    private float[] choiceBounds;
    private int chosen;
    private QuickEmoji quick;  // while the next one is down
    private Finger quickFinger;
    private double flashed = -1;
    private final Ease speed = new Ease();  // see Speed
    private double seconds;

    private final Pulls pulls = new Pulls();
    private Rainbow rainbow;  // or null
    private KeyPainter painter;
    private FingerPainter traces;
    private WordCurve curve;

    KeyboardView(Context context, Listener listener, Settings settings, Colors colors, Feedback feedback) {
        super(context);
        this.settings = settings;
        this.colors = colors;
        this.feedback = feedback;
        this.listener = listener;
    }

    /** @param gapPart what a gap in the middle takes of the width, from 0 to 1 @param thumb for an arc around it: -1 at the left, 1 at the right, or 0 */
    void setSize(float rowHeight, float gapPart, int thumb) {
        if (this.rowHeight == rowHeight && this.gapPart == gapPart && this.thumb == thumb) return;
        boolean moved = this.gapPart != gapPart || this.thumb != thumb;
        this.rowHeight = rowHeight;
        this.gapPart = gapPart;
        this.thumb = thumb;
        requestLayout();
        if (moved) arrange();
    }

    void setColors(Colors colors) {
        this.colors = colors;
        painter = null;
        arrange();
    }

    /** A word as if it had been swiped. */
    void demonstrate(String word) {
        if (curve == null) return;
        double before = clock + System.nanoTime() / 1e9 - 10;  // so nothing moves
        curve.show("", before);
        curve.swipe(word);
        curve.show(word, before);
        start();
    }

    private float rows() {
        return settings.numberRow ? 5 : 4;
    }

    /** What the enter key does in this field. @param icon 0 for the label instead */
    void setEnter(int icon, CharSequence label) {
        enterIcon = icon;
        enterLabel = label == null ? "" : label.toString();
        arrange();
    }

    void setShift(Shift shift) {
        if (this.shift == shift) return;
        this.shift = shift;
        if (painter != null) painter.setShift(shift);
        invalidate();
    }

    /** Or in slide mode */
    void setPecking(boolean pecking) {
        this.pecking = pecking;
        if (painter != null) painter.setPecking(pecking);
        invalidate();
    }

    /** The letter that a finger went down on. */
    char letterOf(int pointer) {
        return fingers.get(pointer).key.text.charAt(0);
    }

    /** What a long press offers. The bounds are left, top, right and bottom of each. */
    void showChoices(int pointer, String[] choices, float[] bounds) {
        this.choices = choices;
        choiceBounds = bounds;
        choicesX = choicesY = 0;
        Finger finger = fingers.get(pointer);
        if (arc != null && finger != null) {
            // They are not bent, so the finger must not be either.
            straighten(finger, finger.x, finger.y);
            finger.fixed = true;
            finger.offsetX = straightX - finger.x;
            finger.offsetY = straightY - finger.y;
            float least = Float.MAX_VALUE, most = 0;
            for (int i = 0; i < bounds.length; i += 4) {
                least = Math.min(least, bounds[i]);
                most = Math.max(most, bounds[i + 2]);
            }
            KeyBox b = finger.key;
            choicesX = Math.max(Math.min(b.x - b.bounds.centerX(), getWidth() - most), -least);
            choicesY = b.y - b.bounds.centerY();
        }
        feedback.hold(this);
        invalidate();
    }

    void hideChoices() {
        choices = null;
        invalidate();
    }

    /** Shows that the word ends here. */
    void flashSpace(double time) {
        flashed = time;
        invalidate();
    }

    /** The word that the strokes stand for so far, or "" when it is done. */
    void showWord(String word) {
        if (curve == null) return;
        curve.show(word, clock + System.nanoTime() / 1e9);
        start();
    }

    /** The word is done, but the last strokes belong to the next one. */
    void nextWord(int strokes) {
        if (curve != null) curve.next(strokes, clock + System.nanoTime() / 1e9);
    }

    /** For the space bar. */
    void showSpeed(float wordsPerMinute, double seconds) {
        speed.target = wordsPerMinute;
        this.seconds = seconds;
        start();
    }

    /** There is no word for them. */
    void forgetStrokes() {
        if (curve != null) curve.forgetStrokes();
    }

    void choose(int index) {
        if (chosen == index) return;
        chosen = index;
        invalidate();
    }

    void show(Page page) {
        if (this.page == page) return;
        this.page = page;
        arrange();
    }

    Page page() {
        return page;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.round(rows() * rowHeight));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        arrange();
    }

    private void arrange() {
        if (getWidth() == 0) return;
        keys = new ArrayList<>();
        boolean digits = settings.numberRow && page == Page.LETTERS;  // the other pages have their own
        // Everything is placed without the gap first. The number pad has no halves.
        float gap = page == Page.NUMBERS ? 0 : getWidth() * gapPart, wide = getWidth() - gap, row = getHeight() / (digits ? 5f : 4f), top = digits ? row : 0;
        key = wide / 10;
        arc = thumb == 0 || page == Page.NUMBERS ? null : new Arc(thumb < 0, wide, top, row, settings.bend);
        if (digits) addRow(DIGITS, 0, 0, key, row);
        if (page == Page.NUMBERS) {
            arrangeNumbers(key, top, row);
        } else {
            float side = 1.5f * key, bottom = top + 3 * row;
            if (page == Page.LETTERS) {
                arrangeLetters(key, top, row);
                add(Kind.SHIFT, "", 0, top + 2 * row, side, row);
                add(Kind.SYMBOLS, "123", 0, bottom, side, row);
                if (settings.compact) {
                    add(Kind.PECK, "", side, bottom, key, row);
                    add(Kind.SPACE, "", side + key, bottom, (settings.period ? 5 : 6) * key, row);
                    if (settings.period) add(Kind.TEXT, ".", side + 6 * key, bottom, key, row);
                } else if (arc != null) {
                    add(Kind.EMOJI, "", side, bottom, key, row);
                    add(Kind.SPACE, "", side + key, bottom, 5 * key, row);
                    add(Kind.TEXT, ".", side + 6 * key, bottom, key, row);
                } else {
                    add(Kind.EMOJI, "", side, bottom, key, row);
                    add(Kind.TEXT, ",", side + key, bottom, key, row);
                    add(Kind.SPACE, "", side + 2 * key, bottom, 4 * key, row);
                    add(Kind.TEXT, ".", side + 6 * key, bottom, key, row);
                }
            } else {
                String[] rows = page == Page.MORE ? MORE : SYMBOLS;
                addRow(rows[0], 0, top, key, row);
                addRow(rows[1], 0, top + row, key, row);
                addRow(MARKS, side, top + 2 * row, 7 * key / MARKS.length(), row);
                add(Kind.MORE, page == Page.MORE ? "123" : "#+=", 0, top + 2 * row, side, row);
                add(Kind.SYMBOLS, "abc", 0, bottom, side, row);
                add(Kind.NUMBERS, "", side, bottom, key, row);
                add(Kind.SPACE, "", side + key, bottom, 6 * key, row);
            }
            add(Kind.BACKSPACE, "", wide - side, top + 2 * row, side, row);
            add(Kind.ENTER, enterLabel, wide - side, bottom, side, row);
        }
        if (gap > 0) for (KeyBox b : keys) moveApart(b, top + 2 * row, gap);
        // It is in the middle, so either thumb may want it.
        if (page == Page.LETTERS && gap > 1.1f * key) keys.add(new KeyBox(Kind.TEXT, "b", true, new RectF(5.5f * key + gap, top + 2 * row, 6.5f * key + gap, top + 3 * row)));
        if (arc != null) for (KeyBox b : keys) if (b.bounds.top > bottomOfLetters(top, row)) b.place = place(b, row);
        for (KeyBox b : keys) b.setMiddle(arc);
        float unit = Math.min(key / 54, row / 92);  // the latter for wide screens, where rows are low
        if (painter == null || painter.unit != unit) {
            rainbow = colors.rainbow ? new Rainbow(unit) : null;
            painter = new KeyPainter(getContext(), settings, colors, unit, rainbow);
            painter.setShift(shift);
            painter.setPecking(pecking);
            traces = new FingerPainter(settings, colors, painter, rainbow);
            curve = new WordCurve(settings, colors, painter.unit, rainbow);
        }
        painter.set(keys, getWidth(), getHeight(), key, row, arc, enterIcon);
        curve.set(keys);
        invalidate();

        int[] letters = new int[keys.size()];
        float[] bounds = new float[4 * letters.length];
        for (int i = 0; i < letters.length; ++i) {
            KeyBox b = keys.get(i);
            // The layout of symbols is told as if they were letters, so that long presses find them. Digits above letters are not.
            boolean typed = b.isLetter() || page != Page.LETTERS && b.kind == Kind.TEXT && b.bounds.bottom <= getHeight() - row / 2;
            letters[i] = typed ? b.text.charAt(0) : b.kind == Kind.SPACE ? ' ' : 0;
            bounds[4 * i] = b.bounds.left;
            bounds[4 * i + 1] = b.bounds.top;
            bounds[4 * i + 2] = b.bounds.right;
            bounds[4 * i + 3] = b.bounds.bottom;
        }
        listener.onLayout(letters, bounds, getWidth(), key);
    }

    private static float bottomOfLetters(float top, float row) {
        return top + 2.5f * row;
    }

    /** The lowest row is not bent: near the thumb it stays, and what is far away is in the corner, one above the other. */
    private RectF place(KeyBox b, float row) {
        float bottom = getHeight(), wide = 10 * key, near = 2.5f * key;
        boolean atLeft = b.bounds.centerX() < near;
        if (b.kind == Kind.SPACE) {
            // As far as there is some height
            arc.bend(thumb > 0 ? near : wide - near, bottom - 1.5f * row);
            return new RectF(thumb > 0 ? arc.x : b.bounds.left, bottom - 0.6f * row, thumb > 0 ? b.bounds.right : arc.x, bottom);
        }
        if (atLeft == thumb < 0) return new RectF(b.bounds);
        boolean corner = b.bounds.width() > 1.2f * key;
        float width = b.bounds.width() * (corner || atLeft ? 1 : 0.8f), left = atLeft ? 0 : wide - width;
        return new RectF(left, bottom - (corner ? 1 : 1.9f) * row, left + width, bottom - (corner ? 0 : row));
    }

    /** The right half goes to the right, and the space bar gets longer. @param lowest where the last row of letters begins */
    private void moveApart(KeyBox b, float lowest, float gap) {
        boolean inLowest = page == Page.LETTERS && Math.abs(b.bounds.top - lowest) < 1;
        if (b.kind == Kind.SPACE) b.bounds.right += gap;
        else if (b.bounds.centerX() > (inLowest ? 6.5f : 5.3f) * key) b.bounds.offset(gap, 0);  // G and B are for the left thumb
    }

    private void arrangeLetters(float key, float top, float row) {
        for (int r = 0; r < 3; ++r) {
            float x = (10 - LETTERS[r].length()) * key / 2;
            if (LETTERS[r].endsWith("'")) x = (10 - LETTERS[r].length() + 1 - APOSTROPHE) * key;
            for (int i = 0; i < LETTERS[r].length(); ++i, x += key) {
                KeyBox b = new KeyBox(Kind.TEXT, LETTERS[r].substring(i, i + 1), true, new RectF(x, top + r * row, Math.min(x + key, 10 * key), top + (r + 1) * row));
                if (r == 0 && settings.hints && !settings.numberRow) b.hint = DIGITS.substring(i, i + 1);
                keys.add(b);
            }
        }
    }

    private void arrangeNumbers(float key, float top, float row) {
        for (int r = 0; r < 4; ++r) {
            boolean narrow = r < 2;  // the keys on both sides
            if (narrow) {
                addRow(NUMBERS[r].substring(0, 2), 0, top + r * row, key, row);
                addRow(NUMBERS[r].substring(5), 8 * key, top + r * row, key, row);
            }
            addRow(narrow ? NUMBERS[r].substring(2, 5) : NUMBERS[r], r == 2 ? 0 : 2 * key, top + r * row, 2 * key, row);
        }
        add(Kind.BACKSPACE, "", 8 * key, top + 2 * row, 2 * key, row);
        add(Kind.SYMBOLS, "abc", 0, top + 3 * row, 2 * key, row);
        add(Kind.ENTER, enterLabel, 8 * key, top + 3 * row, 2 * key, row);
    }

    /** One key for each character. */
    private void addRow(String all, float x, float y, float width, float height) {
        for (int i = 0; i < all.length(); ++i) add(Kind.TEXT, all.substring(i, i + 1), x + i * width, y, width, height);
    }

    private void add(Kind kind, String text, float x, float y, float width, float height) {
        keys.add(new KeyBox(kind, text, false, new RectF(x, y, x + width, y + height)));
    }

    /** Where words go in the space bar, with room for the speed on the left. Null if there is none on this page. */
    RectF wordBounds() {
        for (KeyBox b : keys) {
            if (b.kind != Kind.SPACE) continue;
            RectF words = new RectF(b.bounds);
            words.inset(4 * painter.unit, 2 * painter.unit);
            if (settings.speed) words.left = speedBounds(b).right;
            return words;
        }
        return null;
    }

    private RectF speedBounds(KeyBox space) {
        RectF all = space.place != null ? space.place : space.bounds;
        return settings.compact ? new RectF(all.left, all.top, all.left + 1.3f * key, all.bottom) : all;
    }

    /** On the screen */
    private KeyBox find(float x, float y) {
        KeyBox best = null;
        boolean below = false;
        if (arc != null) {
            for (KeyBox b : keys) if (b.place != null && b.kind != Kind.SPACE && b.place.contains(x, y)) return b;
            arc.straighten(x, y);
            below = arc.y > getHeight() - rowHeight;
            if (!below) {
                x = arc.x;
                y = arc.y;
            }
        }
        float least = Float.MAX_VALUE;
        for (KeyBox b : keys) {
            if (arc != null && below != (b.place != null)) continue;
            RectF at = below ? b.place : b.bounds;
            float dx = Math.max(Math.max(at.left - x, x - at.right), 0), dy = Math.max(Math.max(at.top - y, y - at.bottom), 0);
            float distance = dx * dx + dy * dy;
            if (distance < least) {
                least = distance;
                best = b;
            }
        }
        return best;
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        int action = event.getActionMasked(), index = event.getActionIndex();
        double time = clock + event.getEventTime() / 1000.0;
        switch (action) {
            case MotionEvent.ACTION_DOWN:
            case MotionEvent.ACTION_POINTER_DOWN: {
                float x = event.getX(index), y = event.getY(index);
                Finger finger = new Finger(find(x, y), x, y);
                if (finger.key == null) break;
                if (quick != null && quickFinger == null) {
                    if (!quick.isEmpty()) {
                        fingers.put(event.getPointerId(index), finger);
                        quickFinger = finger;
                        quick.enter();
                        chooseQuick(Action.DOWN, x, y, time);
                        start();
                        break;
                    }
                    quick = null;
                }
                releaseHeld(finger.key, time);
                fingers.put(event.getPointerId(index), finger);
                feedback.press(this);
                send(finger, Action.DOWN, event.getPointerId(index), x, y, time);
                start();
                break;
            }
            case MotionEvent.ACTION_MOVE:
                for (int h = 0; h <= event.getHistorySize(); ++h) {
                    boolean past = h < event.getHistorySize();
                    double at = past ? clock + event.getHistoricalEventTime(h) / 1000.0 : time;
                    for (int p = 0; p < event.getPointerCount(); ++p) {
                        Finger finger = fingers.get(event.getPointerId(p));
                        if (finger == null) continue;
                        send(finger, Action.MOVE, event.getPointerId(p), past ? event.getHistoricalX(p, h) : event.getX(p),
                                past ? event.getHistoricalY(p, h) : event.getY(p), at);
                    }
                }
                break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_POINTER_UP: {
                int pointer = event.getPointerId(index);
                Finger finger = fingers.get(pointer);
                fingers.remove(pointer);
                if (finger != null) send(finger, Action.UP, pointer, event.getX(index), event.getY(index), time);
                break;
            }
            case MotionEvent.ACTION_CANCEL:
                for (int i = 0; i < fingers.size(); ++i) send(fingers.valueAt(i), Action.CANCEL, fingers.keyAt(i), 0, 0, time);
                fingers.clear();
                break;
            default:
                return false;
        }
        invalidate();
        return true;
    }

    /** Fast typists press the next key before they let go of this one. What was pressed first comes first. */
    private void releaseHeld(KeyBox next, double time) {
        if (!next.isLetter() && !inOrder(next)) return;
        for (int i = fingers.size() - 1; i >= 0; --i) {
            Finger held = fingers.valueAt(i);
            if (!inOrder(held.key) && !flicked(held) || held.dragged || held == quickFinger) continue;
            int pointer = fingers.keyAt(i);
            fingers.removeAt(i);
            send(held, Action.UP, pointer, held.x, held.y, time);
        }
    }

    private boolean flicked(Finger f) {
        float dx = f.x - f.startX, dy = f.y - f.startY;
        boolean erases = f.key.kind == Kind.BACKSPACE;
        return settings.flicks && (erases ? Math.abs(dy) > f.key.bounds.height() / 2 && Math.abs(dy) > Math.abs(dx) : !mark(f.key, dx, dy).isEmpty());
    }

    private static boolean inOrder(KeyBox key) {
        return key.kind == Kind.TEXT && !key.isLetter() || key.kind == Kind.SPACE || key.kind == Kind.ENTER;
    }

    private float straightX, straightY;  // the results of the next one

    /** Where the engine thinks that this finger is. Only letters are bent on the way, for others it is enough that they are elsewhere. */
    private void straighten(Finger finger, float x, float y) {
        straightX = x;
        straightY = y;
        if (arc == null) return;
        if (finger.fixed || !finger.key.isLetter()) {
            straightX += finger.fixed ? finger.offsetX : finger.key.bounds.centerX() - finger.key.x;
            straightY += finger.fixed ? finger.offsetY : finger.key.bounds.centerY() - finger.key.y;
            return;
        }
        arc.straighten(x, y);
        straightX = arc.x;
        straightY = arc.y;
    }

    private void send(Finger finger, Action action, int pointer, float x, float y, double time) {
        if (finger == quickFinger) {
            chooseQuick(action, x, y, time);
            return;
        }
        KeyBox b = finger.key;
        leaveTraces(finger, action, pointer, x, y, time);
        if (finger.done) return;
        straighten(finger, x, y);
        if (finger.chooses) {
            listener.onChoice(action, pointer, straightX, straightY, time);
        } else if (b.isLetter()) {
            listener.onLetters(action, pointer, straightX, straightY, time);
        } else if (b.kind == Kind.TEXT) {
            listener.onSymbol(action, pointer, b.text, straightX, straightY, time);
        } else if (b.kind == Kind.BACKSPACE) {
            listener.onBackspace(action, pointer, straightX, straightY, key);
        } else if (b.kind == Kind.SPACE && dragSpace(finger, action, x, y) || b.kind == Kind.SYMBOLS && flickSymbols(finger, action, pointer, x, y, time)) {
            return;
        } else if (b.kind == Kind.ENTER && action == Action.DOWN) {
            waitForMenu(finger);
        } else if (action == Action.MOVE && settings.flicks) {
            float down = y - finger.startY;
            String mark = mark(b, x - finger.startX, down);
            finger.chooses = !mark.isEmpty() && listener.onFlickedKey(pointer, b.bounds.centerX(), b.bounds.centerY(), down > 0, mark, straightX, straightY, time);
        } else if (action == Action.UP) {
            float right = x - finger.startX, down = y - finger.startY;
            if (b.kind == Kind.SYMBOLS && right > b.bounds.height() / 2) {
                listener.onKey(Kind.EMOJI, "", time);
                return;
            }
            if (settings.flicks && b.kind == Kind.ENTER && down > b.bounds.height() * 0.3f && down > Math.abs(right)) {  // there is not much room
                listener.onMenu();
                return;
            }
            String mark = settings.flicks ? mark(b, right, down) : "";
            if (mark.isEmpty() || !listener.onMark(mark)) listener.onKey(b.kind, b.text, time);
        }
    }

    /** Down for all emoji, as in Nintype 2, up for the ones used last. Neither waits until the finger is lifted. */
    private boolean flickSymbols(Finger finger, Action action, int pointer, float x, float y, double time) {
        if (action != Action.MOVE && action != Action.UP) return false;
        float across = Math.abs(x - finger.startX), down = y - finger.startY, height = finger.key.bounds.height();
        if (Math.abs(down) < across) return false;
        if (down > height * 0.3f) {  // there is not much room
            finger.done = true;
            listener.onKey(Kind.EMOJI, "", time);
            return true;
        }
        if (-down < height / 2 || quick != null) return false;
        openQuick(finger, pointer, 0, listener.recentEmoji(), getContext().getString(R.string.no_recent), false, true, time);
        chooseQuick(action, x, y, time);
        return true;
    }

    private void openQuick(Finger finger, int pointer, float x, List<String> all, String none, boolean stays, boolean fromTop, double time) {
        if (finger != null) leaveTraces(finger, Action.CANCEL, pointer, 0, 0, time);
        quickFinger = finger;
        float row = getHeight() / rows();
        quick = new QuickEmoji(colors, all, none, stays, fromTop, x, getWidth(), getHeight() - row, row, painter.unit, time);
        feedback.hold(this);
        start();
    }

    /**
     * Emoji around x, for the finger that asked for them. If it only flicked, they stay to be tapped.
     *
     * @param none to be said without any
     * @param fromTop whether the first ones are in the top row, or near the finger
     */
    void showEmoji(int pointer, float x, List<String> all, String none, boolean fromTop, double time) {
        Finger finger = fingers.get(pointer);
        openQuick(finger, pointer, finger == null ? x : finger.startX, all, none, true, fromTop, time);
    }

    void hideEmoji() {
        if (quickFinger != null) quickFinger.done = true;
        quick = null;
        quickFinger = null;
        invalidate();
    }

    private void chooseQuick(Action action, float x, float y, double time) {
        if (quick.move(x, y)) feedback.tick(this);
        if (action == Action.MOVE || action == Action.DOWN) return;
        String emoji = action == Action.UP ? quick.chosen() : "";
        quickFinger = null;
        if (quick.waits()) return;
        quick = null;
        if (!emoji.isEmpty()) listener.onQuickEmoji(emoji, time);
    }

    /** What a flick from this key stands for. */
    private static String mark(KeyBox key, float dx, float dy) {
        if (Math.abs(dy) < key.bounds.height() / 2 || Math.abs(dy) < Math.abs(dx)) return "";
        return key.kind == Kind.SHIFT && dy > 0 ? "!" : key.kind == Kind.ENTER && dy < 0 ? "?" : "";
    }

    /** False if it still may be a tap. */
    private boolean dragSpace(Finger finger, Action action, float x, float y) {
        float dx = x - finger.startX, dy = y - finger.startY, across = Math.abs(dx) / painter.unit, along = Math.abs(dy) / painter.unit;
        if (!finger.dragged) {
            if (settings.compact && action == Action.DOWN) waitForMenu(finger);
            if (settings.compact && along > across && along > (action == Action.UP ? FLICK : SLIDE) && listener.onFlick(finger.startX, dy < 0)) {
                finger.dragged = finger.done = true;
                return true;
            }
            if (action != Action.MOVE || Math.max(across, along) <= SLIDE) return false;
        }
        listener.onCursor(finger.dragged ? action : Action.DOWN, x, y, key, getHeight() / rows());
        finger.dragged = true;
        return true;
    }

    private void waitForMenu(Finger finger) {
        postDelayed(() -> {
            boolean alone = fingers.size() == 1 && fingers.valueAt(0) == finger;
            if (!alone || finger.dragged || Math.hypot(finger.x - finger.startX, finger.y - finger.startY) > SLIDE * painter.unit) return;
            finger.dragged = finger.done = true;
            feedback.hold(this);
            if (finger.key.kind != Kind.SPACE || !listener.onHoldWord(finger.startX)) listener.onMenu();
        }, Math.round(settings.hold * HOLD_MENU * 1000));
    }

    private void leaveTraces(Finger finger, Action action, int pointer, float x, float y, double time) {
        float unit = painter.unit;
        boolean letter = finger.key.isLetter();
        switch (action) {
            case DOWN:
                pulls.down(pointer, x / unit, y / unit);
                if (!letter) return;
                traces.down(pointer, finger.key, x, y, time);
                curve.down(pointer, x, y);
                break;
            case MOVE:
                pulls.move(pointer, x / unit, y / unit);
                float way = (float) Math.hypot(x - finger.x, y - finger.y);
                finger.x = x;
                finger.y = y;
                if (!letter) return;
                traces.move(pointer, x, y, time);
                curve.move(pointer, x, y);
                finger.untilTick += way / unit;
                if (finger.untilTick > TICK) feedback.tick(this);
                finger.untilTick %= TICK;
                break;
            default:
                pulls.up(pointer);
                traces.up(pointer, time);
                curve.up(pointer);
        }
    }

    private void start() {
        resting = false;
        if (running || painter == null || !isAttachedToWindow()) return;  // before the first layout there is nothing to move
        running = true;
        lastFrame = clock + System.nanoTime() / 1e9;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    public void doFrame(long nanos) {
        double time = clock + nanos / 1e9;
        float elapsed = (float) Math.max(time - lastFrame, 0);
        listener.onFrame(time, elapsed);
        pulls.update(Math.min(elapsed, 0.1f));
        if (rainbow != null) rainbow.update(Math.min(elapsed, 0.1f), fingers.size() > 0);
        lastFrame = Math.max(time, lastFrame);
        speed.step(0.2f, Math.min(elapsed, 0.1f) * 60);
        boolean moving = !speed.rests() || fingers.size() > 0 || time - flashed < FLASH + 0.1 || pulls.active() || traces.active() || curve.active(time)
                || quick != null && quick.rises(time);
        if (moving) invalidate();
        running = isAttachedToWindow() && (moving || !resting);
        if (running) Choreographer.getInstance().postFrameCallback(this);
    }

    /** From now on, the listener needs no frames until the next touch. */
    void rest() {
        resting = fingers.size() == 0;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Choreographer.getInstance().removeFrameCallback(this);
        running = false;
    }

    /** The background is that of the view around it: the choices of a long press may go above the keys. */
    @Override
    protected void onDraw(Canvas canvas) {
        painter.drawShapes(canvas, pulls);
        for (KeyBox b : keys) {
            boolean on = b.kind == Kind.SHIFT && shift != Shift.NONE;
            for (int i = 0; i < fingers.size(); ++i) on |= fingers.valueAt(i).key == b && !b.isLetter();
            if (on) painter.drawPressed(canvas, b, 0, colors.pressed);
            double left = 1 - (lastFrame - flashed) / FLASH;
            if (b.kind == Kind.SPACE && left > 0) painter.drawPressed(canvas, b, 0, (int) ((colors.pressed >>> 24) * Math.min(left, 1)) << 24 | colors.pressed & 0xffffff);
        }
        traces.drawKeys(canvas, lastFrame);
        curve.draw(canvas, lastFrame);
        painter.drawLabels(canvas, pulls);
        for (KeyBox b : keys) if (b.kind == Kind.SPACE && settings.speed && speed.value > SLOWEST) painter.drawSpeed(canvas, speedBounds(b), speed.value, seconds);
        if (quick != null) quick.draw(canvas, lastFrame);
        if (choices == null) {
            traces.draw(canvas, lastFrame);
            return;
        }
        canvas.translate(choicesX, choicesY);
        for (int i = 0; i < choices.length; ++i) {
            painter.drawChoice(canvas, new RectF(choiceBounds[4 * i], choiceBounds[4 * i + 1], choiceBounds[4 * i + 2], choiceBounds[4 * i + 3]), choices[i].charAt(0), i == chosen);
        }
    }
}
