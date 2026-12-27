package com.nqind.noortype;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import com.nqind.noortype.Theme.Kind;
import com.nqind.noortype.Theme.Part;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

/** Changes a theme of the user, with the keyboard above it. Everything is saved at once, as in the settings. */
public final class ThemeActivity extends Activity {
    static final String THEME = "theme";
    private static final int ALL_COLORS = 1, RENAME = 2, SHARE = 3, SAVE = 4, DELETE = 5;

    private String id;
    private Theme theme;
    private ThemePreview preview;
    private LinearLayout list;
    private AlertDialog dialog;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        id = state != null ? state.getString(THEME) : getIntent().getStringExtra(THEME);
        Settings settings = new Settings(this);
        theme = Themes.get(this, id, false, settings.accent);
        setTitle(theme.name);
        preview = new ThemePreview(this, settings, theme, true);
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.addView(list);
        boolean wide = getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        all.addView(preview, wide ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1) : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        all.addView(scroll, wide ? new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1) : new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        setContentView(all);
        fill();
    }

    /** It may have another name by now. */
    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putString(THEME, id);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        if (dialog != null) dialog.dismiss();
    }

    private void change(Theme next) {
        theme = next;
        preview.show(next);
        Themes.save(this, next);
    }

    private Theme with(Part part, int value) {
        return new Theme(theme.name, theme).set(part, value);
    }

    // One line for each part

    private void fill() {
        list.removeAllViews();
        for (Part p : Part.values()) {
            if (p == Part.BACKGROUND) title(R.string.part_group_background);
            else if (p == Part.KEY) title(R.string.part_group_keys);
            else if (p == Part.LETTERS) title(R.string.part_group_letters);
            else if (p == Part.RAINBOW) title(R.string.part_group_fingers);
            if (p.isColor()) addColor(p);
            else if (p.kind == Kind.NUMBER) addNumber(p);
            else addSwitch(p);
        }
    }

    private int dp(float size) {
        return Math.round(size * getResources().getDisplayMetrics().density);
    }

    private void title(int text) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(14);
        view.setTextColor(0xff7da7f0);
        view.setTypeface(null, Typeface.BOLD);
        view.setPadding(dp(16), dp(18), dp(16), dp(4));
        list.addView(view);
    }

    private TextView label(Part part) {
        TextView view = new TextView(this);
        view.setText(part.label);
        view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        return view;
    }

    private void addColor(Part part) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(9), dp(16), dp(9));
        row.addView(label(part), new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        TextView none = new TextView(this);
        none.setText(R.string.none);
        none.setPadding(0, 0, dp(12), 0);
        row.addView(none);
        View sample = new View(this);
        row.addView(sample, new LinearLayout.LayoutParams(dp(44), dp(30)));
        list.addView(row);
        Runnable show = () -> {
            int color = theme.get(part);
            none.setVisibility(color >>> 24 == 0 ? View.VISIBLE : View.INVISIBLE);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(dp(8));
            shape.setColor(color);
            shape.setStroke(dp(1), 0x80808080);
            sample.setBackground(shape);
        };
        show.run();
        row.setOnClickListener(v -> ask(part.label, new ColorPicker(this, theme.get(part), part.kind == Kind.SOLID, color -> preview(with(part, color))), show));
    }

    private Theme tried;  // while a dialog is open

    private void preview(Theme next) {
        tried = next;
        preview.show(next);
    }

    /** At the bottom, so that the keyboard can still be seen. What was tried is kept or not. */
    private void ask(int title, View view, Runnable done) {
        tried = null;
        dialog = new AlertDialog.Builder(this).setTitle(title).setView(view).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    if (tried != null) change(tried);
                    tried = null;
                    done.run();
                }).setOnDismissListener(d -> {
                    if (tried != null) preview.show(theme);
                    tried = null;
                }).create();
        Window window = dialog.getWindow();
        window.setGravity(Gravity.BOTTOM | Gravity.END);
        window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        dialog.show();
        if (getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE) window.setLayout(getResources().getDisplayMetrics().widthPixels / 2, WindowManager.LayoutParams.WRAP_CONTENT);
    }

    private void addNumber(Part part) {
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(dp(16), dp(9), dp(16), dp(9));
        column.addView(label(part));
        SeekBar slider = new SeekBar(this);
        slider.setContentDescription(getString(part.label));
        slider.setPadding(dp(8), dp(10), dp(8), 0);
        slider.setMax((part.most - part.least) / part.step);
        slider.setProgress((theme.get(part) - part.least) / part.step);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                if (byUser) preview.show(with(part, part.least + progress * part.step));
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                change(with(part, part.least + bar.getProgress() * part.step));
            }
        });
        column.addView(slider);
        list.addView(column);
    }

    private void addSwitch(Part part) {
        Switch view = new Switch(this);
        view.setText(part.label);
        view.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        view.setPadding(dp(16), dp(12), dp(16), dp(12));
        view.setChecked(theme.get(part) != 0);
        view.setOnCheckedChangeListener((v, on) -> change(with(part, on ? 1 : 0)));
        list.addView(view);
    }

    // The theme as a whole

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        menu.add(Menu.NONE, ALL_COLORS, Menu.NONE, R.string.all_colors);
        menu.add(Menu.NONE, RENAME, Menu.NONE, R.string.rename);
        menu.add(Menu.NONE, SHARE, Menu.NONE, R.string.share);
        menu.add(Menu.NONE, SAVE, Menu.NONE, R.string.save_theme);
        menu.add(Menu.NONE, DELETE, Menu.NONE, R.string.delete);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case ALL_COLORS:
                changeAll();
                return true;
            case RENAME:
                rename();
                return true;
            case SHARE:
                startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, theme.write()), null));
                return true;
            case SAVE:
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("text/plain").putExtra(Intent.EXTRA_TITLE, theme.name + ".txt"), SAVE);
                return true;
            case DELETE:
                dialog = new AlertDialog.Builder(this).setTitle(getString(R.string.delete_theme, theme.name)).setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton(R.string.delete, (d, which) -> {
                            Themes.delete(this, id);
                            finish();
                        }).show();
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void changeAll() {
        LinearLayout bars = new LinearLayout(this);
        bars.setOrientation(LinearLayout.VERTICAL);
        bars.setPadding(dp(16), dp(8), dp(16), 0);
        ColorPicker.Bar hue = new ColorPicker.Bar(this, getString(R.string.hue)), saturation = new ColorPicker.Bar(this, getString(R.string.saturation)), brightness = new ColorPicker.Bar(this, getString(R.string.brightness));
        hue.set(0.5f, 0xff00ffff, 0xff0000ff, 0xffff00ff, 0xffff0000, 0xffffff00, 0xff00ff00, 0xff00ffff);  // no change is in the middle
        saturation.set(0.5f, 0xff808080, 0xffc04040, 0xffff0000);
        brightness.set(0.5f, 0xff000000, 0xff808080, 0xffffffff);
        for (ColorPicker.Bar b : new ColorPicker.Bar[] {hue, saturation, brightness}) {
            b.whenChanged(() -> preview(Themes.changed(theme, (hue.value() - 0.5f) * 360, 2 * saturation.value(), 2 * brightness.value())));
            bars.addView(b);
        }
        ask(R.string.all_colors, bars, this::fill);
    }

    private void rename() {
        EditText field = new EditText(this);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setText(theme.name);
        field.selectAll();
        dialog = new AlertDialog.Builder(this).setTitle(R.string.rename).setView(ThemesActivity.framed(this, field)).setNegativeButton(android.R.string.cancel, null)
                .setPositiveButton(android.R.string.ok, (d, which) -> {
                    id = Themes.rename(this, id, field.getText().toString());
                    theme = Themes.get(this, id, false, "");
                    setTitle(theme.name);
                }).show();
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        String message = getString(R.string.done);
        try (OutputStream out = getContentResolver().openOutputStream(data.getData())) {
            out.write(theme.write().getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            message = e.getLocalizedMessage();
        }
        Toast.makeText(this, message, Toast.LENGTH_LONG).show();
    }
}
