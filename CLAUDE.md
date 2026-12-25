# EightType, for agents

A FOSS clone of Nintype for Android. Read this, then `ROADMAP.md` for what is next. Keep both true: update them in the commit that changes
what they say.

## Never

- **Never commit anything of `decomp/`**, or copy from it into tracked files: no decompiled code, word lists, graphics, sounds, shaders. It is
  gitignored, exists only on the owner's machine, and is there to look up how Nintype behaves. Behavior and numbers may be reimplemented, in
  code of our own.
- Never commit `keystore.properties` or a keystore. Losing the release key (`~/.android/eighttype-release.jks`) means that nobody can update.
- Never add the internet permission, or log what is typed.
- Do not push, release, or touch a connected phone unless the owner asks for it. With a phone attached, always name the device: `adb -s ...`.

## Map

| Path | What |
|---|---|
| `engine/include/nin/engine.h` | `SwipeEngine`: touches in, scored words out. Start reading here |
| `engine/include/nin/composer.h` | `Composer`: the engine and all that learns. What the app uses |
| `engine/src/search.cpp` | The beam search through the dictionary. The heart, and the slowest part |
| `engine/src/keys.cpp` | `make_layout`: from keys on the screen to the units of the engine (a row is 54 high) |
| `engine/src/spacing.cpp` | Spaces around words, punctuation, endings such as 's |
| `engine/include/nin/tuning.h` | Curves that the scores depend on |
| `engine/android/` | JNI, and `SwipeKeyboard.java`, the only class the app needs to know |
| `app/.../KeyboardService.java` | The input method: what is typed, the bar, panels, modes |
| `app/.../KeyboardView.java` | Keys: layout, touches, drawing (Canvas) |
| `app/.../Settings.java`, `res/xml/settings.xml` | A setting is a line in each, and a string |
| `tools/` | `make_words.py`, `make_emoji.py`: where the assets come from |

## Check

    cmake -S engine -B build/engine -G Ninja -DCMAKE_BUILD_TYPE=Release && ninja -C build/engine && ctest --test-dir build/engine --output-on-failure
    ./gradlew :app:assembleDebug

The debug build is a separate app (`com.nqind.eighttype.debug`), so it can live next to the release.

- Changes of scores, the layout or the word list: measure before and after on many words, one and two fingers, common words, contractions, and
  words ending in l. One good example proves nothing.
- Anything visible: look at it in an emulator, in both themes and in landscape.
- `adb shell input swipe` waits for the app, so on a busy machine fake swipes have holes and pauses of random length. A wrong word there is
  only a bug if the recorded touches give it again on a desktop.

## Good to know

- **The pause decides a lot.** Default 250 ms; the owner uses 90. Test with both. With 250, taps 180 ms apart are one word.
- `onUpdateSelection` comes late, and for fields in the same process at once, even before `commitText` returns.
- Passwords, addresses and URLs are typed letter by letter and never reach the engine. Private mode has an engine of its own; close it only after
  `super.onDestroy()`, which still calls `onFinishInputView()`.
- `&` in the dictionary stands for everything that is not a letter, such as apostrophes.
- The scores must not depend on the compiler: `-ffp-contract=off` stays.
- Native libraries are compressed in the APK because this version of the Gradle plugin does not align them for pages of 16 KB.
- On the owner's machine, `decomp/oracle/` compares the engine with the original bit by bit. It needs the harness of the `decompiled-engine` branch of
  his keyboard67 checkout. Last run before EightType started: no differences. Deliberate changes since: endings after apostrophes (`Composer`).

## Style

Small files, plain Java and C++20, no libraries. Comments say why, in simple words. Commit subjects are short and plain, details as a list.
No emojis in docs. Settings and strings in plain English.

## Release

1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. `./gradlew :app:assembleRelease`, and try that APK in an emulator, not only the debug one.
3. Check that `git ls-files` has nothing of `decomp/`.
4. Commit, tag `v1.2.3`, push both, `gh release create` with the APK as `EightType-1.2.3.apk` and notes for users.
