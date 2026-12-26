package com.nqind.eighttype;

import android.content.Context;
import android.content.res.TypedArray;
import android.preference.Preference;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** A number, with `least`, `most`, `step` and `unit` as attributes. */
public final class SliderPreference extends Preference {
    private final int least, most, step;
    private final String unit;
    private int value;

    public SliderPreference(Context context, AttributeSet attributes) {
        super(context, attributes);
        least = attributes.getAttributeIntValue(null, "least", 0);
        most = attributes.getAttributeIntValue(null, "most", 100);
        step = attributes.getAttributeIntValue(null, "step", 10);
        String u = attributes.getAttributeValue(null, "unit");
        unit = u == null ? "" : " " + u;
    }

    @Override
    protected Object onGetDefaultValue(TypedArray attributes, int index) {
        return attributes.getInt(index, 0);
    }

    @Override
    protected void onSetInitialValue(boolean restore, Object usual) {
        value = restore ? getPersistedInt(least) : (Integer) usual;
        if (!restore) persistInt(value);
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        float dp = getContext().getResources().getDisplayMetrics().density;
        LinearLayout column = new LinearLayout(getContext());
        column.setOrientation(LinearLayout.VERTICAL);
        column.setPadding(Math.round(16 * dp), Math.round(12 * dp), Math.round(16 * dp), Math.round(12 * dp));
        TextView title = new TextView(getContext());
        title.setId(android.R.id.title);
        title.setTextAppearance(android.R.style.TextAppearance_DeviceDefault_Medium);
        SeekBar slider = new SeekBar(getContext());
        slider.setId(R.id.slider);
        slider.setPadding(Math.round(8 * dp), Math.round(10 * dp), Math.round(8 * dp), 0);
        column.addView(title);
        column.addView(slider);
        return column;
    }

    /** The list reuses views, also those of other sliders. */
    @Override
    protected void onBindView(View view) {
        TextView title = view.findViewById(android.R.id.title);
        SeekBar slider = view.findViewById(R.id.slider);
        slider.setOnSeekBarChangeListener(null);
        slider.setEnabled(isEnabled());
        title.setEnabled(isEnabled());
        slider.setMax((most - least) / step);
        slider.setProgress((value - least) / step);
        title.setText(getTitle() + ": " + value + unit);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean byUser) {
                if (!byUser) return;
                value = least + progress * step;
                title.setText(getTitle() + ": " + value + unit);
            }

            @Override
            public void onStartTrackingTouch(SeekBar bar) {}

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                persistInt(value);
            }
        });
    }
}
