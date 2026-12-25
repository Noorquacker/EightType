package com.nqind.eighttype;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import java.util.ArrayList;
import java.util.List;

/**
 * What was copied lately. It is only kept in memory, as it may be anything; what the user pins is saved. Texts that their app
 * calls sensitive, such as passwords, are left out.
 */
final class Clips implements ClipboardManager.OnPrimaryClipChangedListener {
    private static final int MOST = 30, LONGEST = 20000;
    private static final String SENSITIVE = "android.content.extra.IS_SENSITIVE";
    private static final String SEPARATOR = "\u001e";

    private final ClipboardManager clipboard;
    private final SharedPreferences saved;
    private final List<String> recent = new ArrayList<>(), pinned = new ArrayList<>();
    private boolean on;

    Clips(Context context) {
        clipboard = context.getSystemService(ClipboardManager.class);
        saved = context.getSharedPreferences("clips", Context.MODE_PRIVATE);
        for (String s : saved.getString("pinned", "").split(SEPARATOR)) if (!s.isEmpty()) pinned.add(s);
    }

    void setOn(boolean on) {
        if (this.on == on) return;
        this.on = on;
        if (on) {
            clipboard.addPrimaryClipChangedListener(this);
        } else {
            clipboard.removePrimaryClipChangedListener(this);
            recent.clear();
        }
    }

    @Override
    public void onPrimaryClipChanged() {
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        ClipDescription about = clip.getDescription();
        if (about != null && Build.VERSION.SDK_INT >= 24 && about.getExtras() != null && about.getExtras().getBoolean(SENSITIVE)) return;
        CharSequence text = clip.getItemAt(0).getText();
        if (text == null || text.toString().trim().isEmpty() || text.length() > LONGEST) return;
        String s = text.toString();
        recent.remove(s);
        recent.add(0, s);
        if (recent.size() > MOST) recent.remove(MOST);
    }

    List<String> pinned() {
        return new ArrayList<>(pinned);
    }

    List<String> recent() {
        List<String> out = new ArrayList<>(recent);
        out.removeAll(pinned);
        return out;
    }

    void pin(String text, boolean on) {
        pinned.remove(text);
        if (on) pinned.add(0, text);
        saved.edit().putString("pinned", String.join(SEPARATOR, pinned)).apply();
    }

    void clear() {
        recent.clear();
    }
}
