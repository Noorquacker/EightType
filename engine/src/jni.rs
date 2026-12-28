//! The native side of `SwipeKeyboard.java`.
//!
//! Java gets a number for each keyboard, not a pointer: one that is closed, or never was, makes an exception there. So does a panic.

use std::any::Any;
use std::collections::BTreeMap;
use std::ffi::c_void;
use std::panic::{AssertUnwindSafe, catch_unwind};
use std::sync::{Mutex, MutexGuard, PoisonError};

use jni::errors::{Error, Result};
use jni::objects::{JByteArray, JClass, JFloatArray, JIntArray, JObjectArray, JString};
use jni::sys::{JNI_ERR, JNI_TRUE, JNI_VERSION_1_6, jboolean, jdouble, jfloat, jint, jlong};
use jni::{JNIEnv, JavaVM, NativeMethod};

use crate::accents::{Flick, top_row_symbols};
use crate::composer::Rating;
use crate::context::ends_sentence;
use crate::keyboard::{Keyboard, Touch};
use crate::keys::KeyShape;
use crate::math::vec2;
use crate::spacing::Edit;
use crate::text::{Shift, written};

const CLASS: &str = "com/nqind/noortype/engine/SwipeKeyboard";

/// The keyboards that are open, and the number of the last one
static OPEN: Mutex<(jlong, BTreeMap<jlong, Keyboard>)> = Mutex::new((0, BTreeMap::new()));

fn open() -> MutexGuard<'static, (jlong, BTreeMap<jlong, Keyboard>)> {
    // After a panic, a keyboard may have forgotten something, but it can still be used.
    OPEN.lock().unwrap_or_else(PoisonError::into_inner)
}

/// What a panic says
fn message(panic: &(dyn Any + Send)) -> &str {
    panic.downcast_ref::<String>().map(String::as_str).or_else(|| panic.downcast_ref::<&str>().copied()).unwrap_or("panic")
}

/// Turns errors and panics into exceptions.
fn guarded<'l, T: Default>(env: &mut JNIEnv<'l>, body: impl FnOnce(&mut JNIEnv<'l>) -> Result<T>) -> T {
    let problem = match catch_unwind(AssertUnwindSafe(|| body(env))) {
        Ok(Ok(out)) => return out,
        Ok(Err(Error::JavaException)) => return T::default(), // on its way already
        Ok(Err(e)) => e.to_string(),
        Err(panic) => message(&*panic).to_owned(),
    };
    // If that fails as well, there is nothing left to do.
    let _ = env.throw_new("java/lang/IllegalStateException", problem);
    T::default()
}

fn text(env: &mut JNIEnv, s: &JString) -> Result<String> {
    Ok(env.get_string(s)?.into())
}

fn strings<'l>(env: &mut JNIEnv<'l>, all: impl ExactSizeIterator<Item = impl AsRef<str>>) -> Result<JObjectArray<'l>> {
    let out = env.new_object_array(all.len() as jint, "java/lang/String", JString::default())?;
    for (i, s) in all.enumerate() {
        let s = env.new_string(s)?;
        env.set_object_array_element(&out, i as jint, &s)?;
        env.delete_local_ref(s)?;
    }
    Ok(out)
}

fn floats<'l>(env: &mut JNIEnv<'l>, all: &[jfloat]) -> Result<JFloatArray<'l>> {
    let out = env.new_float_array(all.len() as jint)?;
    env.set_float_array_region(&out, 0, all)?;
    Ok(out)
}

fn ints<'l>(env: &mut JNIEnv<'l>, all: &[jint]) -> Result<JIntArray<'l>> {
    let out = env.new_int_array(all.len() as jint)?;
    env.set_int_array_region(&out, 0, all)?;
    Ok(out)
}

fn letter(code: jint) -> char {
    u32::try_from(code).ok().and_then(char::from_u32).unwrap_or('\0')
}

fn touch(action: jint) -> Touch {
    match action {
        0 => Touch::Down,
        1 => Touch::Move,
        2 => Touch::Up,
        _ => Touch::Cancel,
    }
}

/// Native methods of one keyboard: the name and signature in Java, and what to do with it.
macro_rules! methods {
    ($($name:literal $signature:literal |$env:ident, $keyboard:ident $(, $arg:ident: $type:ty)*| -> $out:ty $body:block)*) => {
        fn methods() -> Vec<NativeMethod> {
            vec![$({
                extern "system" fn native<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong $(, $arg: $type)*) -> $out {
                    guarded(&mut env, |$env| {
                        let mut open = open();
                        let Some($keyboard) = open.1.get_mut(&handle) else {
                            $env.throw_new("java/lang/IllegalStateException", "the keyboard is closed")?;
                            return Err(Error::JavaException);
                        };
                        $body
                    })
                }
                NativeMethod { name: $name.into(), sig: $signature.into(), fn_ptr: native as *mut c_void }
            }),*]
        }
    };
}

methods! {
    "setLayout" "(J[I[FF)V" |env, k, letters: JIntArray<'l>, bounds: JFloatArray<'l>, width: jfloat| -> () {
        let count = env.get_array_length(&letters)? as usize;
        let (mut codes, mut sides) = (vec![0; count], vec![0.0; 4 * count]);
        env.get_int_array_region(&letters, 0, &mut codes)?;
        env.get_float_array_region(&bounds, 0, &mut sides)?;
        let key = |(&code, &[left, top, right, bottom]): (&jint, &[f32; 4])| KeyShape { letter: letter(code), left, top, right, bottom };
        k.set_layout(&codes.iter().zip(sides.as_chunks().0).map(key).collect::<Vec<_>>(), width);
        Ok(())
    }
    "load" "(J[B)V" |env, k, saved: JByteArray<'l>| -> () {
        k.composer.load(&String::from_utf8_lossy(&env.convert_byte_array(saved)?));
        Ok(())
    }
    "save" "(J)[B" |env, k| -> JByteArray<'l> { env.byte_array_from_slice(k.composer.save().as_bytes()) }

    "touch" "(JIIFFD)V" |_env, k, action: jint, pointer: jint, x: jfloat, y: jfloat, time: jdouble| -> () {
        k.touch(touch(action), pointer, vec2(x, y), time);
        Ok(())
    }
    "frame" "(JD)V" |_env, k, time: jdouble| -> () {
        k.frame(time);
        Ok(())
    }
    "isTouching" "(J)Z" |_env, k| -> jboolean { Ok(k.composer.engine.is_touching().into()) }
    "isHeld" "(JIF)Z" |_env, k, pointer: jint, seconds: jfloat| -> jboolean { Ok(k.is_held(pointer, seconds.into()).into()) }
    "startChoices" "(JIILjava/lang/String;)[Ljava/lang/String;" |env, k, pointer: jint, code: jint, symbols: JString<'l>| -> JObjectArray<'l> {
        let symbols = text(env, &symbols)?;
        strings(env, k.start_choices(pointer, letter(code), &symbols).iter().map(char::to_string))
    }
    "startFlick" "(JFFZILjava/lang/String;FF)[Ljava/lang/String;" |env, k, key_x: jfloat, key_y: jfloat, down: jboolean, code: jint, symbols: JString<'l>, x: jfloat, y: jfloat| -> JObjectArray<'l> {
        let symbols = text(env, &symbols)?;
        let flick = if down == JNI_TRUE { Flick::Down } else { Flick::Up };
        let own = (code != 0).then(|| letter(code));
        strings(env, k.start_flick(vec2(key_x, key_y), flick, own, &symbols, vec2(x, y)).iter().map(char::to_string))
    }
    // Left, top, right and bottom of each
    "choiceBounds" "(J)[F" |env, k| -> JFloatArray<'l> {
        let all: Vec<jfloat> = k.choice_bounds().flat_map(|(from, to)| [from.x, from.y, to.x, to.y]).collect();
        floats(env, &all)
    }
    "moveChoice" "(JFF)I" |_env, k, x: jfloat, y: jfloat| -> jint { Ok(k.move_choice(vec2(x, y)).map_or(-1, |i| i as jint)) }
    "finishChoice" "(JID)Ljava/lang/String;" |env, k, pointer: jint, time: jdouble| -> JString<'l> {
        env.new_string(k.finish_choice(pointer, time).map(String::from).unwrap_or_default())
    }

    "setPauses" "(JZF)V" |_env, k, on: jboolean, seconds: jfloat| -> () {
        let breaks = &mut k.composer.engine.options.breaks;
        breaks.at_pauses = on == JNI_TRUE;
        breaks.pause = seconds;
        Ok(())
    }
    "setConventional" "(JZ)V" |_env, k, on: jboolean| -> () {
        k.composer.engine.options.breaks.conventional = on == JNI_TRUE;
        Ok(())
    }
    "strokeCount" "(J)I" |_env, k| -> jint { Ok(k.composer.engine.strokes().len() as jint) }
    // How many strokes are left for later
    "settleWord" "(JZD)I" |_env, k, all: jboolean, now: jdouble| -> jint {
        let settled = k.composer.settle_word(all == JNI_TRUE, now);
        Ok(if settled { k.composer.engine.put_aside() as jint } else { 0 })
    }
    "startsNewWord" "(JFFD)Z" |_env, k, x: jfloat, y: jfloat, time: jdouble| -> jboolean { Ok(k.starts_new_word(vec2(x, y), time).into()) }
    "startedNewWord" "(J)Z" |_env, k| -> jboolean { Ok(k.composer.engine.started_new_word().into()) }
    "firstWordDone" "(JFFD)Z" |_env, k, x: jfloat, y: jfloat, time: jdouble| -> jboolean { Ok(k.first_word_done(vec2(x, y), time).into()) }
    "finishedByPause" "(JD)Z" |_env, k, time: jdouble| -> jboolean { Ok(k.composer.engine.finished_by_pause(time).into()) }
    "pauseNeeded" "(J)F" |_env, k| -> jfloat { Ok(k.composer.engine.pause_needed().unwrap_or(-1.0)) }

    "clear" "(J)V" |_env, k| -> () {
        k.composer.engine.clear();
        Ok(())
    }
    // In the strokes that are done, and under the fingers
    "letters" "(J)[I" |env, k| -> JIntArray<'l> {
        let (done, now) = k.composer.engine.letters();
        ints(env, &[done as jint, now as jint])
    }
    "nextWord" "(J)V" |_env, k| -> () {
        k.composer.engine.next_word();
        Ok(())
    }
    "undo" "(J)Z" |_env, k| -> jboolean { Ok(k.composer.undo().into()) }
    // The scores are pairs: the score, and 1 for the letters that were tapped.
    "suggestions" "(JID[F)[Ljava/lang/String;" |env, k, most: jint, now: jdouble, scores: JFloatArray<'l>| -> JObjectArray<'l> {
        let all = k.composer.suggestions(most.max(0) as usize, now);
        let values: Vec<jfloat> = all.iter().flat_map(|s| [s.score, f32::from(u8::from(s.literal))]).collect();
        env.set_float_array_region(&scores, 0, &values)?;
        strings(env, all.iter().map(|s| &s.text))
    }
    "completions" "(JID)[Ljava/lang/String;" |env, k, most: jint, now: jdouble| -> JObjectArray<'l> {
        strings(env, k.composer.completions(most.max(0) as usize, now).iter().map(|c| &c.text))
    }
    "nextPhrases" "(JI)[Ljava/lang/String;" |env, k, most: jint| -> JObjectArray<'l> {
        let phrase = |words: &[String]| {
            words.iter().fold(String::new(), |all, w| if all.is_empty() || ends_sentence(w) { all + w } else { all + " " + w })
        };
        let mut all = k.composer.next_phrases();
        all.truncate(most.max(0) as usize);
        strings(env, all.iter().map(|p| phrase(&p.words)))
    }
    "setTextBefore" "(JLjava/lang/String;D)V" |env, k, before: JString<'l>, now: jdouble| -> () {
        k.composer.set_text_before(&text(env, &before)?, now);
        Ok(())
    }
    "commit" "(JILjava/lang/String;D)V" |env, k, action: jint, word: JString<'l>, now: jdouble| -> () {
        let word = text(env, &word)?;
        match action {
            0 => k.composer.commit(&word, now),
            1 => k.composer.replace_last(&word, now),
            2 => k.composer.delete_last(now),
            _ => word.chars().for_each(|mark| k.composer.end_sentence(mark, now)),
        }
        Ok(())
    }
    "suggestionsFor" "(JLjava/lang/String;I)[Ljava/lang/String;" |env, k, written: JString<'l>, later: jint| -> JObjectArray<'l> {
        let written = text(env, &written)?;
        strings(env, k.composer.alternatives(&written, later as usize).iter().map(|s| &s.text))
    }
    "commitPecked" "(JLjava/lang/String;Ljava/lang/String;D)V" |env, k, pecked: JString<'l>, word: JString<'l>, now: jdouble| -> () {
        k.composer.commit_pecked(&text(env, &pecked)?, &text(env, &word)?, now);
        Ok(())
    }
    "replace" "(JLjava/lang/String;Ljava/lang/String;ID)V" |env, k, from: JString<'l>, to: JString<'l>, later: jint, now: jdouble| -> () {
        k.composer.replace(&text(env, &from)?, &text(env, &to)?, later as usize, now);
        Ok(())
    }
    "shift" "(J)I" |_env, k| -> jint {
        Ok(match k.composer.shift() {
            Shift::None => 0,
            Shift::Next => 1,
            Shift::Lock => 2,
        })
    }
    "setShift" "(JI)V" |_env, k, shift: jint| -> () {
        k.composer.set_shift(match shift {
            0 => Shift::None,
            1 => Shift::Next,
            _ => Shift::Lock,
        });
        Ok(())
    }
    "setWriting" "(JZZ)V" |_env, k, capitals: jboolean, curly_quotes: jboolean| -> () {
        k.composer.options.auto_capitals = capitals == JNI_TRUE;
        k.composer.options.curly_quotes = curly_quotes == JNI_TRUE;
        Ok(())
    }

    // How many characters to remove go into `remove`.
    "insertion" "(JILjava/lang/String;Ljava/lang/String;D[I)Ljava/lang/String;"
    |env, k, kind: jint, before: JString<'l>, inserted: JString<'l>, now: jdouble, remove: JIntArray<'l>| -> JString<'l> {
        let (before, inserted) = (text(env, &before)?, text(env, &inserted)?);
        let edit = match (kind, inserted.chars().next()) {
            (0, _) => k.spacing.word(&before, &inserted),
            (1, _) => k.spacing.space(&before, now),
            (_, Some(c)) => k.spacing.character(&before, c),
            (_, None) => Edit::default(),
        };
        env.set_int_array_region(&remove, 0, &[edit.remove])?;
        env.new_string(edit.insert)
    }
    "needsSpace" "(JLjava/lang/String;Ljava/lang/String;)Z" |env, k, before: JString<'l>, word: JString<'l>| -> jboolean {
        Ok(k.spacing.space_before_word(&text(env, &before)?, &text(env, &word)?).into())
    }
    "resetSpacing" "(J)V" |_env, k| -> () {
        k.spacing.reset();
        Ok(())
    }
    "expectSpace" "(J)V" |_env, k| -> () {
        k.spacing.expect();
        Ok(())
    }

    // The score from 0 to 1, or -1 for a word nobody knows, and the points if it is on probation
    "wordStatus" "(JLjava/lang/String;)[F" |env, k, word: JString<'l>| -> JFloatArray<'l> {
        let (score, points) = k.composer.word_status(&text(env, &word)?);
        floats(env, &[score.unwrap_or(-1.0), points as jfloat])
    }
    "writtenAs" "(JLjava/lang/String;Ljava/lang/String;)Ljava/lang/String;" |env, k, word: JString<'l>, before: JString<'l>| -> JString<'l> {
        let written = k.composer.written_as(&text(env, &word)?, &text(env, &before)?);
        env.new_string(written)
    }
    // Lines: the word as it is written, its score, points and whether it is locked, with tabs in between
    "changedWords" "(J)[Ljava/lang/String;" |env, k| -> JObjectArray<'l> {
        let all = k.composer.changed_words();
        strings(env, all.iter().map(|w| format!("{}\t{}\t{}\t{}", written(&w.word, Shift::None), w.word.score, w.points, u8::from(w.locked))))
    }
    "rateWord" "(JILjava/lang/String;)V" |env, k, action: jint, word: JString<'l>| -> () {
        let rating = match action {
            0 => Rating::Learn,
            1 => Rating::Up,
            2 => Rating::Down,
            3 => Rating::Favorite,
            _ => Rating::Never,
        };
        k.composer.rate(&text(env, &word)?, rating);
        Ok(())
    }

    // `value` is the width of a key for 0 (down), and the time since the last frame for 4.
    "backspace" "(JIFFF)[I" |env, k, action: jint, x: jfloat, y: jfloat, value: jfloat| -> JIntArray<'l> {
        let steps = if action == 4 { k.backspace_frame(value.into()) } else { k.backspace(touch(action), vec2(x, y), value) };
        ints(env, &steps.into_iter().map(|s| s as jint).collect::<Vec<_>>())
    }
    "startCursor" "(JFFFF)V" |_env, k, x: jfloat, y: jfloat, key_width: jfloat, key_height: jfloat| -> () {
        k.start_cursor(vec2(x, y), key_width, key_height);
        Ok(())
    }
    "moveCursor" "(JFF)[I" |env, k, x: jfloat, y: jfloat| -> JIntArray<'l> {
        ints(env, &k.move_cursor(vec2(x, y)).into_iter().map(|s| s as jint).collect::<Vec<_>>())
    }
}

extern "system" fn create<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, words: JByteArray<'l>) -> jlong {
    guarded(&mut env, |env| {
        let keyboard = Keyboard::new(&String::from_utf8_lossy(&env.convert_byte_array(words)?));
        let mut open = open();
        open.0 += 1;
        let handle = open.0;
        open.1.insert(handle, keyboard);
        Ok(handle)
    })
}

extern "system" fn destroy<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, handle: jlong) {
    guarded(&mut env, |_| {
        let closed = open().1.remove(&handle);
        drop(closed); // takes a moment, and nobody has to wait for it
        Ok(())
    });
}

extern "system" fn symbols<'l>(mut env: JNIEnv<'l>, _: JClass<'l>, column: jint) -> JString<'l> {
    guarded(&mut env, |env| env.new_string(usize::try_from(column).map_or("", top_row_symbols)))
}

fn register(vm: &JavaVM) -> Result<()> {
    let native = |name: &str, signature: &str, fn_ptr| NativeMethod { name: name.into(), sig: signature.into(), fn_ptr };
    let mut all = methods();
    all.push(native("create", "([B)J", create as *mut c_void));
    all.push(native("destroy", "(J)V", destroy as *mut c_void));
    all.push(native("topRowSymbols", "(I)Ljava/lang/String;", symbols as *mut c_void));
    vm.get_env()?.register_native_methods(CLASS, &all)
}

/// Called by Java when it loads the library.
#[expect(unsafe_code, reason = "Java finds it by its name. No other library here has one of this name.")]
#[unsafe(no_mangle)]
extern "system" fn JNI_OnLoad(vm: JavaVM, _: *mut c_void) -> jint {
    if register(&vm).is_ok() { JNI_VERSION_1_6 } else { JNI_ERR }
}
