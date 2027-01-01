package com.nqind.noortype;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.RectF;
import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.text.InputType;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Consumer;
import com.nqind.noortype.KeyboardView.Page;
import com.nqind.noortype.engine.SwipeKeyboard;
import com.nqind.noortype.engine.SwipeKeyboard.BackspaceStep;
import com.nqind.noortype.engine.SwipeKeyboard.Rating;
import com.nqind.noortype.engine.SwipeKeyboard.Shift;
import com.nqind.noortype.engine.SwipeKeyboard.Suggestion;

/**
 * Letters go to the engine. The word they make so far is the composing text of the field, until the space bar, a
 * punctuation mark or a pause ends it.
 */
public final class KeyboardService extends InputMethodService
        implements KeyboardView.Listener, FlowBar.Listener, EmojiPanel.Listener, EmojiSearch.Listener, EditPanel.Listener, Resizer.Listener,
        SharedPreferences.OnSharedPreferenceChangeListener {
    private static final int CONTEXT = 200, LINE = 2000, SHOWN = 6, SHOWN_WORDS = 15;
    private static final double RESTORABLE = 8;  // seconds
    private static final int NONE = -1;
    private static final String COMMA = "cv", PERIOD = "bnm";  // flicked down from these letters
    private static final String TOP_ROW = "qwertyuiop";  // flicked up for digits
    private static final float FLICK_ASIDE = 0.4f;  // of a key, how far flicks may be from a straight line
    private static final String EMOJIFY = "emojify";  // from x, instead of a mark
    private static final String PUNCTUATION = "?!'\"-:;@";  // on the period key

    private SwipeKeyboard incognito, keyboard;  // the latter is the former or that of Learned
    private int[] letters;
    private float[] bounds;
    private float width, keyWidth;

    private Settings settings;
    private Colors colors;
    private Clips clips;
    private Emoji emoji;
    private FrameLayout column;  // what is visible
    private LinearLayout line, body;  // the keyboard and what is next to it; the bar and the keys
    private LinearLayout beside;  // buttons, if it is for one hand
    private View below;
    private Shape shape;
    private float rowHeight;
    private Resizer resizer;  // in front of it all, or null
    private boolean compact;  // where the words are now; while the resizer is there, the settings may want something else already
    private int heightBefore;  // of the column, for the app: it only moves when the keyboard has its new size
    private TopBar bar;
    private FlowBar flow;  // in the bar or in the space bar; null for the other kinds of bars
    private ImageView peckButton;
    private FrameLayout area;  // of the keys, or a panel in front of them
    private KeyboardView keys;
    private View panel;
    private Blind blind;  // that the emoji come with, or null
    private EmojiSearch search;  // above it all, or null; see getCurrentInputConnection()
    private FlowBar.Column emojified;  // the word that emoji are shown for, or null

    private String before = "";  // the cursor, without the word being typed
    private Suggestion[] typed = {};  // what the strokes may stand for
    private Suggestion[] offered = {};  // for the last word
    private String lastWord = "";  // if the cursor is behind it, maybe with a space in between
    private String touchedBefore = "", touchedAfter = "";  // the parts of the word that the cursor was put on
    private String swiped;  // all of `before` when peck mode was entered right after a word that slide mode would put a space behind, or null
    private boolean strokesChanged, plain, secret;
    private boolean numeric;  // the field is for numbers
    // For web and mail addresses, where browsers also search: letters are pecked until the user swipes or switches that off.
    private boolean address;
    private boolean peckHere;  // in fields for addresses or numbers, whatever the setting says
    // Pressed while a finger was still busy with the word before
    private Shift nextShift;  // or null
    private final ArrayDeque<Runnable> waiting = new ArrayDeque<>();
    private int quote = NONE;  // the finger that may type an apostrophe outside of a word
    private float quoteX, quoteY;
    private float backspaceX, backspaceY;  // where it was pressed
    private boolean erased;  // since then
    private double now;
    private double wordEnds = Double.MAX_VALUE;  // when the next touch will belong to another word
    private boolean settling;  // see settleWords(): what is open changes, and the curve waits for the end of that
    private boolean capitals;  // at the start of sentences
    private boolean pecking;  // letters are taken as they are tapped, without corrections
    private boolean capitalNext;  // in the middle of a word that is pecked
    private String asked = "";  // the word that the bar shows all others for
    private FlowBar.Column askedColumn;  // where it is, if it can be changed
    private int lastPointer = NONE, choosing = NONE;  // the finger that is held down
    private boolean flicking;  // it was not held, but flicked
    private String[] choices;
    private int chosen;
    private String symbol;  // on the key that is held, null for a letter

    private static final class Deleted {
        final String text;
        final double time;

        Deleted(String text, double time) {
            this.text = text;
            this.time = time;
        }
    }

    private final ArrayDeque<Deleted> deleted = new ArrayDeque<>();
    private final Speed speed = new Speed();
    // The line that the speed is about: what is selected in it and what comes after that, how much of it `before` is too short for, and all
    // of it but the latter
    private String selected = "", after = "", knownLine = "";
    private int cutOff, lineLength;
    private final Strokes strokes = new Strokes();
    private Misreadings misreadings;  // null if they are not wanted
    private final ShiftTaps shiftTaps = new ShiftTaps();
    private boolean shiftTapped;  // so what it is now was not decided by the text before the cursor

    @Override
    public void onCreate() {
        super.onCreate();
        keyboard = Learned.keyboard(this);
        clips = new Clips(this);
        emoji = new Emoji(this);
        readSettings();
        Settings.preferences(this).registerOnSharedPreferenceChangeListener(this);
    }

    @Override
    public void onDestroy() {
        Settings.preferences(this).unregisterOnSharedPreferenceChangeListener(this);
        clips.setOn(false);
        super.onDestroy();  // calls onFinishInputView() if the keyboard is shown, which needs the engine
        if (incognito != null) incognito.close();
    }

    // Settings

    private void readSettings() {
        settings = new Settings(this);
        colors = new Colors(Themes.current(this, settings), settings);
        clips.setOn(settings.clipboard);
        if (!settings.misread) misreadings = null;
        else if (misreadings == null) misreadings = new Misreadings(Misreadings.file(this));
        if (misreadings != null && letters != null) misreadings.setLayout(letters, bounds, width);
    }

    /** Shows at once what is changed in the settings. */
    @Override
    public void onSharedPreferenceChanged(SharedPreferences all, String name) {
        if (Settings.PECK.equals(name) && all.getBoolean(name, false) == pecking) {  // see slide()
            readSettings();
            return;
        }
        if (Shape.isPart(name)) {
            settings = new Settings(this);
            if (keys == null) return;
            applyShape(settings.shape(getResources().getDisplayMetrics()));
            if (resizer == null) moveWords();
            return;
        }
        finishWord();
        readSettings();
        if (keys == null) return;
        Shift chosen = shiftTapped || keyboard.shift() == Shift.LOCK ? keyboard.shift() : null;
        if (!Settings.PECK.equals(name) && !Settings.AUTOSPACE.equals(name)) {
            closeSearch();
            setInputView(onCreateInputView());
        }
        if (!isInputViewShown()) return;
        start(search != null ? search.info : getCurrentInputEditorInfo());
        if (chosen != null && !plain) shift(chosen);
    }

    @Override
    public void onConfigurationChanged(Configuration configuration) {
        settings = new Settings(this);  // not everything is the same in landscape
        colors = new Colors(Themes.current(this, settings), settings);
        super.onConfigurationChanged(configuration);
    }

    @Override
    public boolean onEvaluateFullscreenMode() {
        return false;
    }

    @Override
    public View onCreateInputView() {
        bar = new TopBar(this, settings, colors, this);
        bar.addButton(R.drawable.menu, R.string.menu, true, () -> togglePanel(TilePanel.class));
        peckButton = bar.addButton(R.drawable.peck, R.string.peck, false, this::switchPecking);
        keys = new KeyboardView(this, this, settings, colors, new Feedback(this, settings));
        area = new FrameLayout(this);
        area.setClipChildren(false);
        area.addView(keys);
        compact = settings.compact;
        flow = compact ? new FlowBar(this, settings, colors, this) : bar.flow;
        if (compact) {
            bar.setVisibility(View.GONE);
            area.addView(flow, new FrameLayout.LayoutParams(0, 0));
        }
        panel = null;

        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setClipChildren(false);
        body.addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0));
        body.addView(area);
        beside = new LinearLayout(this);
        beside.setOrientation(LinearLayout.VERTICAL);
        beside.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams button = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.round(64 * getResources().getDisplayMetrics().density));
        beside.addView(bar.icon(R.drawable.to_side, R.string.other_side, () -> setShape(shape.withHand(shape.hand, !shape.left))), button);
        beside.addView(bar.icon(R.drawable.resize, R.string.full_width, () -> setShape(shape.with(Shape.Kind.FULL))), button);
        line = new LinearLayout(this);
        line.setClipChildren(false);
        line.addView(body, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1));
        line.addView(beside, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.MATCH_PARENT, 0));
        below = new View(this);
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        all.setClipChildren(false);
        all.addView(line, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        all.addView(below, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0));
        column = new FrameLayout(this);
        column.setBackground(new Fabric(colors));
        column.setClipChildren(false);
        column.addView(all, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT));
        resizer = null;
        // The choices of a long press reach above it.
        FrameLayout root = new FrameLayout(this);
        root.setClipChildren(false);
        root.addView(column, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM));
        applyShape(settings.shape(getResources().getDisplayMetrics()));
        return root;
    }

    // Its shape

    private void applyShape(Shape to) {
        shape = to;
        DisplayMetrics screen = getResources().getDisplayMetrics();
        rowHeight = to.rowHeight(settings.rows, screen);
        boolean one = to.kind == Shape.Kind.ONE_HAND;
        ((LinearLayout.LayoutParams) body.getLayoutParams()).weight = one ? to.hand : 100;
        ((LinearLayout.LayoutParams) beside.getLayoutParams()).weight = one ? 100 - to.hand : 0;
        beside.setVisibility(one ? View.VISIBLE : View.GONE);
        beside.getChildAt(0).setScaleX(to.left ? 1 : -1);
        if (line.indexOfChild(beside) != (to.left ? 1 : 0)) {
            line.removeView(beside);
            line.addView(beside, to.left ? 1 : 0);
        }
        bar.getLayoutParams().height = bar.height(screen, rowHeight);
        below.getLayoutParams().height = Math.round(to.raise * screen.density);
        keys.setSize(rowHeight, to.gapPart(), settings.arc ? to.thumb() : 0);
        leaveRoom(search == null ? 0 : search.height);
        for (View v : new View[] {body, beside, bar, below}) v.requestLayout();
    }

    /** From now on. It comes back as a change of the settings. */
    private void setShape(Shape to) {
        to.write(Settings.preferences(this));
    }

    private void toggleShape(Shape.Kind kind) {
        closePanel();
        setShape(shape.with(shape.kind == kind ? Shape.Kind.FULL : kind));
    }

    /** Between the space bar and the top bar, if the layout wants them elsewhere now. */
    private void moveWords() {
        if (settings.compact == compact) return;
        finishWord();
        setInputView(onCreateInputView());
        if (isInputViewShown()) start(getCurrentInputEditorInfo());
    }

    private void openResizer() {
        endSearch();
        finishWord();
        closePanel();
        heightBefore = column.getHeight();
        resizer = new Resizer(this, colors, shape, settings.rows, this);
        column.addView(resizer, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // Or the window would change with every movement
        ((View) column.getParent()).setMinimumHeight(getResources().getDisplayMetrics().heightPixels * 4 / 5);
    }

    private void closeResizer() {
        if (resizer == null) return;
        column.removeView(resizer);
        resizer = null;
        ((View) column.getParent()).setMinimumHeight(0);
    }

    @Override
    public void onShape(Shape shape, boolean done) {
        applyShape(shape);
        if (done) setShape(shape);
    }

    @Override
    public void onResized() {
        closeResizer();
        moveWords();
    }

    /** Two rows for choices. @param used what is there already, or a wide screen would be too low */
    private void leaveRoom(int used) {
        FrameLayout.LayoutParams place = (FrameLayout.LayoutParams) column.getLayoutParams();
        place.topMargin = Math.max(Math.round(2 * rowHeight) - used, 0);
        column.setLayoutParams(place);
    }

    @Override
    public void onComputeInsets(Insets insets) {
        super.onComputeInsets(insets);
        if (column == null || !isInputViewShown()) return;
        int[] at = new int[2];
        column.getLocationInWindow(at);
        insets.contentTopInsets = insets.visibleTopInsets = at[1];
        if (resizer != null) insets.contentTopInsets += column.getHeight() - heightBefore;
        insets.touchableInsets = Insets.TOUCHABLE_INSETS_VISIBLE;
    }

    @Override
    public void onStartInputView(EditorInfo info, boolean restarting) {
        super.onStartInputView(info, restarting);
        closeSearch();
        if (!restarting) peckHere = true;
        start(info);
    }

    private void start(EditorInfo info) {
        now = System.currentTimeMillis() / 1000.0;
        int type = info.inputType & InputType.TYPE_MASK_CLASS, variation = info.inputType & InputType.TYPE_MASK_VARIATION;
        boolean text = type == InputType.TYPE_CLASS_TEXT;
        // Nothing here is made of words.
        plain = text && (variation == InputType.TYPE_TEXT_VARIATION_PASSWORD || variation == InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                || variation == InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD);
        address = text && (variation == InputType.TYPE_TEXT_VARIATION_URI
                || variation == InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS || variation == InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS);
        useKeyboard((info.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0);
        endChoices();
        closePanel();
        closeResizer();
        numeric = !text && type != InputType.TYPE_NULL;
        setPecking(peckFirst() ? peckHere : settings.peck);
        boolean wanted = (info.inputType & (InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT)) != 0;
        capitals = !address && search == null && (settings.capitals.equals("always") && text || settings.capitals.equals("field") && wanted);
        keyboard.setWriting(capitals, curlyQuotes());
        int action = info.imeOptions & EditorInfo.IME_MASK_ACTION;
        boolean newLine = action == EditorInfo.IME_ACTION_NONE || action == EditorInfo.IME_ACTION_UNSPECIFIED || (info.imeOptions & EditorInfo.IME_FLAG_NO_ENTER_ACTION) != 0;
        CharSequence label = info.actionLabel != null ? info.actionLabel : getTextForImeAction(action);
        keys.setEnter(newLine ? R.drawable.enter : action == EditorInfo.IME_ACTION_SEARCH ? R.drawable.search : action == EditorInfo.IME_ACTION_SEND ? R.drawable.send : 0, label);
        keys.show(numeric ? Page.SYMBOLS : Page.LETTERS);
        keyboard.setShift(Shift.NONE);
        startOver();
    }

    private boolean curlyQuotes() {
        return settings.curlyQuotes && !address;
    }

    /** What is typed in secret must not be remembered, so it goes to a keyboard of its own. */
    private void useKeyboard(boolean privately) {
        secret |= privately;
        if (secret && incognito == null) incognito = Learned.privateKeyboard(this);
        keyboard = secret ? incognito : Learned.keyboard(this);
        if (letters != null) keyboard.setLayout(letters, bounds, width);
        keyboard.setPauses(settings.autospace && !settings.conventional, settings.pause);
        keyboard.setConventional(settings.conventional);
        keyboard.setWriting(capitals, curlyQuotes());
    }

    @Override
    public void onFinishInputView(boolean finishing) {
        super.onFinishInputView(finishing);
        closeSearch();
        finishWord();
        keys.rest();
        speed.close();
        if (misreadings != null) misreadings.forget();
        secret = false;
        if (incognito != null) {
            incognito.close();
            incognito = null;
            keyboard = Learned.keyboard(this);
        }
        Learned.save(this);
    }

    @Override
    public void onUpdateSelection(int oldStart, int oldEnd, int start, int end, int composingStart, int composingEnd) {
        super.onUpdateSelection(oldStart, oldEnd, start, end, composingStart, composingEnd);
        if (keys == null) return;  // not shown yet, and the field is read once it is
        // This is late, so what the field says now is compared, not what it said then.
        InputConnection field = getCurrentInputConnection();
        CharSequence text = field == null ? null : field.getTextBeforeCursor(CONTEXT, 0);
        if (text == null) return;
        String known = before + composing();
        if (known.length() < 20 ? known.contentEquals(text) : text.toString().endsWith(tail(known, 20))) return;
        startOver();
    }

    /** The cursor is somewhere else. */
    private void startOver() {
        closeWord();
        keys.hideEmoji();
        keyboard.clear();
        strokes.next();
        typed = offered = new Suggestion[0];
        lastWord = asked = "";
        deleted.clear();
        capitalNext = false;
        strokesChanged = false;
        nextShift = null;
        waiting.clear();
        InputConnection field = getCurrentInputConnection();
        if (field != null) field.finishComposingText();
        CharSequence text = field == null || plain ? null : field.getTextBeforeCursor(LINE, 0);
        cutOff = 0;
        before = cut(text == null ? "" : text.toString());
        tellBefore();
        if (plain) keyboard.setShift(Shift.NONE);  // a password is no sentence
        keyboard.resetSpacing();
        CharSequence rest = field == null || plain ? null : field.getTextAfterCursor(LINE, 0);
        after = rest == null ? "" : rest.toString();
        if (after.indexOf('\n') >= 0) after = after.substring(0, after.indexOf('\n'));
        CharSequence marked = field == null || plain ? null : field.getSelectedText(0);
        selected = marked == null ? "" : marked.toString();
        Characters.Word word = Characters.lastWord(before);
        touchedBefore = word == null ? "" : before.substring(word.start);
        touchedAfter = word != null && word.emoji ? "" : after.substring(0, Characters.endOfLetters(after));
        swiped = null;
        findLine();
        show();
    }

    /** To the engine. Only shift itself, or another field, ends capitals only. */
    private void tellBefore() {
        boolean locked = keyboard.shift() == Shift.LOCK;
        shiftTapped = false;
        keyboard.setTextBefore(before, now);
        if (locked) keyboard.setShift(Shift.LOCK);
    }

    private static String tail(String text, int length) {
        return text.substring(Math.max(text.length() - length, 0));
    }

    /** For `before`, which gets longer. */
    private String cut(String text) {
        int extra = text.length() - CONTEXT;
        if (extra <= 0) return text;
        int start = text.lastIndexOf('\n', extra - 1) + 1;
        cutOff = text.codePointCount(start, extra) + (start == 0 ? cutOff : 0);
        return text.substring(extra);
    }

    // The text. `before` changes before the field does, which may answer with onUpdateSelection at once.

    private String composing() {
        return typed.length == 0 ? "" : (keyboard.needsSpace(before, typed[0].text) ? " " : "") + typed[0].text;
    }

    private void apply(SwipeKeyboard.Edit edit) {
        InputConnection field = getCurrentInputConnection();
        if (field == null) return;
        before = cut(before.substring(0, before.length() - edit.remove) + edit.insert);
        selected = "";
        field.beginBatchEdit();
        if (edit.remove > 0) field.deleteSurroundingText(edit.remove, 0);
        field.commitText(edit.insert, 1);
        field.endBatchEdit();
    }

    /** Removes the end of the text before the cursor. */
    private void remove(int length) {
        if (length == 0) return;
        String gone = before.substring(before.length() - length);
        deleted.addLast(new Deleted(gone, now));
        before = before.substring(0, before.length() - length);
        if (gone.indexOf('\n') >= 0 && search == null) speed.join(lengthOf(wholeLine()));
        keyboard.resetSpacing();
        InputConnection field = getCurrentInputConnection();
        if (field != null) field.deleteSurroundingText(length, 0);
    }

    // Words

    private void update() {
        Suggestion[] all = keyboard.suggestions(SHOWN, now);
        // What is tapped after John' is an ending, and no word that could be misspelled. The last one is without capitals of its own.
        if (afterApostrophe()) for (Suggestion s : all) if (s.literal) all = new Suggestion[] {s};
        if (search != null) literalFirst(all);
        show(all);
    }

    /** For a search, tapped letters may be the beginning of any word. */
    private static void literalFirst(Suggestion[] all) {
        for (int i = all.length - 1; i > 0; --i) {
            if (!all[i].literal) continue;
            Suggestion typed = all[i];
            System.arraycopy(all, 0, all, 1, i);
            all[0] = typed;
            return;
        }
    }

    private void show(Suggestion[] suggestions) {
        typed = suggestions;
        if (typed.length > 0) selected = "";
        InputConnection field = getCurrentInputConnection();
        if (field != null) field.setComposingText(composing(), 1);
        show();
    }

    private void finishWord() {
        settleWords(true);
        if (typed.length > 0) choose(typed[0].text);
        else if (!keyboard.isTouching()) forgetStrokes();
    }

    /** Without pauses, the open word may be several. They are done one by one, so that each has its own suggestions. */
    private void settleWords(boolean all) {
        // Where nothing is learned, the engine forgets all strokes after the first word.
        if (!settings.conventional || pecking || search != null || afterApostrophe()) return;
        settling = true;
        int left = 0;
        while (typed.length > 0 && typed[0].text.indexOf(' ') > 0) {
            String first = typed[0].text.substring(0, typed[0].text.indexOf(' '));
            boolean known = strokes.count() == keyboard.strokeCount();  // otherwise there were long presses
            int later = keyboard.settleWord(all, now);
            if (later == 0) break;
            left = later;
            List<Object> rest = known ? strokes.takeLast(later) : new ArrayList<>();
            if (!known) strokes.next();
            update();
            choose(first);
            for (Object stroke : rest) strokes.putBack(stroke);
            update();
        }
        settling = false;
        if (left == 0) return;
        keys.nextWord(left);
        showCurve();
    }

    /** Taps have none, and what was swiped is the first one if the open word is several. */
    private void showCurve() {
        if (settling) return;
        String text = typed.length > 0 && !pecking ? typed[0].text : "";
        int space = settings.conventional ? text.indexOf(' ') : -1;
        keys.showWord(space < 0 ? text : text.substring(0, space));
    }

    /** What the open word is to be instead. If that only changes the last one of several, the others stay as they are. */
    private void chooseOpen(String text) {
        String open = typed.length > 0 ? typed[0].text : "";
        int last = open.lastIndexOf(' ') + 1;
        if (settings.conventional && last > 0 && text.startsWith(open.substring(0, last)) && text.indexOf(' ', last) < 0) {
            settleWords(true);
            if (typed.length > 0 && typed[0].text.equals(open.substring(last))) text = text.substring(last);
        }
        choose(text);
    }

    /** Or strokes that mean nothing would spoil all that follows. */
    private void forgetStrokes() {
        keyboard.nextWord();
        strokes.next();
        if (keys != null) keys.forgetStrokes();
    }

    private boolean afterApostrophe() {
        int at = before.length() - 1;
        return at > 0 && "'\u2019".indexOf(before.charAt(at)) >= 0 && Character.isLetter(before.charAt(at - 1));
    }

    private boolean recording() {
        return misreadings != null && !secret && search == null;
    }

    private void choose(String text) {
        if (recording()) {
            if (pecking) misreadings.addOther(text, now);
            else misreadings.add(typed, text, strokes, now);
        }
        strokes.next();
        String pecked = pecking && typed.length > 0 ? typed[0].text : "";
        offered = typed;
        typed = new Suggestion[0];
        touchedBefore = touchedAfter = "";
        boolean ending = afterApostrophe();
        apply(keyboard.insertWord(before, text));  // takes the place of the composing text
        if (pecking) keyboard.resetSpacing();  // nothing comes after it that is not pecked
        if (ending || search != null || address && !pecked.isEmpty()) {  // nothing to learn from
            keyboard.clear();
            tellBefore();
        } else if (!pecked.isEmpty()) {
            keyboard.commitPecked(pecked, text, now);
        } else {
            keyboard.commit(text, now);
        }
        shiftTapped = false;
        lastWord = ending ? "" : text;
        deleted.clear();
        show();
    }

    private void chooseInstead(String text) {
        InputConnection field = getCurrentInputConnection();
        String space = before.endsWith(" ") ? " " : "";
        if (field == null || lastWord.isEmpty() || !before.endsWith(lastWord + space)) return;
        int length = lastWord.length() + space.length();
        before = before.substring(0, before.length() - length) + text + space;
        if (recording()) misreadings.replace(lastWord, text);
        keyboard.replaceLast(text, now);
        lastWord = text;
        field.beginBatchEdit();
        field.deleteSurroundingText(length, 0);
        field.commitText(text + space, 1);
        field.endBatchEdit();
        show();
    }

    private void changeTouched(String text) {
        InputConnection field = getCurrentInputConnection();
        if (field == null) return;
        int start = touchedBefore.length(), end = touchedAfter.length();
        after = after.substring(end);
        if (recording()) misreadings.replace(touchedBefore + touchedAfter, text);
        keyboard.replace(touchedBefore + touchedAfter, text, 0, now);
        touchedBefore = text;
        touchedAfter = "";
        before = before.substring(0, before.length() - start);
        String insert = keyboard.insertWord(before, text).insert;  // the next word gets a space
        if (pecking) keyboard.resetSpacing();
        before = cut(before + insert);
        tellBefore();
        field.beginBatchEdit();
        field.deleteSurroundingText(start, end);
        field.commitText(insert, 1);
        field.endBatchEdit();
        show();
    }

    private void show() {
        if (keys == null) return;
        showSpeed();
        if (search != null) search.show(before + composing());
        showShift();
        showCurve();
        bar.setOn(peckButton, pecking || plain);
        bar.clear();
        bar.setFlowing(asked.isEmpty() || plain);
        if (flow != null && (asked.isEmpty() || plain)) showFlow();
        if (plain) return;
        if (!asked.isEmpty()) {
            showOthers();
        } else if (flow != null) {
            return;
        } else if (settings.bar.equals("slots")) {
            showSlots();
        } else if (typed.length > 0) {
            for (Suggestion s : typed) offer(s.text, true, () -> chooseOpen(s.text));
            for (String s : keyboard.completions(3, now)) offer(s, false, () -> choose(s));
        } else {
            if (!lastWord.isEmpty()) {
                String last = lastWord.substring(lastWord.lastIndexOf(' ') + 1);
                offer(last, true, () -> hold(last));
                for (Suggestion s : offered) if (!s.text.equals(lastWord)) offer(s.text, false, () -> chooseInstead(s.text));
            } else {
                String touched = touchedBefore + touchedAfter;
                for (String s : keyboard.suggestionsFor(touched, 0)) if (!s.equals(touched)) offer(s, false, () -> changeTouched(s));
            }
            if (settings.phrases) for (String s : keyboard.nextPhrases(3)) offer(s + " …", true, () -> choose(s));
        }
    }

    /** The capital letter is used up as soon as a word is begun; what is pressed after that is about the next one. */
    private void showShift() {
        keys.setShift(shownShift());
    }

    private Shift shownShift() {
        if (nextShift != null) return nextShift;
        if (capitalNext) return Shift.NEXT;
        boolean begun = typed.length > 0 || !pecking && !plain && keyboard.isTouching();
        return begun && keyboard.shift() == Shift.NEXT ? Shift.NONE : keyboard.shift();
    }

    // The flowing text

    private void showFlow() {
        FlowBar.Column open = null;
        if (typed.length > 0) {
            List<String> others = new ArrayList<>();
            for (int i = 1; i < typed.length; ++i) others.add(typed[i].text);
            others.addAll(Math.min(2, others.size()), Arrays.asList(keyboard.completions(3, now)));
            if (others.size() < 2) others.addAll(Arrays.asList(keyboard.suggestionsFor(typed[0].text, 0)));
            open = new FlowBar.Column(FlowBar.Column.Kind.OPEN, before.length(), before.length(), typed[0].text, "", others, 0);
        }
        boolean gap = !plain && keyboard.needsSpace(before, typed.length > 0 ? typed[0].text : "a");
        boolean inside = typed.length == 0 && !touchedAfter.isEmpty();  // the cursor is in a word
        flow.show(plain ? new ArrayList<>() : columns(), open, gap, inside ? touchedBefore.length() : -1);
        flow.setLetters(typed.length > 0 ? keyboard.letters()[0] : 0, 0);
    }

    /** The last words before the cursor, of its paragraph, with all that is between them. */
    private List<FlowBar.Column> columns() {
        List<FlowBar.Column> all = new ArrayList<>();
        int at = before.length(), line = before.lastIndexOf('\n') + 1;
        List<Characters.Word> words = Characters.words(before.substring(line));
        for (int i = words.size() - 1; at > line && all.size() < SHOWN_WORDS; --i) {
            // What comes before the first word is behind an empty one.
            int start = i < 0 ? line : line + words.get(i).start, end = i < 0 ? line : line + words.get(i).end;
            String after = before.substring(end, at);
            String word = before.substring(start, end) + (at == before.length() && after.isEmpty() ? touchedAfter : "");
            int later = 0;
            for (FlowBar.Column c : all) if (c.word.equalsIgnoreCase(word)) ++later;
            List<String> others = word.isEmpty() ? new ArrayList<>() : Arrays.asList(keyboard.suggestionsFor(word, later));
            all.add(0, new FlowBar.Column(FlowBar.Column.Kind.DONE, start, end, word, after, others, later));
            at = start;
        }
        return all;
    }

    @Override
    public void onChoose(FlowBar.Column column, String text) {
        closeWord();
        now = System.currentTimeMillis() / 1000.0;
        touched(now);
        asked = "";
        if (column.kind != FlowBar.Column.Kind.DONE) chooseOpen(text);
        else if (column.end == before.length() && !touchedAfter.isEmpty()) changeTouched(text);
        else change(column, text);
    }

    /** A word further back. The one that is open stays open. */
    private void change(FlowBar.Column column, String text) {
        InputConnection field = getCurrentInputConnection();
        if (field == null || column.end > before.length() || !before.substring(column.start, column.end).equals(column.word)) return;
        String tail = before.substring(column.end);
        int length = before.length() - column.start;
        before = before.substring(0, column.start) + text + tail;
        if (recording()) misreadings.replace(column.word, text);
        keyboard.replace(column.word, text, column.later, now);
        if (tail.trim().isEmpty() && lastWord.equals(column.word)) lastWord = text;
        touchedBefore = "";
        field.beginBatchEdit();
        field.deleteSurroundingText(length, 0);  // not the word that is composed
        field.commitText(text + tail, 1);  // takes its place
        if (typed.length > 0) field.setComposingText(composing(), 1);
        field.endBatchEdit();
        show();
    }

    @Override
    public void onTap(FlowBar.Column column) {
        closeWord();
        FlowBar.Column settled = settle(column);
        if (settled == null) return;
        asked = settled.word;
        askedColumn = settled;
        show();
    }

    @Override
    public boolean onHold(FlowBar.Column column) {
        FlowBar.Column settled = isWord(column.word) && search == null ? settle(column) : null;
        if (settled == null) return false;
        openWord(settled.word, settled.word, before.substring(0, settled.start), s -> onChoose(settled, s));
        return true;
    }

    /** Where the word is once the open one is done, too. Null if it is not there any more. */
    private FlowBar.Column settle(FlowBar.Column column) {
        now = System.currentTimeMillis() / 1000.0;
        String finished = typed.length > 0 ? typed[0].text : "";
        finishWord();
        List<FlowBar.Column> all = columns();
        if (column.kind == FlowBar.Column.Kind.OPEN) return all.isEmpty() ? null : all.get(all.size() - 1);
        int later = column.later;
        for (String word : finished.split(" ")) if (word.equalsIgnoreCase(column.word)) ++later;
        for (FlowBar.Column c : all) if (c.later == later && c.word.equalsIgnoreCase(column.word)) return c;
        return null;
    }

    private static boolean isWord(String text) {
        return text.chars().anyMatch(Character::isLetter);
    }

    // Typing speed

    private void touched(double time) {
        if (!plain && search == null) speed.touch(time);
    }

    private String wholeLine() {
        return before.substring(before.lastIndexOf('\n') + 1) + composing() + selected + after;
    }

    /** In characters, 0 if it is blank */
    private int lengthOf(String line) {
        int more = before.indexOf('\n') < 0 ? cutOff : 0;
        return more == 0 && line.trim().isEmpty() ? 0 : more + line.codePointCount(0, line.length());
    }

    /** The cursor was put somewhere, maybe only elsewhere in the same line. */
    private void findLine() {
        if (search != null) return;
        String known = knownLine, found = wholeLine();
        int length = lengthOf(found);
        // Of a long one, not the same part may be cut off.
        if (length != lineLength || !known.endsWith(found) && !found.endsWith(known)) speed.moveTo(length);
    }

    private void showSpeed() {
        if (!plain && search == null) {
            knownLine = wholeLine();
            speed.write(lineLength = lengthOf(knownLine));
        }
        if (settings.speed) keys.showSpeed(speed.wordsPerMinute(), speed.seconds());
    }

    /** Like the original: another word, the word, and one that it may become. */
    private void showSlots() {
        if (typed.length > 0) {
            String[] longer = keyboard.completions(1, now);
            slot(typed.length > 1 ? typed[1].text : "", false, this::chooseOpen);
            slot(typed[0].text, true, this::chooseOpen);
            slot(longer.length > 0 ? longer[0] : typed.length > 2 ? typed[2].text : "", false, this::chooseOpen);
            return;
        }
        String[] others = {"", ""};
        int found = 0;
        for (Suggestion s : offered) if (found < 2 && !lastWord.isEmpty() && !s.text.equals(lastWord)) others[found++] = s.text;
        if (!lastWord.isEmpty()) {
            slot(others[0], false, this::chooseInstead);
            slot(lastWord.substring(lastWord.lastIndexOf(' ') + 1), true, this::ask);
            slot(others[1], false, this::chooseInstead);
        } else if (settings.phrases) {
            String[] next = keyboard.nextPhrases(3);
            for (int i : new int[] {1, 0, 2}) {
                String text = i < next.length ? next[i] : "";
                bar.addSlot(text, i == 0, () -> tapped(() -> choose(text)), null);  // it is not in the text yet
            }
        }
    }

    private void slot(String text, boolean strong, Consumer<String> action) {
        bar.addSlot(text, strong, () -> tapped(() -> action.accept(text)), text.isEmpty() || text.contains(" ") ? null : () -> hold(text));
    }

    /** Tapped, it is taken; held, it has a menu. */
    private void offer(String text, boolean strong, Runnable action) {
        bar.add(text, strong, () -> tapped(action), text.contains(" ") ? null : () -> hold(text));
    }

    private void tapped(Runnable action) {
        now = System.currentTimeMillis() / 1000.0;
        touched(now);
        action.run();
    }

    // A word that is tapped: all that it could be instead

    private void ask(String word) {
        asked = word;
        askedColumn = null;
        show();
    }

    private void showOthers() {
        bar.add("‹ " + asked, true, () -> ask(""), null);
        FlowBar.Column column = askedColumn;
        if (column != null) {
            for (String s : column.others()) bar.add(s, false, () -> onChoose(column, s), null);
            return;
        }
        for (Suggestion s : offered) {
            if (s.text.equals(lastWord)) continue;
            bar.add(s.text, false, () -> tapped(() -> {
                asked = "";
                chooseInstead(s.text);
            }), null);
        }
    }

    // A word that is held: its capitals, and the dictionary

    /** In a bar without the text: this one, or what it is offered instead of. */
    private void hold(String word) {
        now = System.currentTimeMillis() / 1000.0;
        finishWord();
        boolean touched = lastWord.isEmpty();
        String there = touched ? touchedBefore : lastWord;
        String first = lastWord.endsWith(" " + word) ? lastWord.substring(0, lastWord.length() - word.length()) : "";  // of two words
        String current = touched ? touchedBefore + touchedAfter : lastWord.substring(first.length());
        openWord(word, current, before.substring(0, Math.max(before.lastIndexOf(there), 0)) + first, s -> {
            if (!touched) chooseInstead(first + s);
            else if (!current.isEmpty()) changeTouched(s);
        });
    }

    /**
     * @param current what is in the text, which may be another word that this one is offered instead of
     * @param take puts it into the text, in place of that
     */
    private void openWord(String word, String current, String textBefore, Consumer<String> take) {
        String written = keyboard.writtenAs(word, textBefore);
        openPanel(new WordPanel(this, settings, colors, word, current, written, keyboard.wordStatus(word), new WordPanel.Listener() {
            @Override
            public void onWriteOnce(String form) {
                closePanel();
                now = System.currentTimeMillis() / 1000.0;
                if (!form.equals(current)) take.accept(form);
            }

            @Override
            public void onWriteAlways(String form) {
                keyboard.rateWord(Rating.LEARN, form);
                if (form.equalsIgnoreCase(current)) onWriteOnce(form);
                else closePanel();
            }

            @Override
            public void onLearn() {
                keyboard.rateWord(Rating.LEARN, written);
                closePanel();
            }

            @Override
            public void onNeverSuggest() {
                keyboard.rateWord(Rating.NEVER_SUGGEST, word);
                closePanel();
            }

            @Override
            public void onWordDone() {
                closePanel();
            }
        }));
    }

    /** The text is not what it was when the word was held. */
    private void closeWord() {
        if (panel instanceof WordPanel) closePanel();
    }

    static String about(Context context, SwipeKeyboard.WordStatus status) {
        return !status.known ? context.getString(R.string.unknown) : status.points > 0 ? context.getString(R.string.on_probation, status.points)
                : status.score == 0 ? context.getString(R.string.exiled) : context.getString(R.string.rated, Math.round(100 * status.score));
    }

    // Panels

    private void openPanel(View view) {
        endSearch();
        keys.hideEmoji();
        finishWord();
        closePanel();
        ask("");
        view.setClipToOutline(true);  // around it nothing is clipped, for the choices of a long press
        // Without the bar there has to be another way back.
        if (compact && (view instanceof ClipPanel || view instanceof EditPanel)) view = withDone(view);
        panel = view;
        area.addView(view, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, keys.getHeight()));
        if (view instanceof EmojiPanel && settings.blind) {
            blind = new Blind(view, keys.getWidth(), keys.getHeight());
            blind.down(this::hideKeys);
        } else {
            hideKeys();
        }
    }

    /** Behind a panel */
    private void hideKeys() {
        keys.setVisibility(View.INVISIBLE);
        placeFlow();
    }

    private View withDone(View panel) {
        LinearLayout all = new LinearLayout(this);
        all.setOrientation(LinearLayout.VERTICAL);
        all.addView(panel, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1));
        TextView done = new TextView(this);
        done.setText("abc");
        done.setTextSize(16);
        done.setGravity(Gravity.CENTER);
        done.setTextColor(colors.text);
        done.setBackgroundColor(colors.background);
        done.setOnClickListener(v -> closePanel());
        all.addView(done, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Math.round(44 * getResources().getDisplayMetrics().density)));
        return all;
    }

    private void closePanel() {
        View old = panel;
        Blind up = blind;
        blind = null;
        panel = null;
        keys.setVisibility(View.VISIBLE);
        placeFlow();
        if (old == null) return;
        FrameLayout from = area;  // this may be another one when it is up
        if (up == null) {
            from.removeView(old);
            return;
        }
        ((EmojiPanel) old).leave();
        up.up(() -> from.removeView(old));
    }

    private void togglePanel(Class<? extends View> type) {
        if (type.isInstance(panel)) {
            closePanel();
            return;
        }
        if (type == EmojiPanel.class) {
            openPanel(new EmojiPanel(this, colors, emoji, this));
        } else if (type == ClipPanel.class) {
            openPanel(new ClipPanel(this, colors, clips, this::insert));
        } else if (type == EditPanel.class) {
            openPanel(new EditPanel(this, colors, this));
        } else {
            openPanel(tiles());
        }
    }

    private TilePanel tiles() {
        TilePanel tiles = new TilePanel(this, colors);
        tiles.add(R.drawable.autospace, R.string.autospace, settings.autospace, () -> Settings.set(this, Settings.AUTOSPACE, !settings.autospace));
        tiles.add(R.drawable.peck, R.string.peck_button, pecking || plain, () -> {
            closePanel();
            switchPecking();
        });
        tiles.add(R.drawable.emoji, R.string.emoji, false, () -> togglePanel(EmojiPanel.class));
        tiles.add(R.drawable.clipboard, R.string.clipboard, false, () -> togglePanel(ClipPanel.class));
        tiles.add(R.drawable.edit, R.string.edit, false, () -> togglePanel(EditPanel.class));
        tiles.add(R.drawable.private_mode, R.string.private_mode, secret, () -> {
            closePanel();
            switchPrivate();
        });
        tiles.add(R.drawable.speed, R.string.speed_button, settings.speed, () -> Settings.set(this, Settings.SPEED, !settings.speed));
        tiles.add(R.drawable.compact, R.string.compact_button, settings.compactWanted, () -> Settings.set(this, Settings.COMPACT, !settings.compactWanted));
        tiles.add(R.drawable.one_hand, R.string.one_hand, shape.kind == Shape.Kind.ONE_HAND, () -> toggleShape(Shape.Kind.ONE_HAND));
        tiles.add(R.drawable.split, R.string.split, shape.kind == Shape.Kind.SPLIT, () -> toggleShape(Shape.Kind.SPLIT));
        tiles.add(R.drawable.resize, R.string.resize, false, this::openResizer);
        tiles.add(R.drawable.words, R.string.my_words, false, () -> open(WordsActivity.class));
        tiles.add(R.drawable.settings, R.string.settings, false, () -> open(SettingsActivity.class));
        tiles.add(R.drawable.keyboard, R.string.other_keyboard, false, () -> getSystemService(InputMethodManager.class).showInputMethodPicker());
        if (compact) tiles.add(R.drawable.back, R.string.back, false, this::closePanel);
        return tiles;
    }

    private void open(Class<?> activity) {
        closePanel();
        startActivity(new Intent(this, activity).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
    }

    private void switchPrivate() {
        finishWord();
        secret = !secret;
        useKeyboard(false);
        startOver();
        if (!pecking) goOn();
    }

    /** After an emoji or a change of how words are typed: the next one gets its space. */
    private void goOn() {
        if (!settings.autospace || Characters.lastWord(before) == null) return;
        keyboard.expectSpace();
        show();
    }

    /** Any text that is not typed. */
    private void insert(String text) {
        now = System.currentTimeMillis() / 1000.0;
        apply(new SwipeKeyboard.Edit(0, text));
        if (!plain && search == null) {
            if (text.indexOf('\n') >= 0) speed.moveTo(lengthOf(wholeLine()));
            else speed.paste(text.codePointCount(0, text.length()));
        }
        keyboard.resetSpacing();
        tellBefore();
        lastWord = "";
        show();
    }

    @Override
    public List<String> recentEmoji() {
        emojified = null;
        return emoji.recent();
    }

    @Override
    public void onQuickEmoji(String text, double time) {
        now = time;
        FlowBar.Column word = emojified;
        emojified = null;
        waiting.add(() -> {
            finishWord();
            emoji.used(text);
            if (word == null) onEmoji(text);
            else putEmoji(word, text);
        });
        strokesDone();
    }

    /** What to show for the last word, once the finger is far enough below x. False if it is not, or this is something else. */
    private boolean emojify(int pointer) {
        if (!markBelow(pointer).equals(EMOJIFY) || !isFlicked(pointer)) return false;
        float x = strokes.start(pointer)[0];
        keyboard.cancel(pointer);
        strokes.cancel(pointer);
        strokesDone();
        if (keyboard.isTouching()) return true;  // a word is not done yet
        finishWord();
        List<FlowBar.Column> all = columns();
        FlowBar.Column last = all.isEmpty() ? null : all.get(all.size() - 1);
        if (last == null || !isWord(last.word)) {
            keys.showEmoji(pointer, x, recentEmoji(), getString(R.string.no_recent), true, now);
            return true;
        }
        emojified = last;
        List<String> found = emoji.find(last.word, false, QuickEmoji.MOST);
        keys.showEmoji(pointer, x, found, getString(R.string.no_emoji, last.word), false, now);
        return true;
    }

    /** In place of a word. There is nothing to learn from that. */
    private void putEmoji(FlowBar.Column word, String text) {
        InputConnection field = getCurrentInputConnection();
        boolean inside = word.end == before.length();  // or right behind it
        String there = word.end > before.length() ? "" : before.substring(word.start, word.end) + (inside ? touchedAfter : "");
        if (field == null || !there.equals(word.word)) return;
        String tail = before.substring(word.end);
        int length = before.length() - word.start, after = inside ? touchedAfter.length() : 0;
        before = before.substring(0, word.start) + text + tail;
        this.after = this.after.substring(after);
        field.beginBatchEdit();
        field.deleteSurroundingText(length, after);
        field.commitText(text + tail, 1);
        field.endBatchEdit();
        keyboard.resetSpacing();
        tellBefore();
        if (tail.isEmpty() && settings.autospace && !pecking) keyboard.expectSpace();
        lastWord = touchedBefore = touchedAfter = "";
        offered = new Suggestion[0];
        show();
    }

    // Searching emoji: until that is over, all that is typed goes there.

    @Override
    public InputConnection getCurrentInputConnection() {
        return search != null ? search.field : super.getCurrentInputConnection();
    }

    @Override
    public void onEmojiSearch() {
        closePanel();
        finishWord();
        search = new EmojiSearch(this, settings, colors, emoji, this);
        body.addView(search, 0);
        leaveRoom(search.height);
        start(search.info);
    }

    @Override
    public void onFound(String text) {
        endSearch();
        now = System.currentTimeMillis() / 1000.0;
        emoji.used(text);
        onEmoji(text);
    }

    @Override
    public void onSearchDone() {
        endSearch();
        if (!pecking) goOn();
    }

    /** And back to the field of the app */
    private void endSearch() {
        if (search == null) return;
        closeSearch();
        start(getCurrentInputEditorInfo());
    }

    /** What is in there was only for the search. */
    private void closeSearch() {
        if (search == null) return;
        typed = new Suggestion[0];
        waiting.clear();
        body.removeView(search);
        leaveRoom(0);
        search = null;
    }

    @Override
    public void onEmoji(String text) {
        // Like a word of its own, but several belong together.
        char last = before.isEmpty() ? ' ' : before.charAt(before.length() - 1);
        boolean apart = settings.autospace && !plain && !pecking && (Character.isLetterOrDigit(last) || ".,!?".indexOf(last) >= 0);
        insert(apart ? " " + text : text);
        if (!pecking) goOn();
    }

    @Override
    public void onEmojiBackspace() {
        now = System.currentTimeMillis() / 1000.0;
        delete(false);
    }

    @Override
    public void onEmojiDone() {
        closePanel();
    }

    @Override
    public void onEditKey(int code, int meta) {
        InputConnection field = getCurrentInputConnection();
        if (field == null) return;
        long time = SystemClock.uptimeMillis();
        for (int action : new int[] {KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) {
            field.sendKeyEvent(new KeyEvent(time, time, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0,
                    KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE));
        }
    }

    @Override
    public void onEditAction(int action) {
        InputConnection field = getCurrentInputConnection();
        if (field != null) field.performContextMenuAction(action);
    }

    // Keys

    @Override
    public void onLayout(int[] letters, float[] bounds, float width, float keyWidth) {
        this.letters = letters;
        this.bounds = bounds;
        this.width = width;
        this.keyWidth = keyWidth;
        keyboard.setLayout(letters, bounds, width);
        if (misreadings != null) misreadings.setLayout(letters, bounds, width);
        if (compact) keys.post(this::placeFlow);  // this may be in the middle of a layout
    }

    /** Over the space bar */
    private void placeFlow() {
        RectF at = keys.getVisibility() == View.VISIBLE && compact ? keys.wordBounds() : null;
        if (!compact) return;
        flow.setVisibility(at == null ? View.INVISIBLE : View.VISIBLE);
        if (at == null) return;
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(Math.round(at.width()), Math.round(at.height()));
        place.leftMargin = Math.round(at.left);
        place.topMargin = Math.round(at.top);
        flow.setLayoutParams(place);
    }

    @Override
    public boolean onFlick(float x, boolean up) {
        if (!plain) flow.flick(x - flow.getLeft(), up);
        return !plain;
    }

    @Override
    public boolean onHoldWord(float x) {
        return !plain && flow.hold(x - flow.getLeft());
    }

    @Override
    public void onMenu() {
        togglePanel(TilePanel.class);
    }

    @Override
    public void onLetters(KeyboardView.Action action, int pointer, float x, float y, double time) {
        now = time;
        if (pointer == choosing && action != KeyboardView.Action.DOWN) {
            if (action == KeyboardView.Action.MOVE) keys.choose(chosen = keyboard.moveChoice(x, y));
            else choose(pointer, action == KeyboardView.Action.UP);
            return;
        }
        if (action == KeyboardView.Action.DOWN) {
            endFlick();
            lastPointer = pointer;
            symbol = null;
            shiftTaps.interrupt();
        }
        if (action == KeyboardView.Action.DOWN || action == KeyboardView.Action.UP) touched(time);
        if (!asked.isEmpty()) ask("");
        if (action != KeyboardView.Action.DOWN && !strokes.isTouching(pointer)) {  // see endStrokes() and endFlick()
            if (action != KeyboardView.Action.MOVE) keyboard.cancel(pointer);
            strokesDone();
            return;
        }
        if (plain || pecking) {
            // The engine only gets to know where the finger is, for long presses, and never that it was lifted.
            if (action == KeyboardView.Action.DOWN) {
                keyboard.down(pointer, x, y, time);
                strokes.down(pointer, x, y, time);
            } else if (action == KeyboardView.Action.MOVE) {
                keyboard.move(pointer, x, y, time);
                double way = strokes.move(pointer, x, y, time);
                if (emojify(pointer) || startFlick(pointer, x, y)) return;
                if (!plain && way > keyWidth && flickOf(pointer).isEmpty()) slide(pointer);
            } else if (action == KeyboardView.Action.UP && isFlicked(pointer)) {
                typeFlick(pointer);
                return;
            } else if (action == KeyboardView.Action.UP && strokes.move(pointer, x, y, time) > keyWidth && !plain) {  // so it was no flick
                slide(pointer);
                onLetters(action, pointer, x, y, time);
                return;
            } else {
                keyboard.cancel(pointer);
                if (action == KeyboardView.Action.UP && !plain) strokes.up(pointer, x, y, time);
                else strokes.cancel(pointer);  // passwords are not kept
            }
            if (action == KeyboardView.Action.UP) typePlain(x, y);
            typeWaiting();
            return;
        }
        switch (action) {
            case DOWN:
                for (int p : strokes.touching()) if (isFlicked(p)) typeFlick(p);
                if (!waiting.isEmpty()) endStrokes(time);
                if (settings.autospace && keyboard.startsNewWord(x, y, time)) {
                    finishWord();
                } else if (settings.autospace && keyboard.firstWordDone(x, y, time)) {
                    strokes.next();  // there is no telling which of them belong to which word
                    update();
                    finishWord();
                    update();
                }
                quote = keys.letterOf(pointer) == '\'' && typed.length == 0 && !keyboard.isTouching() ? pointer : NONE;
                quoteX = x;
                quoteY = y;
                keyboard.down(pointer, x, y, time);
                strokes.down(pointer, x, y, time);
                showShift();
                break;
            case MOVE:
                keyboard.move(pointer, x, y, time);
                strokes.move(pointer, x, y, time);
                if (emojify(pointer) || startFlick(pointer, x, y)) return;
                break;
            case UP:
                if (isFlicked(pointer)) {
                    typeFlick(pointer);
                    return;
                }
                strokes.up(pointer, x, y, time);
                if (pointer == quote && typed.length == 0 && Math.hypot(x - quoteX, y - quoteY) < keyWidth * 0.4f) {
                    keyboard.cancel(pointer);
                    if (!keyboard.isTouching()) {
                        typeSymbol("'");
                        strokesDone();
                        return;
                    }
                }
                keyboard.up(pointer, x, y, time);
                if (settings.autospace && keyboard.startedNewWord()) {
                    Object last = strokes.takeLast();
                    finishWord();
                    strokes.putBack(last);
                }
                strokesChanged = true;
                break;
            case CANCEL:
                keyboard.cancel(pointer);
                strokes.cancel(pointer);
                break;
        }
        strokesDone();
    }

    // Marks that are flicked, as in Nintype 2

    /** What the finger stands for if it goes on straight down, or "". */
    private String markBelow(int pointer) {
        if (!settings.flicks && !settings.emojify || plain || numeric || !strokes.goesStraight(pointer, false, keyWidth * FLICK_ASIDE)) return "";
        float[] start = strokes.start(pointer);
        int key = keyAt(start[0], start[1]);
        if (key >= 0 && letters[key] == 'x') return settings.emojify && !address && search == null ? EMOJIFY : "";
        return key < 0 || !settings.flicks ? "" : COMMA.indexOf(letters[key]) >= 0 ? "," : PERIOD.indexOf(letters[key]) >= 0 ? "." : "";
    }

    /** The digit and the symbols above a letter of the top row. Nothing else is there, so no swipe goes that way. */
    private String marksAbove(int pointer) {
        if (!strokes.goesStraight(pointer, true, keyWidth * FLICK_ASIDE)) return "";
        float[] start = strokes.start(pointer);
        int key = keyAt(start[0], start[1]), column = key < 0 ? -1 : TOP_ROW.indexOf(letters[key]);
        return column < 0 ? "" : SwipeKeyboard.topRowSymbols(column);
    }

    /** The first one is what the flick stands for, the others are next to it. */
    private String flickOf(int pointer) {
        String above = marksAbove(pointer);
        return above.isEmpty() ? markBelow(pointer) : above;
    }

    /** Whether the finger left the key that way. */
    private boolean isFlicked(int pointer) {
        if (flickOf(pointer).isEmpty()) return false;
        float[] start = strokes.start(pointer), end = strokes.end(pointer);
        int key = keyAt(start[0], start[1]);
        float top = bounds[4 * key + 1], bottom = bounds[4 * key + 3], down = end[1] - start[1];
        return Math.abs(down) > (bottom - top) / 2 && (down > 0 ? end[1] > bottom : end[1] < top);
    }

    /** The finger is still down: shows what is there to choose from. */
    private boolean startFlick(int pointer, float x, float y) {
        if (!isFlicked(pointer)) return false;
        float[] start = strokes.start(pointer);
        int key = keyAt(start[0], start[1]);
        boolean down = y > start[1];
        return startFlick(pointer, (bounds[4 * key] + bounds[4 * key + 2]) / 2, (bounds[4 * key + 1] + bounds[4 * key + 3]) / 2, down, down ? 0 : letters[key], flickOf(pointer), x, y);
    }

    /** @param letter of the key, or 0 if it has nothing else to offer @return false if another finger chooses already */
    private boolean startFlick(int pointer, float keyX, float keyY, boolean down, int letter, String marks, float x, float y) {
        if (choosing != NONE) return false;
        showChoices(pointer, keyboard.startFlick(keyX, keyY, down, letter, marks, x, y), marks.substring(0, 1));
        flicking = true;
        return true;
    }

    /** What is pressed next comes after it. */
    private void endFlick() {
        if (flicking) choose(choosing, true);
    }

    /** It was so fast that there is nothing to show. */
    private void typeFlick(int pointer) {
        if (emojify(pointer)) return;
        String mark = flickOf(pointer).substring(0, 1);
        keyboard.cancel(pointer);
        strokes.cancel(pointer);
        waiting.add(() -> typeSymbol(mark));
        strokesDone();
    }

    /** -1 for none */
    private int keyAt(float x, float y) {
        for (int i = 0; i < letters.length; ++i) {
            if (letters[i] > ' ' && x >= bounds[4 * i] && y >= bounds[4 * i + 1] && x < bounds[4 * i + 2] && y < bounds[4 * i + 3]) return i;
        }
        return -1;
    }

    /** From a key that is no letter. Its finger comes to onChoice() from now on. */
    @Override
    public boolean onFlickedKey(int pointer, float keyX, float keyY, boolean down, String mark, float x, float y, double time) {
        now = time;
        shiftTaps.interrupt();
        return !plain && !numeric && startFlick(pointer, keyX, keyY, down, 0, mark, x, y);
    }

    @Override
    public void onChoice(KeyboardView.Action action, int pointer, float x, float y, double time) {
        if (pointer == choosing) onLetters(action, pointer, x, y, time);
    }

    @Override
    public boolean onMark(String mark) {
        if (plain || numeric) return false;
        waiting.add(() -> typeSymbol(mark));
        strokesDone();
        return true;
    }

    @Override
    public void onSymbol(KeyboardView.Action action, int pointer, String text, float x, float y, double time) {
        now = time;
        if (action == KeyboardView.Action.DOWN || action == KeyboardView.Action.UP) touched(time);
        if (pointer == choosing && action != KeyboardView.Action.DOWN) {
            onLetters(action, pointer, x, y, time);
            return;
        }
        // As above, the engine only measures how long it is held.
        if (action == KeyboardView.Action.DOWN) {
            endFlick();
            lastPointer = pointer;
            symbol = text;
            shiftTaps.interrupt();
            keyboard.down(pointer, x, y, time);
        } else if (action == KeyboardView.Action.MOVE) {
            keyboard.move(pointer, x, y, time);
        } else {
            keyboard.cancel(pointer);
            if (action == KeyboardView.Action.UP) waiting.add(text.equals(" ") ? this::space : () -> typeSymbol(text));
            strokesDone();
        }
    }

    /** The next word begins, with a mark before it, and a finger is still down from the last one. */
    private void endStrokes(double time) {
        strokes.liftAll(keyboard, time);
        strokesChanged = true;
        strokesDone();
    }

    private void strokesDone() {
        if (keyboard.isTouching()) return;  // there is more to come
        if (strokesChanged) {
            strokesChanged = false;
            settling = settings.conventional;
            update();
            settling = false;
            settleWords(false);
            showCurve();
            float needed = keyboard.pauseNeeded();
            wordEnds = needed < 0 ? Double.MAX_VALUE : now + needed;
        }
        if (nextShift != null) shift(nextShift);
        typeWaiting();
    }

    private void typeWaiting() {
        while (!waiting.isEmpty() && !keyboard.isTouching()) waiting.poll().run();
    }

    // Long press

    private void startChoices() {
        String own = symbol != null ? symbol : String.valueOf(keys.letterOf(lastPointer));
        int column = TOP_ROW.indexOf(own);
        String above = own.equals(".") ? compact || settings.arc && shape.thumb() != 0 ? PUNCTUATION.replace("!", "!,") : PUNCTUATION : column >= 0 && !settings.numberRow ? SwipeKeyboard.topRowSymbols(column) : "";
        String[] all = keyboard.startChoices(lastPointer, own.charAt(0), above);
        if (all.length > 1) showChoices(lastPointer, all, own);  // otherwise there is only the key itself
    }

    private void showChoices(int pointer, String[] all, String first) {
        strokes.cancel(pointer);
        choices = all;
        choosing = pointer;
        chosen = Arrays.asList(choices).indexOf(first);
        keys.choose(chosen);
        keys.showChoices(pointer, choices, keyboard.choiceBounds());
    }

    private void endChoices() {
        if (choosing != NONE) keyboard.cancel(choosing);
        choosing = NONE;
        flicking = false;
        keys.hideChoices();
    }

    private void choose(int pointer, boolean meant) {
        String choice = meant && chosen >= 0 ? choices[chosen] : "";
        String rest = choice;  // what the engine does not type
        if (choice.isEmpty() || plain || pecking || symbol != null) keyboard.cancel(pointer);
        else rest = keyboard.finishChoice(pointer, now);
        endChoices();
        if (rest.isEmpty()) {
            strokesChanged |= !choice.isEmpty();
            strokesDone();
        } else if (Character.isLetter(rest.charAt(0))) {
            typePlain(rest.charAt(0));
        } else {
            String mark = rest;
            waiting.add(() -> typeSymbol(mark));
            strokesDone();
        }
    }

    private void typePlain(char letter) {
        if (pecking && !plain) {
            peck(letter);
            return;
        }
        getCurrentInputConnection().commitText(String.valueOf(keyboard.shift() == Shift.NONE ? letter : Character.toUpperCase(letter)), 1);
        if (keyboard.shift() == Shift.NEXT) keyboard.setShift(Shift.NONE);
        show();
    }

    // Pecking. The word is composed like any other, but the engine does not hear of it before it is done.

    /** What is pecked stays as it is, without any spaces: right after a word, it goes on with that. In slide mode, the next word is apart. */
    private void switchPecking() {
        if (plain) {  // say why not, until the next key
            bar.clear();
            bar.setFlowing(false);
            bar.add(getString(R.string.peck_password), false, this::show, null);
            return;
        }
        boolean capital = capitalNext;
        finishWord();
        if (capital) shift(Shift.NEXT);
        String apart = !pecking && keyboard.needsSpace(before, "a") ? before : null;
        if (peckFirst()) {  // only here
            setPecking(peckHere = !pecking);
            keyboard.resetSpacing();
        } else {
            Settings.set(this, Settings.PECK, !pecking);  // and then onSharedPreferenceChanged()
        }
        swiped = apart;
        if (!pecking) goOn();
        show();
    }

    /** Otherwise backspace would delete a whole phone number at once. */
    private boolean peckFirst() {
        return address || numeric;
    }

    private void setPecking(boolean on) {
        pecking = on;
        keys.setPecking(on || plain);
        strokes.clear();
    }

    /** Who slides over the keys wants slide mode, as in Nintype. What was pecked right before belongs to the same word. */
    private void slide(int pointer) {
        strokes.takeAway(keyboard);
        if (typed.length > 0) {
            boolean known = strokes.count() == typed[0].text.length();  // otherwise there were long presses
            if (known) strokes.tell(keyboard, true);
            // Without pauses, the dictionary would put spaces into what was pecked.
            if (!known || settings.conventional || settings.autospace && strokes.startsNewWord(keyboard, pointer)) {
                keyboard.clear();
                finishWord();
            }
        }
        strokes.tell(keyboard, false);
        pecking = false;
        keys.setPecking(false);
        capitalNext = false;
        quote = NONE;
        if (peckFirst()) peckHere = false;
        else Settings.set(this, Settings.PECK, false);
        if (typed.length == 0 && (before.equals(swiped) || touchedBefore.isEmpty() && !address)) goOn();
        show();
    }

    private void peck(char letter) {
        boolean begun = typed.length > 0;
        boolean capital = capitalNext || keyboard.shift() == Shift.LOCK || !begun && keyboard.shift() == Shift.NEXT;
        capitalNext = false;
        InputConnection field = getCurrentInputConnection();
        if (field != null) field.beginBatchEdit();
        String word = begun ? typed[0].text : reopen(field);
        showPecked(word + (capital ? Character.toUpperCase(letter) : letter));
        if (field != null) field.endBatchEdit();
    }

    /** The word right before the cursor is composed again, so that "plane" and an s are one word, also for the bar and the dictionary. */
    private String reopen(InputConnection field) {
        Characters.Word last = Characters.lastWord(before);
        String word = last == null ? "" : before.substring(last.start);
        // Not in the middle of a word, and digits are no part of one.
        if (field == null || word.isEmpty() || !word.chars().allMatch(Character::isLetter) || Characters.endOfLetters(after) > 0) return "";
        before = before.substring(0, last.start);
        field.deleteSurroundingText(word.length(), 0);
        tellBefore();
        lastWord = touchedBefore = "";
        return word;
    }

    private void showPecked(String word) {
        wordEnds = Double.MAX_VALUE;
        show(word.isEmpty() ? new Suggestion[0] : new Suggestion[] {new Suggestion(word, 0, true)});
    }

    private void typePlain(float x, float y) {
        int key = keyAt(x, y);
        if (key >= 0) typePlain((char) letters[key]);
    }

    /** For the next word: the one before stays as it is. */
    private void shift(Shift to) {
        nextShift = null;
        capitalNext = false;
        if (!pecking) finishWord();
        keyboard.setShift(to);
        shiftTapped = true;
        show();
    }

    private void space() {
        if (plain) {
            getCurrentInputConnection().commitText(" ", 1);
            return;
        }
        finishWord();
        if (address || pecking) {
            typeExactly(" ");
            return;
        }
        apply(keyboard.insertSpace(before, now));
        if (before.endsWith(". ")) endSentence('.');
        else show();
    }

    private void enter() {
        if (search != null) {
            if (!search.first().isEmpty()) onFound(search.first());
            return;
        }
        finishWord();
        if (sendDefaultEditorAction(true)) return;
        before += "\n";
        selected = "";
        speed.moveTo(lengthOf(wholeLine()));
        getCurrentInputConnection().commitText("\n", 1);
        keyboard.resetSpacing();
        tellBefore();
        lastWord = "";
        show();
    }

    private void typeSymbol(String text) {
        if (plain) {
            getCurrentInputConnection().commitText(text, 1);
            return;
        }
        asked = "";
        finishWord();
        if (address || pecking) {
            boolean digit = Character.isDigit(text.charAt(0));  // the only one that slide mode always puts apart from a word
            typeExactly(digit && keyboard.needsSpace(before, "a") ? " " + text : text);
            return;
        }
        apply(keyboard.insertCharacter(before, text));
        if (".?!".contains(text)) {
            endSentence(text.charAt(0));
        } else {
            lastWord = "";
            show();
        }
    }

    /** Pecked, or in an address: a space or another kind of quote would be wrong. */
    private void typeExactly(String text) {
        Shift shift = keyboard.shift();
        boolean tapped = shiftTapped;
        apply(new SwipeKeyboard.Edit(0, text));
        keyboard.resetSpacing();
        tellBefore();
        // A sentence only starts behind the space: what comes after a period may be ".com". If nothing changes, the engine is not told,
        // because it learns capitals that were asked for.
        if (keyboard.shift() != shift && (shift != Shift.NONE || !text.equals(" "))) keyboard.setShift(shift);
        shiftTapped = tapped && keyboard.shift() == shift;
        lastWord = "";
        show();
    }

    private void endSentence(char mark) {
        keyboard.endSentence(mark, now);
        lastWord = "";
        show();
    }

    @Override
    public void onKey(KeyBox.Kind key, String text, double time) {
        now = time;
        asked = "";
        endFlick();
        if (key != KeyBox.Kind.SHIFT) shiftTaps.interrupt();
        switch (key) {
            case SHIFT:
                Shift to = shiftTaps.tap(shownShift(), now);
                if (keyboard.isTouching() && !pecking && !plain) {
                    nextShift = to;
                    showShift();
                } else if (pecking && typed.length > 0 && to != Shift.LOCK && keyboard.shift() != Shift.LOCK) {
                    capitalNext = to == Shift.NEXT;  // for the engine, shift is about the first letter
                    showShift();
                } else {
                    shift(to);
                }
                break;
            case SYMBOLS:
                finishWord();
                keys.show(keys.page() == Page.LETTERS ? Page.SYMBOLS : Page.LETTERS);
                break;
            case SPACE:
                touched(time);
                waiting.add(this::space);
                strokesDone();
                if (!numeric) keys.show(Page.LETTERS);
                break;
            case ENTER:
                waiting.add(this::enter);
                strokesDone();
                if (!numeric) keys.show(Page.LETTERS);
                break;
            case MORE:
                keys.show(keys.page() == Page.MORE ? Page.SYMBOLS : Page.MORE);
                break;
            case NUMBERS:
                keys.show(Page.NUMBERS);
                break;
            case PECK:
                switchPecking();
                break;
            case EMOJI:
                togglePanel(EmojiPanel.class);
                break;
            case TEXT:
                break;  // onSymbol
            case BACKSPACE:
                break;  // onBackspace
        }
    }

    @Override
    public void onCursor(KeyboardView.Action action, float x, float y, float keyWidth, float keyHeight) {
        if (action == KeyboardView.Action.DOWN) {
            finishWord();
            keyboard.startCursor(x, y, keyWidth, keyHeight);
        } else if (action == KeyboardView.Action.MOVE) {
            for (SwipeKeyboard.CursorStep step : keyboard.moveCursor(x, y)) {
                sendDownUpKeyEvents(step == SwipeKeyboard.CursorStep.LEFT ? KeyEvent.KEYCODE_DPAD_LEFT
                        : step == SwipeKeyboard.CursorStep.RIGHT ? KeyEvent.KEYCODE_DPAD_RIGHT
                        : step == SwipeKeyboard.CursorStep.UP ? KeyEvent.KEYCODE_DPAD_UP : KeyEvent.KEYCODE_DPAD_DOWN);
            }
        }
    }

    @Override
    public void onBackspace(KeyboardView.Action action, int pointer, float x, float y, float keyWidth) {
        if (pointer == choosing) {
            onLetters(action, pointer, x, y, System.currentTimeMillis() / 1000.0);
            return;
        }
        now = System.currentTimeMillis() / 1000.0;
        if (action == KeyboardView.Action.DOWN || action == KeyboardView.Action.UP) touched(now);
        switch (action) {
            case DOWN:
                endFlick();
                shiftTaps.interrupt();
                keyboard.backspaceDown(x, y, keyWidth);
                backspaceX = x;
                backspaceY = y;
                erased = false;
                break;
            case MOVE:
                run(keyboard.backspaceMove(x, y));
                // Not up, because that may go on to the left, for whole words.
                float down = y - backspaceY;
                if (settings.flicks && !erased && !plain && !numeric && down > keys.getHeight() / 8f && down > 1.5f * Math.abs(x - backspaceX)
                        && startFlick(pointer, keys.getWidth() - 0.75f * keyWidth, backspaceY, true, 0, "!", x, y)) {
                    keyboard.backspaceCancel();
                    erased = true;
                }
                break;
            case UP:
                // Up and down are marks, as long as it did not do anything else.
                float way = Math.abs(y - backspaceY);
                if (settings.flicks && !erased && way > keys.getHeight() / 8f && way > Math.abs(x - backspaceX) && onMark(y < backspaceY ? "?" : "!")) {
                    keyboard.backspaceCancel();
                    return;
                }
                BackspaceStep[] steps = keyboard.backspaceUp();
                // A tap deletes one letter where words are typed letter by letter.
                if (pecking && steps.length > 0 && steps[0] == BackspaceStep.DELETE_WORD) steps = new BackspaceStep[] {BackspaceStep.DELETE_LETTER};
                run(steps);
                break;
            case CANCEL:
                keyboard.backspaceCancel();
                break;
        }
    }

    private void run(BackspaceStep[] steps) {
        erased |= steps.length > 0;
        for (BackspaceStep step : steps) {
            if (plain) {
                if (step != BackspaceStep.RESTORE) delete(false);
            } else if (step == BackspaceStep.RESTORE) {
                restore();
            } else if (pecking && typed.length > 0) {
                String word = typed[0].text;
                strokes.undoLetter();
                showPecked(word.substring(0, word.length() - 1));
            } else if (undo()) {
                update();
            } else {
                delete(step == BackspaceStep.DELETE_WORD);
            }
        }
    }

    /** The last strokes of the word being typed. False if there is none. */
    private boolean undo() {
        if (recording()) misreadings.delete(typed, strokes, now);
        strokes.undo();
        return keyboard.undo();
    }

    private void delete(boolean word) {
        InputConnection field = getCurrentInputConnection();
        CharSequence marked = field == null ? null : field.getSelectedText(0);
        if (marked != null && marked.length() > 0) {
            field.commitText("", 1);
            selected = "";
            showSpeed();  // it still is the same line
            startOver();
            return;
        }
        if (plain) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL);
            return;
        }
        int end = before.length(), start = word ? Characters.beforeLastWord(before) : Characters.last(before);
        boolean last = word && !lastWord.isEmpty() && before.substring(start).trim().equals(lastWord);
        remove(end - start);
        if (recording()) {
            if (last) misreadings.delete(lastWord, now);
            else if (word) misreadings.endTries();
        }
        if (last) keyboard.deleteLast(now);
        else tellBefore();
        lastWord = "";
        show();
    }

    private void restore() {
        Deleted d = deleted.pollLast();
        if (d == null || now - d.time > RESTORABLE) return;
        InputConnection field = getCurrentInputConnection();
        if (field == null) return;
        before = cut(before + d.text);
        if (d.text.indexOf('\n') >= 0 && search == null) speed.moveTo(lengthOf(wholeLine()));
        field.commitText(d.text, 1);
        tellBefore();
        show();
    }

    @Override
    public void onFrame(double time, float elapsed) {
        keyboard.frame(time);
        if (flow != null && !plain && !pecking) {
            int[] letters = keyboard.letters();
            flow.setLetters(letters[0], letters[1]);
        }
        if (choosing == NONE && keyboard.isHeld(lastPointer, settings.hold)) startChoices();
        BackspaceStep[] steps = keyboard.backspaceFrame(elapsed);
        if (steps.length > 0) {
            now = time;
            touched(time);
            run(steps);
        }
        if (typed.length > 0 && settings.autospace && !keyboard.isTouching() && time >= wordEnds) {
            wordEnds = Double.MAX_VALUE;
            keys.flashSpace(time);  // from now on, another swipe is another word
        }
        if (typed.length > 0 && settings.autospace && keyboard.finishedByPause(time)) {
            now = time;
            finishWord();
        }
        if (typed.length == 0 || !settings.autospace) keys.rest();
    }
}
