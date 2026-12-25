package com.nqind.eighttype;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.GridLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** The menu behind the button of the top bar. */
final class TilePanel extends ScrollView {
    private static final int COLUMNS = 4;
    private final Colors colors;
    private final GridLayout grid;

    TilePanel(Context context, Colors colors) {
        super(context);
        this.colors = colors;
        setBackgroundColor(colors.background);
        setClickable(true);
        grid = new GridLayout(context);
        grid.setColumnCount(COLUMNS);
        addView(grid);
    }

    void add(int icon, int label, boolean on, Runnable action) {
        float dp = getResources().getDisplayMetrics().density;
        TextView tile = new TextView(getContext());
        tile.setText(label);
        tile.setTextSize(12);
        tile.setGravity(Gravity.CENTER);
        tile.setTextColor(on ? 0xff202124 : colors.text);
        Drawable image = getContext().getDrawable(icon);
        image.setTintList(ColorStateList.valueOf(on ? 0xff202124 : colors.text));
        image.setBounds(0, 0, Math.round(28 * dp), Math.round(28 * dp));
        tile.setCompoundDrawables(null, image, null, null);
        tile.setCompoundDrawablePadding(Math.round(6 * dp));
        int inside = Math.round(14 * dp), around = Math.round(4 * dp);
        tile.setPadding(0, inside, 0, inside);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(12 * dp);
        shape.setColor(on ? colors.accent : colors.choice & 0xffffff | 0x60000000);
        tile.setBackground(shape);
        tile.setSelected(on);
        tile.setOnClickListener(v -> action.run());
        GridLayout.LayoutParams place = new GridLayout.LayoutParams(GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        place.width = 0;
        place.setMargins(around, around, around, around);
        grid.addView(tile, place);
    }
}
