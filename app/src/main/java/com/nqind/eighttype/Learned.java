package com.nqind.eighttype;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import com.nqind.eighttype.engine.SwipeKeyboard;

/** The keyboard engine with everything it learned. There is one for the whole app, for the main thread. */
final class Learned {
    private static byte[] words;
    private static SwipeKeyboard keyboard;

    private Learned() {}

    static SwipeKeyboard keyboard(Context context) {
        if (keyboard != null) return keyboard;
        keyboard = new SwipeKeyboard(words(context));
        AtomicFile file = file(context);
        if (file.getBaseFile().exists()) {
            try {
                keyboard.load(file.readFully());
            } catch (IOException e) {
                Log.w("Learned", "what was learned is lost", e);
            }
        }
        return keyboard;
    }

    /** One that knows the same, but what it learns is lost. */
    static SwipeKeyboard privateKeyboard(Context context) {
        SwipeKeyboard copy = new SwipeKeyboard(words(context));
        copy.load(keyboard(context).save());
        return copy;
    }

    static void save(Context context) {
        AtomicFile file = file(context);
        FileOutputStream out = null;
        try {
            out = file.startWrite();
            out.write(keyboard(context).save());
            file.finishWrite(out);
        } catch (IOException e) {
            file.failWrite(out);
            Log.w("Learned", "cannot save what was learned", e);
        }
    }

    static byte[] readAll(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[1 << 16];
        for (int n; (n = in.read(buffer)) >= 0;) out.write(buffer, 0, n);
        return out.toByteArray();
    }

    private static byte[] words(Context context) {
        if (words != null) return words;
        try (InputStream in = context.getAssets().open("words.tsv")) {
            return words = readAll(in);
        } catch (IOException e) {
            throw new IllegalStateException("the word list is part of the app", e);
        }
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), "learned"));
    }
}
