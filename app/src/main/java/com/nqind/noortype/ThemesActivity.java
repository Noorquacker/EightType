package com.nqind.noortype;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** All themes, each as a small keyboard. A tap chooses one, for always or only for dark mode, and the pencil changes it, or a copy of it. */
public final class ThemesActivity extends Activity {
    static final String NIGHT = "night";
    private static final int FROM_TEXT = 1, FROM_FILE = 2;

    private LinearLayout list;
    private boolean night;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        night = getIntent().getBooleanExtra(NIGHT, false);
        setTitle(night ? R.string.night_theme : R.string.theme);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int side = Math.round(8 * getResources().getDisplayMetrics().density);
        list.setPadding(side, side, side, side);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        setContentView(scroll);
    }

    /** The editor may have changed something. */
    @Override
    protected void onResume() {
        super.onResume();
        fill();
    }

    private String chosen() {
        Settings settings = new Settings(this);
        return night ? settings.nightTheme : settings.theme;
    }

    private void choose(String id) {
        Settings.preferences(this).edit().putString(night ? Settings.NIGHT_THEME : Settings.THEME, id).apply();
        fill();
    }

    private void fill() {
        list.removeAllViews();
        Settings settings = new Settings(this);
        String chosen = chosen();
        if (night) {
            TextView same = label(getString(R.string.same_theme), chosen.isEmpty());
            same.setGravity(Gravity.CENTER);
            same.setBackground(frame(chosen.isEmpty()));
            same.setOnClickListener(v -> choose(""));
            LinearLayout row = row();
            row.addView(same, share());
        }
        List<String> all = new ArrayList<>(Themes.own(this));
        all.addAll(Arrays.asList(Themes.builtIn(this)));
        int columns = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE ? 3 : 2;
        LinearLayout row = null;
        for (int i = 0; i < all.size(); ++i) {
            if (i % columns == 0) row = row();
            row.addView(card(all.get(i), settings, all.get(i).equals(chosen)), share());
        }
        for (int i = all.size(); i % columns > 0; ++i) row.addView(new View(this), share());
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        list.addView(row);
        return row;
    }

    private LinearLayout.LayoutParams share() {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        int around = Math.round(6 * getResources().getDisplayMetrics().density);
        place.setMargins(around, around, around, around);
        return place;
    }

    private View card(String id, Settings settings, boolean chosen) {
        float dp = getResources().getDisplayMetrics().density;
        String title = Themes.title(this, id);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(frame(chosen));
        card.setClipToOutline(true);
        card.setContentDescription(title);
        card.setSelected(chosen);
        card.setOnClickListener(v -> choose(id));
        int edge = Math.round(3 * dp);
        card.setPadding(edge, edge, edge, edge);
        card.addView(new ThemePreview(this, settings, Themes.get(this, id, isNight(), settings.accent), false));
        LinearLayout line = new LinearLayout(this);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.addView(label(title, chosen), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        ImageButton edit = new ImageButton(this);
        edit.setImageResource(R.drawable.pencil);
        edit.setImageTintList(ColorStateList.valueOf(textColor()));
        edit.setBackground(null);
        edit.setContentDescription(getString(Themes.isOwn(id) ? R.string.edit_theme : R.string.copy_theme, title));
        edit.setOnClickListener(v -> edit(id));
        line.addView(edit, new LinearLayout.LayoutParams(Math.round(48 * dp), Math.round(48 * dp)));
        card.addView(line);
        return card;
    }

    private boolean isNight() {
        return night || Themes.isNight(this);
    }

    private TextView label(String text, boolean strong) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(14);
        view.setTextColor(textColor());
        if (strong) view.setTypeface(null, Typeface.BOLD);
        int side = Math.round(10 * getResources().getDisplayMetrics().density);
        view.setPadding(side, side, 0, side);
        return view;
    }

    private int textColor() {
        return Themes.isNight(this) ? 0xffe8eaed : 0xff202124;
    }

    private GradientDrawable frame(boolean chosen) {
        float dp = getResources().getDisplayMetrics().density;
        GradientDrawable frame = new GradientDrawable();
        frame.setCornerRadius(12 * dp);
        frame.setColor(0x18808080);
        frame.setStroke(Math.round(3 * dp), chosen ? 0xff7da7f0 : 0);
        return frame;
    }

    /** Those of the app stay as they are, so a copy is changed, and used from now on. */
    private void edit(String id) {
        String own = id;
        if (!Themes.isOwn(id)) {
            own = Themes.add(this, new Theme("", Themes.get(this, id, isNight(), new Settings(this).accent)));
            choose(own);
        }
        startActivity(new Intent(this, ThemeActivity.class).putExtra(ThemeActivity.THEME, own));
    }

    // From others

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, FROM_TEXT, Menu.NONE, R.string.add_theme_text);
        menu.add(Menu.NONE, FROM_FILE, Menu.NONE, R.string.add_theme_file);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == FROM_TEXT) askForText();
        else if (item.getItemId() == FROM_FILE) startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), FROM_FILE);
        else return super.onOptionsItemSelected(item);
        return true;
    }

    private void askForText() {
        EditText field = new EditText(this);
        field.setHint(R.string.paste_theme);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.setMaxLines(8);
        ClipData clip = getSystemService(ClipboardManager.class).getPrimaryClip();
        CharSequence copied = clip == null || clip.getItemCount() == 0 ? null : clip.getItemAt(0).getText();
        if (copied != null && Theme.read(copied.toString()) != null) field.setText(copied);
        new AlertDialog.Builder(this).setTitle(R.string.add_theme_text).setView(framed(this, field)).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(R.string.add, (dialog, which) -> add(field.getText().toString())).show();
    }

    /** With the room at both sides that dialogs leave for their titles */
    static View framed(Context context, View view) {
        FrameLayout frame = new FrameLayout(context);
        int side = Math.round(20 * context.getResources().getDisplayMetrics().density);
        frame.setPadding(side, side / 2, side, 0);
        frame.addView(view);
        return frame;
    }

    private void add(String text) {
        Theme theme = Theme.read(text);
        if (theme == null) Toast.makeText(this, R.string.no_theme, Toast.LENGTH_LONG).show();
        else choose(Themes.add(this, theme));
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        try (InputStream in = getContentResolver().openInputStream(data.getData())) {
            add(new String(Learned.readAll(in), StandardCharsets.UTF_8));
        } catch (IOException e) {
            Toast.makeText(this, e.getLocalizedMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
