package com.nqind.noortype;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Tapped, an emoji is inserted; held, its skin tone can be chosen. */
final class EmojiPanel extends LinearLayout {
    interface Listener {
        void onEmoji(String emoji);

        void onEmojiBackspace();

        void onEmojiDone();

        void onEmojiSearch();
    }

    private static final int COLUMNS = 8;
    private static final int RECENT = -1;

    private final Colors colors;
    private final Emoji emoji;
    private final Listener listener;
    private final LinearLayout tabs;
    private final GridView grid;
    private final Page page = new Page();
    private int category;
    private boolean leaving;

    EmojiPanel(Context context, Colors colors, Emoji emoji, Listener listener) {
        super(context);
        this.colors = colors;
        this.emoji = emoji;
        this.listener = listener;
        setOrientation(VERTICAL);
        setBackgroundColor(colors.background);
        setClickable(true);

        int height = Math.round(44 * getResources().getDisplayMetrics().density);
        LinearLayout bar = new LinearLayout(context);
        TextView done = text("abc", 16);
        done.setOnClickListener(v -> listener.onEmojiDone());
        bar.addView(done, new LayoutParams(height * 5 / 4, height));
        ImageView search = new ImageView(context);
        search.setImageResource(R.drawable.search);
        search.setImageTintList(ColorStateList.valueOf(colors.text));
        search.setScaleType(ImageView.ScaleType.CENTER);
        search.setContentDescription(context.getString(R.string.search_emoji));
        search.setOnClickListener(v -> listener.onEmojiSearch());
        bar.addView(search, new LayoutParams(height, height));
        tabs = new LinearLayout(context);
        HorizontalScrollView scroll = new HorizontalScrollView(context);
        scroll.setHorizontalScrollBarEnabled(false);
        scroll.addView(tabs);
        bar.addView(scroll, new LayoutParams(0, height, 1));
        TextView backspace = text("⌫", 20);
        Repeating.set(backspace, listener::onEmojiBackspace);
        bar.addView(backspace, new LayoutParams(height * 5 / 4, height));

        grid = new GridView(context);
        grid.setNumColumns(COLUMNS);
        grid.setAdapter(page);
        addView(grid, new LayoutParams(LayoutParams.MATCH_PARENT, 0, 1));
        addView(bar);
        show(emoji.recent().isEmpty() ? 0 : RECENT);
    }

    /** From now on it is only to be seen: touches are for what is behind it. */
    void leave() {
        leaving = true;
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        return !leaving && super.dispatchTouchEvent(event);
    }

    private void show(int category) {
        this.category = category;
        page.set(category == RECENT ? emoji.recent() : emoji.categories.get(category).all());
        grid.setSelection(0);
        showTabs();
    }

    private void showTabs() {
        tabs.removeAllViews();
        tab("🕒", RECENT, getContext().getString(R.string.recent));
        for (int i = 0; i < emoji.categories.size(); ++i) {
            List<String> all = emoji.categories.get(i).all();
            if (!all.isEmpty()) tab(all.get(0), i, emoji.categories.get(i).name);
        }
    }

    private void tab(String text, int category, String name) {
        TextView view = text(text, 18);
        view.setContentDescription(name);
        view.setAlpha(category == this.category ? 1 : 0.45f);
        view.setOnClickListener(v -> show(category));
        addTab(view);
    }

    private void addTab(View view) {
        int size = Math.round(40 * getResources().getDisplayMetrics().density);
        tabs.addView(view, new LayoutParams(size, LayoutParams.MATCH_PARENT));
    }

    private void showTones(String base) {
        tabs.removeAllViews();
        for (int i = 0; i < Emoji.TONES; ++i) {
            int tone = i;
            TextView view = text(Emoji.toned(base, i), 22);
            view.setOnClickListener(v -> {
                emoji.setTone(tone);
                insert(Emoji.toned(base, tone));
                showTabs();
                page.notifyDataSetChanged();
            });
            addTab(view);
        }
    }

    private void insert(String s) {
        emoji.used(s);
        listener.onEmoji(s);
    }

    private TextView text(String s, float size) {
        TextView view = new TextView(getContext());
        view.setText(s);
        view.setTextSize(size);
        view.setTextColor(colors.text);
        view.setGravity(Gravity.CENTER);
        return view;
    }

    private final class Page extends BaseAdapter {
        private List<String> all = new ArrayList<>();

        void set(List<String> all) {
            this.all = all;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return all.size();
        }

        @Override
        public Object getItem(int position) {
            return all.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View old, ViewGroup parent) {
            TextView view = old != null ? (TextView) old : text("", 26);
            String base = all.get(position), shown = category == RECENT ? base : Emoji.toned(base, emoji.tone());
            view.setText(shown);
            int size = Math.round(6 * getResources().getDisplayMetrics().density);
            view.setPadding(0, size, 0, size);
            view.setOnClickListener(v -> insert(shown));
            view.setOnLongClickListener(v -> {
                if (category == RECENT || !Emoji.hasTones(base)) return false;
                showTones(base);
                return true;
            });
            return view;
        }
    }
}
