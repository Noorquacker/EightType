package com.nqind.noortype;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import java.util.Collections;
import java.util.List;

/** The real keys in a theme, but what is typed on them goes nowhere. */
final class ThemePreview extends FrameLayout implements KeyboardView.Listener {
    private static final String WORD = "hello";
    private static final int WAIT = 900;  // ms, until it is back

    private final Settings settings;
    private final KeyboardView keys;
    private final boolean playful;
    private final Runnable demonstrate;

    /** @param playful whether it can be touched */
    ThemePreview(Context context, Settings settings, Theme theme, boolean playful) {
        super(context);
        this.settings = settings;
        this.playful = playful;
        Colors colors = new Colors(theme, settings);
        keys = new KeyboardView(context, this, settings, colors, new Feedback(context, settings));
        demonstrate = () -> keys.demonstrate(WORD);
        setBackground(new Fabric(colors));
        addView(keys);
    }

    void show(Theme theme) {
        Colors colors = new Colors(theme, settings);
        setBackground(new Fabric(colors));
        keys.setColors(colors);
    }

    void setPecking(boolean pecking) {
        keys.setPecking(pecking);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        keys.setSize(Math.min(settings.rowHeight(MeasureSpec.getSize(widthSpec)), settings.rowHeight(getResources().getDisplayMetrics())), 0, 0);
        super.onMeasure(widthSpec, heightSpec);
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent event) {
        return !playful;
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        removeCallbacks(demonstrate);
    }

    @Override
    public void onLayout(int[] letters, float[] bounds, float width, float keyWidth) {
        keys.demonstrate(WORD);
    }

    @Override
    public void onLetters(KeyboardView.Action action, int pointer, float x, float y, double time) {
        removeCallbacks(demonstrate);
        if (action == KeyboardView.Action.DOWN) {
            keys.showWord("");
        } else if (action != KeyboardView.Action.MOVE) {
            keys.forgetStrokes();
            postDelayed(demonstrate, WAIT);
        }
    }

    @Override
    public void onFrame(double time, float elapsed) {
        keys.rest();
    }

    @Override
    public boolean onFlick(float x, boolean up) {
        return false;
    }

    @Override
    public boolean onHoldWord(float x) {
        return false;
    }

    @Override
    public boolean onMark(String mark) {
        return true;
    }

    @Override
    public boolean onFlickedKey(int pointer, float keyX, float keyY, boolean down, String mark, float x, float y, double time) {
        return false;
    }

    @Override
    public void onChoice(KeyboardView.Action action, int pointer, float x, float y, double time) {}

    @Override
    public List<String> recentEmoji() {
        return Collections.emptyList();
    }

    @Override
    public void onSymbol(KeyboardView.Action action, int pointer, String text, float x, float y, double time) {}

    @Override
    public void onBackspace(KeyboardView.Action action, int pointer, float x, float y, float keyWidth) {}

    @Override
    public void onCursor(KeyboardView.Action action, float x, float y, float keyWidth, float keyHeight) {}

    @Override
    public void onMenu() {}

    @Override
    public void onQuickEmoji(String emoji, double time) {}

    @Override
    public void onKey(KeyBox.Kind key, String text, double time) {}
}
