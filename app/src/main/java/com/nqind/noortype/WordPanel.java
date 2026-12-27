package com.nqind.noortype;

import android.content.Context;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;
import com.nqind.noortype.engine.SwipeKeyboard.WordStatus;
import java.util.LinkedHashSet;
import java.util.Set;

/** What a held word is about: its capitals, now and from now on, and whether the dictionary has it. */
final class WordPanel extends LinearLayout {
    interface Listener {
        /** Only here */
        void onWriteOnce(String word);

        /** From now on, and here, too, if it is there */
        void onWriteAlways(String word);

        void onLearn();

        void onNeverSuggest();

        void onWordDone();
    }

    private final Colors colors;
    private final Typeface typeface;

    /**
     * @param current the word that is in the text, if it is another one
     * @param written how the dictionary writes it, or would
     */
    WordPanel(Context context, Settings settings, Colors colors, String word, String current, String written, WordStatus status, Listener listener) {
        super(context);
        this.colors = colors;
        typeface = settings.typeface(context);
        setOrientation(VERTICAL);
        setBackgroundColor(colors.background);
        setClickable(true);

        TextView title = label(row(0.8f), "‹ " + word + ": " + KeyboardService.about(context, status), 18);
        title.setGravity(Gravity.CENTER_VERTICAL);
        title.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        title.setOnClickListener(v -> listener.onWordDone());

        LinearLayout heads = row(0.6f);
        label(heads, context.getString(R.string.just_once), 13);
        label(heads, context.getString(R.string.from_now_on), 13);
        for (String form : forms(word)) {
            LinearLayout row = row(1);
            button(row, form, form.equals(current), () -> listener.onWriteOnce(form));
            button(row, form, status.known && form.replace('\u2019', '\'').equals(written), () -> listener.onWriteAlways(form));
        }

        LinearLayout last = row(1);
        boolean exiled = status.known && status.score == 0;
        if (!status.known || status.points > 0 || exiled) {
            button(last, context.getString(exiled ? R.string.suggest_again : R.string.add_word), false, listener::onLearn);
        }
        if (!exiled) button(last, context.getString(R.string.exile), false, listener::onNeverSuggest);
    }

    /** "Word", "word" and "WORD", as far as they are different */
    private static Set<String> forms(String word) {
        // One by one, as the engine does it: the capital of ß would be two letters.
        StringBuilder lower = new StringBuilder(), upper = new StringBuilder();
        for (char c : word.toCharArray()) {
            lower.append(Character.toLowerCase(c));
            upper.append(Character.toUpperCase(c));
        }
        Set<String> all = new LinkedHashSet<>();
        all.add(upper.substring(0, 1) + lower.substring(1));
        all.add(lower.toString());
        all.add(upper.toString());
        return all;
    }

    private LinearLayout row(float height) {
        LinearLayout row = new LinearLayout(getContext());
        addView(row, new LayoutParams(LayoutParams.MATCH_PARENT, 0, height));
        return row;
    }

    private TextView label(LinearLayout row, String text, float size) {
        TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(size);
        view.setTypeface(typeface);
        view.setTextColor(colors.text);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine();
        int side = Math.round(12 * getResources().getDisplayMetrics().density);
        view.setPadding(side, 0, side, 0);
        row.addView(view, new LayoutParams(0, LayoutParams.MATCH_PARENT, 1));
        return view;
    }

    private void button(LinearLayout row, String text, boolean on, Runnable action) {
        PanelButton view = new PanelButton(getContext(), colors, text);
        view.setTypeface(typeface);
        view.setSingleLine();
        view.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        view.setOn(on);
        view.setOnClickListener(v -> action.run());
        row.addView(view, view.share());
    }
}
