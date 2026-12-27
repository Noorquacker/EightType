package com.nqind.noortype;

import android.content.Context;
import android.view.KeyEvent;
import android.widget.LinearLayout;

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
        PanelButton select = button(row, getContext().getString(R.string.select));
        select.setOnClickListener(v -> {
            selecting = !selecting;
            select.setOn(selecting);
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

    private PanelButton button(LinearLayout row, String label) {
        PanelButton view = new PanelButton(getContext(), colors, label);
        row.addView(view, view.share());
        return view;
    }
}
