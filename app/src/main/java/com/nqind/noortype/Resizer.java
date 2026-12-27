package com.nqind.noortype;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import com.nqind.noortype.Shape.Kind;

/** In front of the keyboard, to change its shape: handles at its edges, and at those of the gap, and buttons for the kinds of layouts. */
final class Resizer extends FrameLayout {
    interface Listener {
        /** @param done whether the finger was lifted, so that this is to be kept */
        void onShape(Shape shape, boolean done);

        void onResized();
    }

    private enum Handle { NONE, TOP, BOTTOM, LEFT, RIGHT, SIDE }  // the last is everything else, to move it to the other side

    private static final int REACH = 32, LONG = 56, THICK = 8, BUTTON = 42;  // dp

    private final Listener listener;
    private final int rows;
    private final DisplayMetrics screen;
    private final float dp;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int accent;
    private final RectF box = new RectF();
    private final PanelButton[] kinds = new PanelButton[Kind.values().length];
    private Shape shape;
    private Handle dragged = Handle.NONE;
    // Where the drag began, on the screen: the keyboard moves under the finger.
    private Shape from;
    private float startX, startY;

    /** @param rows of keys */
    Resizer(Context context, Colors colors, Shape shape, int rows, Listener listener) {
        super(context);
        this.shape = shape;
        this.rows = rows;
        this.listener = listener;
        screen = context.getResources().getDisplayMetrics();
        dp = screen.density;
        accent = colors.accent;
        setBackgroundColor(colors.background & 0xffffff | 0xa0000000);
        LinearLayout first = new LinearLayout(context), second = new LinearLayout(context), all = new LinearLayout(context);
        all.setOrientation(LinearLayout.VERTICAL);
        int[] labels = {R.string.full_width, R.string.one_hand, R.string.split};
        for (Kind k : Kind.values()) {
            PanelButton b = kinds[k.ordinal()] = new PanelButton(context, colors, context.getString(labels[k.ordinal()]));
            b.setOnClickListener(v -> change(this.shape.with(k), true));
            first.addView(b, b.share());
        }
        PanelButton reset = new PanelButton(context, colors, context.getString(R.string.reset)), done = new PanelButton(context, colors, context.getString(R.string.done));
        reset.setOnClickListener(v -> change(Shape.usual(this.shape.wide), true));
        done.setOn(true);
        done.setOnClickListener(v -> listener.onResized());
        second.addView(reset, reset.share());
        second.addView(done, done.share());
        GradientDrawable behind = new GradientDrawable();
        behind.setCornerRadius(14 * dp);
        behind.setColor(colors.background);
        all.setBackground(behind);
        int height = Math.round(BUTTON * dp);
        all.addView(first, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height));
        all.addView(second, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height));
        LayoutParams place = new LayoutParams(Math.round(Math.min(330 * dp, screen.widthPixels - 48 * dp)), LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.CENTER_HORIZONTAL);
        place.topMargin = Math.round(30 * dp);
        addView(all, place);
        showKind();
    }

    private void showKind() {
        for (Kind k : Kind.values()) kinds[k.ordinal()].setOn(k == shape.kind);
        invalidate();
    }

    private void change(Shape next, boolean done) {
        shape = next;
        showKind();
        listener.onShape(next, done);
    }

    // Where things are

    private float leftEdge() {
        return shape.kind == Kind.ONE_HAND && !shape.left ? getWidth() * (1 - shape.hand / 100f) : 0;
    }

    private float rightEdge() {
        return shape.kind == Kind.ONE_HAND && shape.left ? getWidth() * shape.hand / 100f : getWidth();
    }

    private float bottomEdge() {
        return getHeight() - shape.raise * dp;
    }

    /** At the edges of the keyboard, or of the gap. None if there is nothing to drag at that one. */
    private boolean place(Handle h) {
        float inside = THICK * dp, middle = (leftEdge() + rightEdge()) / 2, low = bottomEdge() * 0.74f, gap = shape.gapPart() * getWidth() / 2;
        boolean split = shape.kind == Kind.SPLIT, one = shape.kind == Kind.ONE_HAND;
        switch (h) {
            case TOP: return at(middle, inside, true);
            case BOTTOM: return at(middle, bottomEdge() - inside, true);
            case LEFT: return (!one || !shape.left) && at(split ? middle - gap : leftEdge() + inside, low, false);
            case RIGHT: return (!one || shape.left) && at(split ? middle + gap : rightEdge() - inside, low, false);
            default: return false;
        }
    }

    private boolean at(float x, float y, boolean flat) {
        float across = (flat ? LONG : THICK) * dp / 2, along = (flat ? THICK : LONG) * dp / 2;
        box.set(x - across, y - along, x + across, y + along);
        return true;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setColor(accent);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2 * dp);
        canvas.drawRect(leftEdge() + dp, dp, rightEdge() - dp, bottomEdge() - dp, paint);
        paint.setStyle(Paint.Style.FILL);
        for (Handle h : Handle.values()) if (place(h)) canvas.drawRoundRect(box, THICK * dp / 2, THICK * dp / 2, paint);
    }

    @Override
    public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                dragged = shape.kind == Kind.ONE_HAND ? Handle.SIDE : Handle.NONE;
                float nearest = REACH * dp;
                for (Handle h : Handle.values()) {
                    if (!place(h)) continue;
                    float dx = Math.max(Math.abs(event.getX() - box.centerX()) - box.width() / 2, 0), dy = Math.max(Math.abs(event.getY() - box.centerY()) - box.height() / 2, 0);
                    float distance = (float) Math.hypot(dx, dy);
                    if (distance >= nearest) continue;
                    nearest = distance;
                    dragged = h;
                }
                from = shape;
                startX = event.getRawX();
                startY = event.getRawY();
                return true;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                if (dragged != Handle.NONE) change(moved(event.getRawX() - startX, event.getRawY() - startY), event.getActionMasked() == MotionEvent.ACTION_UP);
                return true;
            default:
                if (dragged != Handle.NONE) change(from, true);
                return true;
        }
    }

    private Shape moved(float right, float down) {
        float percent = 100 * right / getWidth();
        switch (dragged) {
            case TOP: return from.withRowHeight(from.rowHeight(rows, screen) - down / rows, rows, screen);
            case BOTTOM: return from.withRaise(Math.round(from.raise - down / dp));
            case LEFT:
                if (from.kind == Kind.SPLIT) return from.withGap(Math.round(from.gap - 2 * percent));
                return narrowed(-percent, false);
            case RIGHT:
                if (from.kind == Kind.SPLIT) return from.withGap(Math.round(from.gap + 2 * percent));
                return narrowed(percent, true);
            default: return Math.abs(percent) < 15 ? from : from.withHand(from.hand, right < 0);
        }
    }

    /** An edge that is dragged inwards makes it a keyboard for one hand, and one that is dragged back to the end, for two. */
    private Shape narrowed(float wider, boolean left) {
        float hand = (from.kind == Kind.ONE_HAND ? from.hand : 100) + wider;
        return hand > 96 ? from.with(Kind.FULL) : from.withHand(Math.round(hand), left);
    }
}
