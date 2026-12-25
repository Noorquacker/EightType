package com.nqind.eighttype;

import android.content.Context;
import android.content.res.ColorStateList;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Above the keys: a menu on the left, words in the middle, buttons on the right. */
final class TopBar extends LinearLayout {
    static final int HEIGHT = 48;  // dp

    private final Settings settings;
    private final Colors colors;
    private final HorizontalScrollView scroll;
    private final LinearLayout strip;
    private final int margin;

    TopBar(Context context, Settings settings, Colors colors) {
        super(context);
        this.settings = settings;
        this.colors = colors;
        margin = Math.round(12 * context.getResources().getDisplayMetrics().density);
        strip = new LinearLayout(context);
        scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.setFillViewport(true);
        scroll.addView(strip);
        addView(scroll, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
    }

    /** At one of the ends. */
    ImageView addButton(int icon, int description, boolean left, Runnable action) {
        ImageView view = icon(icon, description, action);
        addView(view, left ? 0 : getChildCount(), new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        return view;
    }

    void setOn(ImageView button, boolean on) {
        button.setImageTintList(ColorStateList.valueOf(on ? colors.accent : colors.text));
        button.setSelected(on);
    }

    void clear() {
        strip.removeAllViews();
        scroll.scrollTo(0, 0);
    }

    /** @param hold for a long press, or null */
    void add(String text, boolean strong, Runnable tap, Runnable hold) {
        strip.addView(word(text, strong, tap, hold), new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
    }

    /** One of a few that share the whole width. An empty text leaves its place free. */
    void addSlot(String text, boolean strong, Runnable tap, Runnable hold) {
        TextView view = word(text, strong, tap, hold);
        view.setPadding(0, 0, 0, 0);
        view.setEllipsize(TextUtils.TruncateAt.START);
        if (text.isEmpty()) view.setClickable(false);
        strip.addView(view, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
    }

    private TextView word(String text, boolean strong, Runnable tap, Runnable hold) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(18);
        view.setTypeface(settings.typeface(getContext()));
        view.setMaxLines(1);
        view.setTextColor(strong ? colors.text : colors.hint | 0xb0000000);
        view.setGravity(Gravity.CENTER);
        view.setPadding(margin, 0, margin, 0);
        view.setOnClickListener(v -> tap.run());
        if (hold != null) {
            view.setOnLongClickListener(v -> {
                hold.run();
                return true;
            });
        }
        return view;
    }

    private ImageView icon(int icon, int description, Runnable action) {
        ImageView view = new ImageView(getContext());
        view.setImageResource(icon);
        view.setImageTintList(ColorStateList.valueOf(colors.text));
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setContentDescription(getContext().getString(description));
        view.setPadding(margin, 0, margin, 0);
        view.setOnClickListener((View v) -> action.run());
        return view;
    }
}
