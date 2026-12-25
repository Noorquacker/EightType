package com.nqind.eighttype;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Moving the cursor, selecting, copying. */
final class EditPanel extends LinearLayout {
    interface Listener {
        /** @param meta KeyEvent.META_* */
        void onEditKey(int code, int meta);

        /** @param action android.R.id.* of a menu for texts */
        void onEditAction(int action);
    }

    private final Colors colors;
    private final Listener listener;
    private boolean selecting;

    EditPanel(Context context, Colors colors, Listener listener) {
        super(context);
        this.colors = colors;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(colors.background);
        setClickable(true);
        LinearLayout row = row();
        action(row, R.string.undo, android.R.id.undo);
        action(row, R.string.redo, android.R.id.redo);
        action(row, R.string.select_all, android.R.id.selectAll);
        TextView select = button(row, getContext().getString(R.string.select));
        select.setOnClickListener(v -> {
            selecting = !selecting;
            color(select, selecting);
        });
        row = row();
        key(row, "⇤", KeyEvent.KEYCODE_MOVE_HOME, 0);
        key(row, "▲", KeyEvent.KEYCODE_DPAD_UP, 0);
        key(row, "⇥", KeyEvent.KEYCODE_MOVE_END, 0);
        action(row, R.string.cut, android.R.id.cut);
        row = row();
        key(row, "◀", KeyEvent.KEYCODE_DPAD_LEFT, 0);
        key(row, "▼", KeyEvent.KEYCODE_DPAD_DOWN, 0);
        key(row, "▶", KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        action(row, R.string.copy, android.R.id.copy);
        row = row();
        key(row, "◀◀", KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        key(row, "⌫", KeyEvent.KEYCODE_DEL, 0);
        key(row, "▶▶", KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON);
        action(row, R.string.paste, android.R.id.paste);
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(getContext());
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        return row;
    }

    private void key(LinearLayout row, String label, int code, int meta) {
        boolean moves = code != KeyEvent.KEYCODE_DEL;
        Repeating.set(button(row, label), () -> listener.onEditKey(code, meta | (selecting && moves ? KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON : 0)));
    }

    private void action(LinearLayout row, int label, int action) {
        button(row, getContext().getString(label)).setOnClickListener(v -> listener.onEditAction(action));
    }

    private TextView button(LinearLayout row, String label) {
        TextView view = new TextView(getContext());
        view.setText(label);
        view.setTextSize(16);
        view.setGravity(Gravity.CENTER);
        color(view, false);
        LayoutParams place = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        int around = Math.round(3 * getResources().getDisplayMetrics().density);
        place.setMargins(around, around, around, around);
        row.addView(view, place);
        return view;
    }

    private void color(TextView view, boolean on) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(10 * getResources().getDisplayMetrics().density);
        shape.setColor(on ? colors.accent : colors.choice & 0xffffff | 0x60000000);
        view.setBackground(shape);
        view.setTextColor(on ? 0xff202124 : colors.text);
        view.setSelected(on);
    }
}
