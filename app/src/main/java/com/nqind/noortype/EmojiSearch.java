package com.nqind.noortype;

import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.List;

/**
 * Above the keyboard: a field to search emoji in, and what was found. While it is there, the keyboard types into this field and not into
 * that of the app, with everything it can do: swiping, suggestions, backspace.
 */
final class EmojiSearch extends LinearLayout {
    interface Listener {
        void onFound(String emoji);

        void onSearchDone();
    }

    private static final int MOST = 40, ROW = 46;  // the latter in dp

    final InputConnection field = new Field();
    final EditorInfo info = new EditorInfo();
    private final Colors colors;
    private final Emoji emoji;
    private final Listener listener;
    private final TextView query;
    private final LinearLayout results;
    private final HorizontalScrollView scroll;
    /** In pixels */
    final int height;
    private String shown;
    private List<String> found;

    EmojiSearch(Context context, Settings settings, Colors colors, Emoji emoji, Listener listener) {
        super(context);
        this.colors = colors;
        this.emoji = emoji;
        this.listener = listener;
        info.inputType = InputType.TYPE_CLASS_TEXT;
        info.imeOptions = EditorInfo.IME_ACTION_SEARCH;
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        setOrientation(wide ? HORIZONTAL : VERTICAL);
        float dp = getResources().getDisplayMetrics().density;
        int row = Math.round(ROW * dp), side = Math.round(12 * dp);
        height = wide ? row : 2 * row;
        Typeface typeface = settings.typeface(context);

        LinearLayout top = new LinearLayout(context);
        ImageView back = new ImageView(context);
        back.setImageResource(R.drawable.back);
        back.setImageTintList(ColorStateList.valueOf(colors.letters));
        back.setScaleType(ImageView.ScaleType.CENTER);
        back.setContentDescription(context.getString(R.string.back));
        back.setOnClickListener(v -> listener.onSearchDone());
        top.addView(back, new LayoutParams(row, LayoutParams.MATCH_PARENT));
        query = new PanelButton(context, colors, "");
        query.setTypeface(typeface);
        query.setGravity(Gravity.CENTER_VERTICAL);
        query.setSingleLine();
        query.setEllipsize(TextUtils.TruncateAt.START);
        query.setPadding(side, 0, side, 0);
        LayoutParams place = new LayoutParams(0, LayoutParams.MATCH_PARENT, 1);
        place.setMargins(0, side / 3, side / 2, side / 3);
        top.addView(query, place);
        addView(top, wide ? new LayoutParams(0, row, 1) : new LayoutParams(LayoutParams.MATCH_PARENT, row));

        results = new LinearLayout(context);
        scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(results, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        addView(scroll, wide ? new LayoutParams(0, row, 2) : new LayoutParams(LayoutParams.MATCH_PARENT, row));
        show("");
    }

    /** What is in the field now. Without anything, there are the emoji used last. */
    void show(String text) {
        if (text.equals(shown)) return;
        shown = text;
        SpannableStringBuilder line = new SpannableStringBuilder(text).append('▏');
        line.setSpan(new ForegroundColorSpan(colors.accent), text.length(), line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if (text.isEmpty()) {
            String hint = getContext().getString(R.string.search_emoji);
            line.append(hint).setSpan(new ForegroundColorSpan(colors.hint), 1, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        query.setText(line);
        found = text.trim().isEmpty() ? emoji.recent() : emoji.find(text, true, MOST);
        results.removeAllViews();
        scroll.scrollTo(0, 0);
        if (found.isEmpty() && !text.trim().isEmpty()) {
            TextView none = add(getContext().getString(R.string.no_emoji, text.trim()), 14);
            none.setTextColor(colors.hint);
        }
        for (String s : found) add(s, 26).setOnClickListener(v -> listener.onFound(s));
    }

    /** The best one, or "" */
    String first() {
        return found.isEmpty() ? "" : found.get(0);
    }

    private TextView add(String text, float size) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(colors.text);
        view.setGravity(Gravity.CENTER);
        int side = Math.round(8 * getResources().getDisplayMetrics().density);
        view.setPadding(side, 0, side, 0);
        results.addView(view, new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));
        return view;
    }

    /** The cursor stays at its end. */
    private final class Field extends BaseInputConnection {
        Field() {
            super(EmojiSearch.this, true);
        }

        @Override
        public boolean sendKeyEvent(KeyEvent event) {
            return true;
        }
    }
}
