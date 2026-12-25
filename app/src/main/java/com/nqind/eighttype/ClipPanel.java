package com.nqind.eighttype;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.function.Consumer;

/** Tapped, a text is inserted; held, it is pinned. */
final class ClipPanel extends ScrollView {
    private final Colors colors;
    private final Clips clips;
    private final Consumer<String> insert;
    private final LinearLayout list;

    ClipPanel(Context context, Colors colors, Clips clips, Consumer<String> insert) {
        super(context);
        this.colors = colors;
        this.clips = clips;
        this.insert = insert;
        setBackgroundColor(colors.background);
        setClickable(true);
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        addView(list);
        fill();
    }

    private void fill() {
        list.removeAllViews();
        List<String> pinned = clips.pinned(), recent = clips.recent();
        if (pinned.isEmpty() && recent.isEmpty()) {
            text(getContext().getString(R.string.no_clips), false);
            return;
        }
        for (String s : pinned) clip(s, true);
        for (String s : recent) clip(s, false);
        if (!recent.isEmpty()) {
            text(getContext().getString(R.string.clear_clips), true).setOnClickListener(v -> {
                clips.clear();
                fill();
            });
        }
    }

    private void clip(String s, boolean pinned) {
        TextView view = text((pinned ? "📌 " : "") + s.trim(), true);
        view.setMaxLines(3);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(Gravity.START);
        view.setOnClickListener(v -> insert.accept(s));
        view.setOnLongClickListener(v -> {
            clips.pin(s, !pinned);
            fill();
            return true;
        });
    }

    private TextView text(String s, boolean card) {
        float dp = getResources().getDisplayMetrics().density;
        TextView view = new TextView(getContext());
        view.setText(s);
        view.setTextSize(15);
        view.setTextColor(card ? colors.text : colors.hint | 0xb0000000);
        view.setGravity(Gravity.CENTER);
        int inside = Math.round(12 * dp), around = Math.round(4 * dp);
        view.setPadding(inside, inside, inside, inside);
        if (card) {
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(10 * dp);
            shape.setColor(colors.choice & 0xffffff | 0x60000000);
            view.setBackground(shape);
        }
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        place.setMargins(around, around, around, around);
        list.addView(view, place);
        return view;
    }
}
