# EightType

A free and open source swipe keyboard for Android, for everyone who misses Nintype: swipe with two thumbs at once, tap in between, and
let short pauses put the spaces.

Early days: this is version 0.0.1. It is good enough for daily typing in English, and lacks most of what made Nintype
pretty and endlessly adjustable. [ROADMAP.md](ROADMAP.md) says what is next.

<img src="docs/keyboard.png" alt="The keyboard with the black theme and three slots" width="360">

## What it does

- **Swiping with any number of fingers.** A word can be one swipe, or several, or taps and swipes mixed, from both hands.
- **Autospace.** Lifting the fingers for a moment ends the word. How long is up to you.
- **An apostrophe right of the L**, to swipe or tap through: it's, don't, we'll.
- **Learning.** New words after some use, what you usually correct, and which words follow each other. Hold a suggestion to favorite it, rate it
  or never see it again. *My words* lists everything and saves it to a file.
- **A top bar** with suggestions as a list or in three slots, and a menu: emoji, clipboard, text editing, private mode.
- **Settings that show at once** on the keyboard: themes, colors, height, number row, vibration and more.
- **Private.** The app has no internet permission. Passwords never reach the engine, and private mode learns nothing.

## Install

Get the APK from [Releases](https://github.com/Noorquacker/EightType/releases), open EightType, and follow the two steps at the top. Android 7 or later.

If you came from Nintype, start with *Theme: Black* and *Three slots*.

## Build

You need the Android SDK, JDK 17, CMake and the NDK (r27).

    ./gradlew :app:assembleDebug

`local.properties` takes `sdk.dir`, and if needed `eighttype.ndkPath` and `cmake.dir`.

The engine is plain C++20 and also runs on a desktop:

    cmake -S engine -B build/engine -G Ninja && cmake --build build/engine && ctest --test-dir build/engine
    build/engine/swipe app/src/main/assets/words.tsv hello keyboard

## Where things are

- `engine/`: turns touches into words. No dependencies; [CLAUDE.md](CLAUDE.md) has a map of it.
- `app/`: the keyboard, in plain Java without libraries.
- `tools/`: scripts that make the word list and the emoji list.

## Relation to Nintype

EightType is an independent project and not connected to Nintype or its author. To feel the same, its engine was written anew after taking Nintype's
Android version apart: it works in the same way, and the numbers that weigh its scores (`engine/include/nin/tuning.h`) are the same. This
repository contains none of its code, word lists, graphics or sounds. Nintype and its successor
are sold for iOS: if you have an iPhone, get those.

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). The data comes from others, see [THIRD_PARTY.md](THIRD_PARTY.md).
