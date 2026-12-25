package com.nqind.eighttype;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.util.SparseArray;
import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import java.util.ArrayList;
import java.util.List;

/** Draws the keys and tells the listener what is done with them. */
final class KeyboardView extends View implements Choreographer.FrameCallback {
    enum Key { TEXT, SHIFT, BACKSPACE, SYMBOLS, MORE, EMOJI, SPACE, ENTER }

    enum Action { DOWN, MOVE, UP, CANCEL }

    /** Times in seconds, on the clock of {@code System.currentTimeMillis()}. */
    interface Listener {
        void onLayout(int[] letters, float[] bounds, float width);

        void onLetters(Action action, int pointer, float x, float y, double time);

        /** A digit or symbol, which may be held for others. */
        void onSymbol(Action action, int pointer, String text, float x, float y, double time);

        void onBackspace(Action action, float x, float y, float keyWidth);

        /** The space bar is dragged. */
        void onCursor(Action action, float x, float y, float keyWidth, float keyHeight);

        void onKey(Key key, String text, double time);

        void onFrame(double time, float elapsed);
    }

    private static final String[] LETTERS = {"qwertyuiop", "asdfghjkl'", "zxcvbnm"};
    private static final float APOSTROPHE = 33 / 54f;  // its width, of a letter's; the engine expects that much
    private static final String[] SYMBOLS = {"1234567890", "@#$_&-+()/", "*\"':;!?"}, MORE = {"~`|•√π÷×¶∆", "£€¢¥^={}[]", "%\\<>©™✓"};
    private static final String DIGITS = "1234567890";
    private static final double TRAIL = 0.3, FLASH = 0.2;

    private static final class Button {
        final Key key;
        final String text;
        final RectF bounds;
        final boolean letter;
        String hint = "";

        Button(Key key, String text, boolean letter, RectF bounds) {
            this.key = key;
            this.letter = letter;
            this.text = text;
            this.bounds = bounds;
        }

        boolean isLetter() {
            return key == Key.TEXT && letter;
        }
    }

    /** What a finger does belongs to the key it went down on. */
    private static final class Finger {
        final Button button;
        final List<float[]> trail = new ArrayList<>();  // x, y
        final List<Double> times = new ArrayList<>();
        final float startX, startY;
        boolean dragged;

        Finger(Button button, float x, float y) {
            this.button = button;
            startX = x;
            startY = y;
        }
    }

    private final Listener listener;
    private final double clock = System.currentTimeMillis() / 1000.0 - System.nanoTime() / 1e9;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final SparseArray<Finger> fingers = new SparseArray<>();
    private final Path path = new Path();
    private List<Button> buttons = new ArrayList<>();
    private boolean symbols, more;
    private String enterLabel = "";
    private int enterIcon = R.drawable.enter;
    private final SparseArray<Drawable> icons = new SparseArray<>();
    private Settings settings;
    private Colors colors;
    private Feedback feedback;
    private com.nqind.eighttype.engine.SwipeKeyboard.Shift shift = com.nqind.eighttype.engine.SwipeKeyboard.Shift.NONE;
    private double lastFrame;
    private boolean running;
    private String[] choices;  // of a long press
    private float[] choiceBounds;
    private int chosen;
    private double flashed = -1;

    KeyboardView(Context context, Listener listener, Settings settings, Colors colors, Feedback feedback) {
        super(context);
        this.settings = settings;
        this.colors = colors;
        this.feedback = feedback;
        this.listener = listener;
        label.setTextAlign(Paint.Align.CENTER);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        line.setStrokeJoin(Paint.Join.ROUND);
    }

    void set(Settings settings, Colors colors, Feedback feedback) {
        this.settings = settings;
        this.colors = colors;
        this.feedback = feedback;
        arrange();
        requestLayout();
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

    void setShift(com.nqind.eighttype.engine.SwipeKeyboard.Shift shift) {
        if (this.shift == shift) return;
        this.shift = shift;
        invalidate();
    }

    /** The letter that a finger went down on. */
    char letterOf(int pointer) {
        return fingers.get(pointer).button.text.charAt(0);
    }

    /** What a long press offers, null to end it. The bounds are left, top, right and bottom of each. */
    void showChoices(String[] choices, float[] bounds) {
        this.choices = choices;
        choiceBounds = bounds;
        if (choices != null) feedback.hold(this);
        invalidate();
    }

    /** Shows that the word ends here. */
    void flashSpace(double time) {
        flashed = time;
        invalidate();
    }

    void choose(int index) {
        if (chosen == index) return;
        chosen = index;
        invalidate();
    }

    void showSymbols(boolean on) {
        symbols = on;
        more = false;
        arrange();
    }

    void showMore() {
        more = !more;
        arrange();
    }

    boolean showsSymbols() {
        return symbols;
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getSize(widthSpec);
        setMeasuredDimension(width, Math.round(rows() * settings.rowHeight(getResources().getDisplayMetrics())));
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        arrange();
    }

    private void arrange() {
        if (getWidth() == 0) return;
        buttons = new ArrayList<>();
        float key = getWidth() / 10f, row = getHeight() / rows(), top = settings.numberRow ? row : 0;
        String[] rows = more ? MORE : symbols ? SYMBOLS : LETTERS;
        if (settings.numberRow) for (int i = 0; i < 10; ++i) add(Key.TEXT, DIGITS.substring(i, i + 1), i * key, 0, key, row);
        for (int r = 0; r < 3; ++r) {
            float x = (getWidth() - rows[r].length() * key) / 2;
            if (rows[r].endsWith("'")) x = getWidth() - (rows[r].length() - 1 + APOSTROPHE) * key;
            for (int i = 0; i < rows[r].length(); ++i, x += key) {
                Button b = new Button(Key.TEXT, rows[r].substring(i, i + 1), !symbols, new RectF(x, top + r * row, Math.min(x + key, getWidth()), top + (r + 1) * row));
                if (r == 0 && !symbols && settings.hints && !settings.numberRow) b.hint = DIGITS.substring(i, i + 1);
                buttons.add(b);
            }
        }
        float side = (getWidth() - rows[2].length() * key) / 2;
        if (symbols) add(Key.MORE, more ? "?123" : "=\\<", 0, top + 2 * row, side, row);
        else add(Key.SHIFT, "", 0, top + 2 * row, side, row);
        add(Key.BACKSPACE, "", getWidth() - side, top + 2 * row, side, row);
        top += 3 * row;
        add(Key.SYMBOLS, symbols ? "abc" : "123", 0, top, 1.5f * key, row);
        add(Key.EMOJI, "", 1.5f * key, top, key, row);
        add(Key.TEXT, ",", 2.5f * key, top, key, row);
        add(Key.SPACE, "", 3.5f * key, top, 4 * key, row);
        add(Key.TEXT, ".", 7.5f * key, top, key, row);
        add(Key.ENTER, enterLabel, 8.5f * key, top, 1.5f * key, row);
        invalidate();

        int[] letters = new int[buttons.size()];
        float[] bounds = new float[4 * letters.length];
        for (int i = 0; i < letters.length; ++i) {
            Button b = buttons.get(i);
            // The layout of symbols is told as if they were letters, so that long presses find them. Digits above letters are not.
            boolean typed = b.isLetter() || symbols && b.key == Key.TEXT && b.bounds.top >= (settings.numberRow ? row : 0) && b.bounds.bottom <= getHeight() - row / 2;
            letters[i] = typed ? b.text.charAt(0) : b.key == Key.SPACE ? ' ' : 0;
            bounds[4 * i] = b.bounds.left;
            bounds[4 * i + 1] = b.bounds.top;
            bounds[4 * i + 2] = b.bounds.right;
            bounds[4 * i + 3] = b.bounds.bottom;
        }
        listener.onLayout(letters, bounds, getWidth());
    }

    private void add(Key key, String text, float x, float y, float width, float height) {
        buttons.add(new Button(key, text, false, new RectF(x, y, x + width, y + height)));
    }

    private Button find(float x, float y) {
        Button best = null;
        float least = Float.MAX_VALUE;
        for (Button b : buttons) {
            float dx = Math.max(Math.max(b.bounds.left - x, x - b.bounds.right), 0), dy = Math.max(Math.max(b.bounds.top - y, y - b.bounds.bottom), 0);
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
                if (finger.button == null) break;
                fingers.put(event.getPointerId(index), finger);
                feedback.press(this);
                send(finger, Action.DOWN, event.getPointerId(index), x, y, time);
                if (!running) {
                    running = true;
                    lastFrame = time;
                    Choreographer.getInstance().postFrameCallback(this);
                }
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

    private void send(Finger finger, Action action, int pointer, float x, float y, double time) {
        Button b = finger.button;
        if (b.isLetter()) {
            finger.trail.add(new float[] {x, y});
            finger.times.add(time);
            listener.onLetters(action, pointer, x, y, time);
        } else if (b.key == Key.TEXT) {
            listener.onSymbol(action, pointer, b.text, x, y, time);
        } else if (b.key == Key.BACKSPACE) {
            listener.onBackspace(action, x, y, getWidth() / 10f);
        } else if (b.key == Key.SPACE && (finger.dragged || (action == Action.MOVE && Math.hypot(x - finger.startX, y - finger.startY) > getWidth() * 0.03f))) {
            listener.onCursor(finger.dragged ? action : Action.DOWN, x, y, getWidth() / 10f, getHeight() / rows());
            finger.dragged = true;
        } else if (action == Action.UP) {
            listener.onKey(b.key, b.text, time);
        }
    }

    @Override
    public void doFrame(long nanos) {
        double time = clock + nanos / 1e9;
        listener.onFrame(time, (float) Math.max(time - lastFrame, 0));
        lastFrame = Math.max(time, lastFrame);
        running = isAttachedToWindow();
        if (running) Choreographer.getInstance().postFrameCallback(this);
        if (fingers.size() > 0 || time - flashed < FLASH + 0.1) invalidate();
    }

    /** Frames are only needed while something goes on. */
    void rest() {
        if (fingers.size() > 0) return;
        Choreographer.getInstance().removeFrameCallback(this);
        running = false;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        // Not drawColor(): it would cover the bar above as well, where only the choices of a long press may go.
        fill.setColor(colors.background);
        canvas.drawRect(0, 0, getWidth(), getHeight(), fill);
        float gap = getWidth() * 0.004f, row = getHeight() / rows(), size = Math.min(row, getWidth() * 0.13f);
        for (Button b : buttons) {
            boolean pressed = false;
            for (int i = 0; i < fingers.size(); ++i) pressed |= fingers.valueAt(i).button == b && !b.isLetter();
            boolean on = pressed || b.key == Key.SHIFT && shift != com.nqind.eighttype.engine.SwipeKeyboard.Shift.NONE;
            drawKey(canvas, b.bounds, gap, on ? colors.accent : b.key == Key.TEXT || b.key == Key.SPACE ? colors.key : colors.special);
            double left = 1 - (lastFrame - flashed) / FLASH;
            if (b.key == Key.SPACE && left > 0) drawKey(canvas, b.bounds, gap, (int) (255 * Math.min(left, 1)) << 24 | colors.accent & 0xffffff);
            if (b.key == Key.SPACE && !settings.borders) drawSpace(canvas, b.bounds);
            int icon = icon(b.key);
            if (icon != 0) {
                drawIcon(canvas, icon, b.bounds, size);
                continue;
            }
            String text = b.isLetter() && shift != com.nqind.eighttype.engine.SwipeKeyboard.Shift.NONE ? b.text.toUpperCase() : b.text;
            label.setTextSize(size * (text.length() > 1 ? 0.3f : 0.42f));
            float width = label.measureText(text), room = b.bounds.width() - 4 * gap;
            if (width > room) label.setTextSize(label.getTextSize() * room / width);
            drawText(canvas, text, b.bounds.centerX(), b.bounds.centerY(), colors.text);
            if (b.hint.isEmpty()) continue;
            label.setTextSize(size * 0.2f);
            drawText(canvas, b.hint, b.bounds.centerX(), b.bounds.top + size * 0.2f, colors.hint);
        }
        if (choices != null) drawChoices(canvas, gap, size);
        else if (settings.trail) drawTrails(canvas);
    }

    private int icon(Key key) {
        switch (key) {
            case SHIFT: return shift == com.nqind.eighttype.engine.SwipeKeyboard.Shift.LOCK ? R.drawable.caps : R.drawable.shift;
            case BACKSPACE: return R.drawable.backspace;
            case EMOJI: return R.drawable.emoji;
            case ENTER: return enterIcon;
            default: return 0;
        }
    }

    private void drawKey(Canvas canvas, RectF bounds, float gap, int color) {
        fill.setColor(color);
        canvas.drawRoundRect(bounds.left + gap, bounds.top + gap, bounds.right - gap, bounds.bottom - gap, 3 * gap, 3 * gap, fill);
    }

    private void drawText(Canvas canvas, String text, float x, float y, int color) {
        label.setColor(color);
        canvas.drawText(text, x, y - (label.ascent() + label.descent()) / 2, label);
    }

    private void drawSpace(Canvas canvas, RectF bounds) {
        line.setColor(colors.hint);
        line.setStrokeWidth(getWidth() * 0.004f);
        canvas.drawLine(bounds.left + bounds.width() * 0.2f, bounds.centerY(), bounds.right - bounds.width() * 0.2f, bounds.centerY(), line);
    }

    private void drawIcon(Canvas canvas, int icon, RectF bounds, float size) {
        Drawable image = icons.get(icon);
        if (image == null) icons.put(icon, image = getContext().getDrawable(icon).mutate());
        image.setTint(colors.text);
        int half = Math.round(size * 0.2f), x = Math.round(bounds.centerX()), y = Math.round(bounds.centerY());
        image.setBounds(x - half, y - half, x + half, y + half);
        image.draw(canvas);
    }

    private void drawTrails(Canvas canvas) {
        line.setColor(colors.accent & 0xffffff | 0xb0000000);
        line.setStrokeWidth(getWidth() * 0.015f);
        for (int i = 0; i < fingers.size(); ++i) {
            Finger f = fingers.valueAt(i);
            path.reset();
            for (int k = 0; k < f.trail.size(); ++k) {
                if (f.times.get(k) < lastFrame - TRAIL) continue;
                float[] p = f.trail.get(k);
                if (path.isEmpty()) path.moveTo(p[0], p[1]);
                else path.lineTo(p[0], p[1]);
            }
            canvas.drawPath(path, line);
        }
    }

    /** They may be above the keyboard, where there is room for them (see KeyboardService.onComputeInsets). */
    private void drawChoices(Canvas canvas, float gap, float size) {
        label.setTextSize(size * 0.42f);
        for (int i = 0; i < choices.length; ++i) {
            RectF bounds = new RectF(choiceBounds[4 * i], choiceBounds[4 * i + 1], choiceBounds[4 * i + 2], choiceBounds[4 * i + 3]);
            drawKey(canvas, bounds, gap, i == chosen ? colors.accent : colors.choice);
            char c = choices[i].charAt(0);
            drawText(canvas, String.valueOf(shift == com.nqind.eighttype.engine.SwipeKeyboard.Shift.NONE ? c : Character.toUpperCase(c)), bounds.centerX(), bounds.centerY(), colors.text);
        }
    }
}
