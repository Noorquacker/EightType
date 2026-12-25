package com.nqind.eighttype;

import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.view.HapticFeedbackConstants;
import android.view.View;

/** What a key feels and sounds like. */
final class Feedback {
    private final Settings settings;
    private final Vibrator vibrator;
    private final AudioManager audio;

    Feedback(Context context, Settings settings) {
        this.settings = settings;
        vibrator = context.getSystemService(Vibrator.class);
        audio = context.getSystemService(AudioManager.class);
    }

    void press(View view) {
        vibrate(view, HapticFeedbackConstants.KEYBOARD_TAP);
        if (settings.sound) audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD);
    }

    void hold(View view) {
        vibrate(view, HapticFeedbackConstants.LONG_PRESS);
    }

    /** While a finger slides. */
    void tick(View view) {
        if (!settings.ticks) return;
        if (settings.vibration.equals("system")) view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
        else vibrate(view, HapticFeedbackConstants.CLOCK_TICK);
        if (settings.sound) audio.playSoundEffect(AudioManager.FX_KEYPRESS_STANDARD, 0.15f);
    }

    private void vibrate(View view, int systemEffect) {
        boolean light = settings.vibration.equals("light");
        if (settings.vibration.equals("off")) return;
        if (settings.vibration.equals("system")) view.performHapticFeedback(systemEffect);
        else if (Build.VERSION.SDK_INT >= 29) vibrator.vibrate(VibrationEffect.createPredefined(light ? VibrationEffect.EFFECT_TICK : VibrationEffect.EFFECT_HEAVY_CLICK));
        else if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createOneShot(light ? 8 : 20, VibrationEffect.DEFAULT_AMPLITUDE));
        else vibrator.vibrate(light ? 8 : 20);
    }
}
