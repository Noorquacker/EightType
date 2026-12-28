# NoorType™

A free and open source swipe keyboard for Android, for everyone who misses Nintype: swipe with two thumbs at once, tap in between, and
let short pauses put the spaces.

Early days: it is good enough for daily typing in English, has the first of the effects that made Nintype pretty, and lacks some of
its adjustments. [ROADMAP.md](ROADMAP.md) says what is next.

<img src="docs/typing.gif" alt="Two thumbs swipe and tap: I love typing on this keyboard!" width="360">

It also has a compact top bar in the style of Nintype 2, where the words flow through the space bar, and its flick gestures for punctuation:
here, down from backspace for the exclamation mark.

<img src="docs/typing-compact.gif" alt="The same sentence in compact mode, in the black theme with rainbow colors around the fingers" width="360">

## What it does

- **Swiping with any number of fingers.** A word can be one swipe, or several, or taps and swipes mixed, from both hands.
- **Autospace.** Lifting the fingers for a moment ends the word. How long is up to you.
- **Or no pauses at all**, as an experiment, like the conventional mode of Nintype 2: a swipe after a swipe is another word, and among taps the
  dictionary finds the spaces. Swipe "and", tap "asifhe", swipe "can".
- **An apostrophe right of the L**, to swipe or tap through: it's, don't, we'll.
- **Learning.** New words after some use, what you usually correct, and which words follow each other. Hold a word in the bar to add it to the
  dictionary, to never see it again, or to say how its capitals are, once or from now on. *My words* lists everything, rates words and saves it all to a file.
- **A top bar where the text flows by**, each word with what else it could have been above and below. Swipe a word up or
  down to trade places with one of them, also further back, or tap it for all of them. Or have three slots, or a list. And a menu: emoji, clipboard, text editing, private mode. Swiping
  down from 123 opens the emoji, which slide over the keys. Swiping up shows the ones you used last while the finger stays down: lift it from one to type it.
- **Words to emoji.** Flick down from X and choose an emoji for the last word. All emoji can be searched, too, from their menu.
- **Digits by flicking.** Up from a letter of the top row is its digit. Keep the finger down and slide on for the symbols next to it.
- **Compact, if you want:** no top bar, the words flow through the space bar, as in Nintype 2. Flick or hold them there. Enter, or the space bar next to them, is held for the menu.
- **Punctuation without looking for it.** Two quick taps on space are a period. And, if you want, flicks as in Nintype 2: down from
  B, N or M for a period, from C or V for a comma, up from backspace for a question mark, down for an exclamation mark.
- **It moves.** Keys lean toward the finger, their edges light up, fingers leave a trail and rings, and the word is drawn as a curve through
  its letters. Each of these has its strength, or can be off.
- **As large as you like, and where your thumbs are.** Drag the keyboard to size, move it to one side for one hand, where the rows go around your thumb in an arc as in Nintype, or split it for two thumbs.
  Upright and landscape each have their own layout.
- **Themes of your own.** Take one of the ready-made ones and change its colors, corners, gaps, edges and stripes, with the keyboard right
  above it to try. One for light and one for dark mode, if you want, and they can be shared as text.
- **Settings that show at once** on the keyboard: height, number row, vibration and more.
- **Your typing speed** in the space bar, if you want: of the whole line, with the time that mistakes took.
- **Private.** The app has no internet permission. Passwords never reach the engine, and private mode learns nothing. Who wants to
  help can let it save the swipes it misread, for a file to export.

## Install

Get the APK from [Releases](https://github.com/Noorquacker/NoorType/releases), open NoorType™, and follow the two steps at the top. Android 7 or later.

If you came from Nintype, look at *Words in the top bar* and *Motion* in the settings.

## Build

You need the Android SDK, JDK 17, the NDK (r27) and Rust from [rustup](https://rustup.rs), which gets the right version by itself.

    ./gradlew :app:assembleDebug

`local.properties` takes `sdk.dir`, and if needed `noortype.ndkPath`.

The engine is written in Rust and also runs on a desktop:

    cd engine
    cargo test
    cargo run --release --example swipe -- hello keyboard

## Where things are

- `engine/`: turns touches into words. [CLAUDE.md](CLAUDE.md) has a map of it.
- `app/`: the keyboard, in plain Java without libraries.
- `tools/`: scripts that make the word list and the emoji list.

## Relation to Nintype

NoorType™, known as EightType until 0.0.4, is an independent project and not connected to Nintype or its author. To feel the same, its engine was written anew after taking Nintype's
Android version apart: it works in the same way, and the numbers that weigh its scores (`engine/src/tuning.rs`) are the same. This
repository contains none of its code, word lists, graphics or sounds. Nintype and its successor
are sold for iOS: if you have an iPhone, get those.

## License

GPL-3.0-or-later, see [LICENSE](LICENSE). The data comes from others, see [THIRD_PARTY.md](THIRD_PARTY.md).
