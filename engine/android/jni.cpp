// The native side of SwipeKeyboard.java.
#include <jni.h>

#include <algorithm>
#include <iterator>
#include <optional>
#include <sstream>
#include <string>
#include <vector>

#include "nin/accents.h"
#include "nin/backspace.h"
#include "nin/composer.h"
#include "nin/cursor.h"
#include "nin/spacing.h"

namespace {

struct Keyboard {
    explicit Keyboard(nin::Dictionary words) : accents(nin::accented_letters(words)), composer({}, std::move(words)) {}

    std::u32string accents;  // the ones in the word list are offered first
    nin::Composer composer;
    nin::Layout layout;
    nin::Spacing spacing;
    std::optional<nin::BackspaceKey> backspace;
    std::optional<nin::CursorDrag> cursor;
    std::optional<nin::AccentChooser> chooser;
    double last_frame = 0;
};

Keyboard& of(jlong handle) { return *reinterpret_cast<Keyboard*>(handle); }

// Java's own UTF-8 is not quite UTF-8, so strings go through UTF-16.
std::string to_string(JNIEnv* env, jstring text) {
    std::vector<jchar> units(size_t(env->GetStringLength(text)));
    env->GetStringRegion(text, 0, jsize(units.size()), units.data());
    std::string out;
    for (size_t i = 0; i < units.size(); ++i) {
        char32_t c = units[i];
        if (c >= 0xd800 && c < 0xdc00 && i + 1 < units.size()) c = 0x10000 + ((c - 0xd800) << 10) + (units[++i] - 0xdc00u);
        nin::append_char(out, c);
    }
    return out;
}

jstring to_java(JNIEnv* env, std::string_view text) {
    std::vector<jchar> units;
    for (size_t at = 0; at < text.size();) {
        const char32_t c = nin::read_char(text, at);
        if (c >= 0x10000) {
            units.push_back(jchar(0xd800 + ((c - 0x10000) >> 10)));
            units.push_back(jchar(0xdc00 + ((c - 0x10000) & 0x3ff)));
        } else {
            units.push_back(jchar(c));
        }
    }
    return env->NewString(units.data(), jsize(units.size()));
}

std::string to_bytes(JNIEnv* env, jbyteArray bytes) {
    std::string out(size_t(env->GetArrayLength(bytes)), 0);
    env->GetByteArrayRegion(bytes, 0, jsize(out.size()), reinterpret_cast<jbyte*>(out.data()));
    return out;
}

template <class T, class F>
jobjectArray to_java(JNIEnv* env, const std::vector<T>& all, F text) {
    const jobjectArray out = env->NewObjectArray(jsize(all.size()), env->FindClass("java/lang/String"), nullptr);
    for (size_t i = 0; i < all.size(); ++i) {
        const jstring s = to_java(env, text(all[i]));
        env->SetObjectArrayElement(out, jsize(i), s);
        env->DeleteLocalRef(s);
    }
    return out;
}

jlong create(JNIEnv* env, jclass, jbyteArray words) {
    return reinterpret_cast<jlong>(new Keyboard(nin::Dictionary::parse(to_bytes(env, words))));
}

void destroy(JNIEnv*, jclass, jlong handle) { delete &of(handle); }

void set_layout(JNIEnv* env, jclass, jlong handle, jintArray letters, jfloatArray bounds, jfloat width) {
    const size_t count = size_t(env->GetArrayLength(letters));
    std::vector<jint> l(count);
    std::vector<jfloat> b(4 * count);
    env->GetIntArrayRegion(letters, 0, jsize(count), l.data());
    env->GetFloatArrayRegion(bounds, 0, jsize(4 * count), b.data());
    std::vector<nin::KeyShape> keys;
    for (size_t i = 0; i < count; ++i) keys.push_back({char32_t(l[i]), b[4 * i], b[4 * i + 1], b[4 * i + 2], b[4 * i + 3]});
    Keyboard& k = of(handle);
    k.layout = nin::make_layout(keys, width);
    k.composer.engine().set_keyboard(k.layout.geometry);
}

void load(JNIEnv* env, jclass, jlong handle, jbyteArray saved) {
    std::istringstream in(to_bytes(env, saved));
    of(handle).composer.load(in);
}

jbyteArray save(JNIEnv* env, jclass, jlong handle) {
    std::ostringstream out;
    of(handle).composer.save(out);
    const std::string s = std::move(out).str();
    const jbyteArray bytes = env->NewByteArray(jsize(s.size()));
    env->SetByteArrayRegion(bytes, 0, jsize(s.size()), reinterpret_cast<const jbyte*>(s.data()));
    return bytes;
}

void touch(JNIEnv*, jclass, jlong handle, jint action, jint pointer, jfloat x, jfloat y, jdouble time) {
    Keyboard& k = of(handle);
    nin::SwipeEngine& engine = k.composer.engine();
    const nin::Vec2 at = k.layout.from_screen({x, y});
    if (action == 0) {
        if (!engine.touching()) k.last_frame = time;
        engine.down(pointer, at, time);
    } else if (action == 1) {
        engine.move(pointer, at, time);
    } else if (action == 2) {
        engine.up(pointer, at, time);
    } else {
        engine.cancel(pointer);
    }
}

void frame(JNIEnv*, jclass, jlong handle, jdouble time) {
    Keyboard& k = of(handle);
    k.composer.update(time);
    if (!k.composer.engine().touching() || time <= k.last_frame) return;
    k.composer.engine().frame(time, time - k.last_frame);
    if (k.chooser) k.chooser->frame(time - k.last_frame);
    k.last_frame = time;
}

jboolean is_held(JNIEnv*, jclass, jlong handle, jint pointer, jfloat seconds) { return of(handle).composer.engine().held(pointer, seconds); }

jobjectArray start_choices(JNIEnv* env, jclass, jlong handle, jint pointer, jint letter, jstring symbols) {
    Keyboard& k = of(handle);
    const nin::SwipeEngine& engine = k.composer.engine();
    std::u32string above;
    const std::string s = to_string(env, symbols);
    for (size_t i = 0; i < s.size();) above += nin::read_char(s, i);
    std::vector<std::string> texts;
    k.chooser.reset();
    const nin::Vec2 at = engine.touching(pointer) ? engine.touch(pointer).down_pos() : nin::Vec2{};
    if (const int key = engine.touching(pointer) ? engine.keyboard().find_key(int(at.x), int(at.y)) : -1; key >= 0) {
        k.chooser.emplace(engine.keyboard(), engine.keyboard().keys[size_t(key)], char32_t(letter),
                          nin::accents(char32_t(letter), k.accents), above, at);
        for (const auto& c : k.chooser->choices()) nin::append_char(texts.emplace_back(), c.letter);
    }
    return to_java(env, texts, [](const std::string& s) { return s; });
}

jstring top_row_symbols(JNIEnv* env, jclass, jint column) {
    std::string out;
    for (const char32_t c : nin::top_row_symbols(column)) nin::append_char(out, c);
    return to_java(env, out);
}

// Left, top, right and bottom of each, in pixels.
jfloatArray choice_bounds(JNIEnv* env, jclass, jlong handle) {
    const Keyboard& k = of(handle);
    std::vector<jfloat> all;
    if (k.chooser)
        for (const auto& c : k.chooser->choices()) {
            const float half = k.layout.geometry.row_height * 0.5f;
            const nin::Vec2 from = k.layout.to_screen({c.left, c.center.y - half}), to = k.layout.to_screen({c.right, c.center.y + half});
            all.insert(all.end(), {from.x, from.y, to.x, to.y});
        }
    const jfloatArray out = env->NewFloatArray(jsize(all.size()));
    env->SetFloatArrayRegion(out, 0, jsize(all.size()), all.data());
    return out;
}

jint move_choice(JNIEnv*, jclass, jlong handle, jfloat x, jfloat y) {
    Keyboard& k = of(handle);
    if (!k.chooser) return -1;
    k.chooser->move(k.layout.from_screen({x, y}));
    const auto* c = k.chooser->selected();
    return c ? jint(c - k.chooser->choices().data()) : -1;
}

// Gives what is not part of a word, for the text.
jstring finish_choice(JNIEnv* env, jclass, jlong handle, jint pointer, jdouble time) {
    Keyboard& k = of(handle);
    std::string rest;
    const auto* c = k.chooser ? k.chooser->selected() : nullptr;
    if (!c) k.composer.engine().cancel(pointer);
    else if (!k.composer.engine().choose(pointer, c->letter, time)) nin::append_char(rest, c->letter);
    k.chooser.reset();
    return to_java(env, rest);
}

jboolean is_touching(JNIEnv*, jclass, jlong handle) { return of(handle).composer.engine().touching(); }
void clear(JNIEnv*, jclass, jlong handle) { of(handle).composer.clear(); }

jobjectArray suggestions(JNIEnv* env, jclass, jlong handle, jint most, jdouble now, jfloatArray scores) {
    const auto all = of(handle).composer.suggestions(size_t(std::max(most, 0)), now);
    std::vector<jfloat> values;
    for (const nin::Suggestion& s : all) {
        values.push_back(s.score);
        values.push_back(s.literal);
    }
    env->SetFloatArrayRegion(scores, 0, jsize(values.size()), values.data());
    return to_java(env, all, [](const nin::Suggestion& s) { return s.text; });
}

jobjectArray completions(JNIEnv* env, jclass, jlong handle, jint most, jdouble now) {
    return to_java(env, of(handle).composer.completions(size_t(std::max(most, 0)), now), [](const nin::Completion& c) { return c.text; });
}

jobjectArray next_phrases(JNIEnv* env, jclass, jlong handle, jint most) {
    auto all = of(handle).composer.next_phrases();
    if (all.size() > size_t(std::max(most, 0))) all.resize(size_t(std::max(most, 0)));
    return to_java(env, all, [](const nin::Expectations::Phrase& p) {
        std::string text;
        for (const std::string& w : p.words) {
            if (!text.empty() && !nin::PhraseHistory::ends_sentence(w)) text += ' ';
            text += w;
        }
        return text;
    });
}

void set_text_before(JNIEnv* env, jclass, jlong handle, jstring text, jdouble now) {
    of(handle).composer.set_text_before(to_string(env, text), now);
}

void commit(JNIEnv* env, jclass, jlong handle, jint action, jstring text, jdouble now) {
    nin::Composer& composer = of(handle).composer;
    const std::string s = to_string(env, text);
    if (action == 0) composer.commit(s, now);
    else if (action == 1) composer.replace_last(s, now);
    else if (action == 2) composer.delete_last(now);
    else if (!s.empty()) composer.end_sentence(s[0], now);
}

// Gives how many characters to remove before the text to insert.
jstring insertion(JNIEnv* env, jclass, jlong handle, jint kind, jstring text_before, jstring text, jdouble now, jintArray remove) {
    nin::Spacing& spacing = of(handle).spacing;
    const std::string before = to_string(env, text_before), s = to_string(env, text);
    nin::Spacing::Edit edit;
    size_t at = 0;
    if (kind == 0) edit = spacing.word(before, s);
    else if (kind == 1) edit = spacing.space(before, now);
    else if (!s.empty()) edit = spacing.character(before, nin::read_char(s, at));
    env->SetIntArrayRegion(remove, 0, 1, &edit.remove);
    return to_java(env, edit.insert);
}

jboolean needs_space(JNIEnv* env, jclass, jlong handle, jstring text_before, jstring word) {
    return of(handle).spacing.space_before_word(to_string(env, text_before), to_string(env, word));
}

void set_pauses(JNIEnv*, jclass, jlong handle, jboolean on, jfloat seconds) {
    nin::WordBreakOptions& breaks = of(handle).composer.engine().options().breaks;
    breaks.at_pauses = on;
    breaks.pause = seconds;
}

jboolean first_word_done(JNIEnv*, jclass, jlong handle, jfloat x, jfloat y, jdouble time) {
    Keyboard& k = of(handle);
    return k.composer.first_word_done(k.layout.from_screen({x, y}), time);
}

jfloat pause_needed(JNIEnv*, jclass, jlong handle) { return of(handle).composer.engine().pause_needed(); }

// Its score from 0 to 1, or -1 if it is unknown; and points if it is only on probation.
jfloatArray word_status(JNIEnv* env, jclass, jlong handle, jstring text) {
    nin::Composer& composer = of(handle).composer;
    const std::string s = nin::straight(to_string(env, text));
    const nin::Word* known = composer.dictionary().find(s);
    const jfloat values[] = {known ? float(known->score) / 255 : -1, composer.words().pending(s) ? float(composer.words().points(s)) : 0};
    const jfloatArray out = env->NewFloatArray(2);
    env->SetFloatArrayRegion(out, 0, 2, values);
    return out;
}

void rate_word(JNIEnv* env, jclass, jlong handle, jint action, jstring text) {
    nin::WordLearner& words = of(handle).composer.words();
    const std::string s = nin::straight(to_string(env, text));
    if (action == 0) words.learn(s);
    else if (action == 1) words.vote(s, nin::WordLearner::kVote);
    else if (action == 2) words.vote(s, -nin::WordLearner::kVote);
    else if (action == 3) words.favor(s);
    else words.exile(s);
}

// As lines: the word as it is written, its score, points and whether it is locked, with tabs in between.
jobjectArray changed_words(JNIEnv* env, jclass, jlong handle) {
    const auto all = of(handle).composer.words().changed();
    return to_java(env, all, [](const nin::WordLearner::Entry& e) {
        return nin::written(e.word, nin::Shift::kNone) + '\t' + std::to_string(int(e.word.score)) + '\t' + std::to_string(e.points) + '\t' + (e.locked ? '1' : '0');
    });
}

void set_writing(JNIEnv*, jclass, jlong handle, jboolean capitals, jboolean curly_quotes) {
    nin::ComposerOptions& options = of(handle).composer.options();
    options.auto_capitals = capitals;
    options.curly_quotes = curly_quotes;
}

jboolean started_new_word(JNIEnv*, jclass, jlong handle) { return of(handle).composer.engine().started_new_word(); }

jboolean starts_new_word(JNIEnv*, jclass, jlong handle, jfloat x, jfloat y, jdouble time) {
    Keyboard& k = of(handle);
    return k.composer.engine().starts_new_word(k.layout.from_screen({x, y}), time);
}

jboolean finished_by_pause(JNIEnv*, jclass, jlong handle, jdouble time) { return of(handle).composer.engine().finished_by_pause(time); }

jintArray to_java(JNIEnv* env, const std::vector<jint>& all) {
    const jintArray out = env->NewIntArray(jsize(all.size()));
    env->SetIntArrayRegion(out, 0, jsize(all.size()), all.data());
    return out;
}

// `value` is the width of a key for 0 (down), and the time since the last frame for 4 (frame).
jintArray backspace(JNIEnv* env, jclass, jlong handle, jint action, jfloat x, jfloat y, jfloat value) {
    std::optional<nin::BackspaceKey>& key = of(handle).backspace;
    std::vector<jint> steps;
    const auto act = [&](nin::BackspaceKey::Action a) { steps.push_back(jint(a)); };
    if (action == 0) key.emplace(value);
    if (key) {
        if (action == 0) key->down({x, y});
        else if (action == 1) key->move({x, y}, act);
        else if (action == 2) key->up(act);
        else if (action == 3) key->cancel();
        else key->frame(value, act);
    }
    return to_java(env, steps);
}

void start_cursor(JNIEnv*, jclass, jlong handle, jfloat x, jfloat y, jfloat key_width, jfloat key_height) {
    of(handle).cursor.emplace(nin::Vec2{x, y}, key_width, key_height);
}

jintArray move_cursor(JNIEnv* env, jclass, jlong handle, jfloat x, jfloat y) {
    std::vector<jint> steps;
    if (auto& cursor = of(handle).cursor) cursor->move({x, y}, [&](nin::CursorDrag::Step s) { steps.push_back(jint(s)); });
    return to_java(env, steps);
}

void reset_spacing(JNIEnv*, jclass, jlong handle) { of(handle).spacing.reset(); }
void expect_space(JNIEnv*, jclass, jlong handle) { of(handle).spacing.expect(); }

jobjectArray suggestions_for(JNIEnv* env, jclass, jlong handle, jstring written) {
    return to_java(env, of(handle).composer.suggestions_for(to_string(env, written)), [](const nin::Suggestion& s) { return s.text; });
}

void replace(JNIEnv* env, jclass, jlong handle, jstring from, jstring to, jdouble now) {
    of(handle).composer.replace(to_string(env, from), to_string(env, to), now);
}

jboolean undo(JNIEnv*, jclass, jlong handle) { return of(handle).composer.undo(); }
jint shift(JNIEnv*, jclass, jlong handle) { return jint(of(handle).composer.shift()); }
void set_shift(JNIEnv*, jclass, jlong handle, jint shift) { of(handle).composer.set_shift(nin::Shift(shift)); }

}  // namespace

extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm, void*) {
    JNIEnv* env;
    if (vm->GetEnv(reinterpret_cast<void**>(&env), JNI_VERSION_1_6) != JNI_OK) return JNI_ERR;
#define METHOD(name, signature, function) {const_cast<char*>(name), const_cast<char*>(signature), reinterpret_cast<void*>(function)}
    const JNINativeMethod methods[] = {
        METHOD("create", "([B)J", create),
        METHOD("destroy", "(J)V", destroy),
        METHOD("setLayout", "(J[I[FF)V", set_layout),
        METHOD("load", "(J[B)V", load),
        METHOD("save", "(J)[B", save),
        METHOD("touch", "(JIIFFD)V", touch),
        METHOD("frame", "(JD)V", frame),
        METHOD("isTouching", "(J)Z", is_touching),
        METHOD("isHeld", "(JIF)Z", is_held),
        METHOD("startChoices", "(JIILjava/lang/String;)[Ljava/lang/String;", start_choices),
        METHOD("topRowSymbols", "(I)Ljava/lang/String;", top_row_symbols),
        METHOD("choiceBounds", "(J)[F", choice_bounds),
        METHOD("moveChoice", "(JFF)I", move_choice),
        METHOD("finishChoice", "(JID)Ljava/lang/String;", finish_choice),
        METHOD("clear", "(J)V", clear),
        METHOD("suggestions", "(JID[F)[Ljava/lang/String;", suggestions),
        METHOD("completions", "(JID)[Ljava/lang/String;", completions),
        METHOD("nextPhrases", "(JI)[Ljava/lang/String;", next_phrases),
        METHOD("setTextBefore", "(JLjava/lang/String;D)V", set_text_before),
        METHOD("commit", "(JILjava/lang/String;D)V", commit),
        METHOD("insertion", "(JILjava/lang/String;Ljava/lang/String;D[I)Ljava/lang/String;", insertion),
        METHOD("needsSpace", "(JLjava/lang/String;Ljava/lang/String;)Z", needs_space),
        METHOD("resetSpacing", "(J)V", reset_spacing),
        METHOD("expectSpace", "(J)V", expect_space),
        METHOD("setPauses", "(JZF)V", set_pauses),
        METHOD("startedNewWord", "(J)Z", started_new_word),
        METHOD("firstWordDone", "(JFFD)Z", first_word_done),
        METHOD("pauseNeeded", "(J)F", pause_needed),
        METHOD("wordStatus", "(JLjava/lang/String;)[F", word_status),
        METHOD("changedWords", "(J)[Ljava/lang/String;", changed_words),
        METHOD("setWriting", "(JZZ)V", set_writing),
        METHOD("rateWord", "(JILjava/lang/String;)V", rate_word),
        METHOD("startsNewWord", "(JFFD)Z", starts_new_word),
        METHOD("finishedByPause", "(JD)Z", finished_by_pause),
        METHOD("backspace", "(JIFFF)[I", backspace),
        METHOD("startCursor", "(JFFFF)V", start_cursor),
        METHOD("moveCursor", "(JFF)[I", move_cursor),
        METHOD("suggestionsFor", "(JLjava/lang/String;)[Ljava/lang/String;", suggestions_for),
        METHOD("replace", "(JLjava/lang/String;Ljava/lang/String;D)V", replace),
        METHOD("undo", "(J)Z", undo),
        METHOD("shift", "(J)I", shift),
        METHOD("setShift", "(JI)V", set_shift),
    };
#undef METHOD
    const jclass keyboard = env->FindClass("com/nqind/eighttype/engine/SwipeKeyboard");
    if (!keyboard || env->RegisterNatives(keyboard, methods, jint(std::size(methods))) != JNI_OK) return JNI_ERR;
    return JNI_VERSION_1_6;
}
