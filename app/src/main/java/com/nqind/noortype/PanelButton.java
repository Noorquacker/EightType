package com.nqind.noortype;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A word on a rounded shape, in the panels that take the place of the keys. */
final class PanelButton extends TextView {
    private final Colors colors;

    PanelButton(Context context, Colors colors, String label) {
        super(context);
        this.colors = colors;
        setText(label);
        setTextSize(16);
        setGravity(Gravity.CENTER);
        setOn(false);
    }

    void setOn(boolean on) {
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(10 * getResources().getDisplayMetrics().density);
        shape.setColor(on ? colors.accent : colors.choice & 0xffffff | 0x60000000);
        setBackground(shape);
        setTextColor(on ? 0xff202124 : colors.text);
        setSelected(on);
    }

    /** Its place in a row where all are as wide as each other */
    LinearLayout.LayoutParams share() {
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 1);
        int around = Math.round(3 * getResources().getDisplayMetrics().density);
        place.setMargins(around, around, around, around);
        return place;
    }
}
