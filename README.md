# Slop Swipe Keyboard (Android test IME)

Kotlin `InputMethodService`: Thai (Kedmanee) and English (QWERTY) layouts, swipe typing with the SHARK2 decoder ported from `../swipe_decoder`,
a settings screen with a user dictionary, and Firebase Crashlytics for crash monitoring.

## Build & install

Needs JDK 17 (AGP 8.5) and the Android SDK (compileSdk 34). Gradle 8.7 comes via the wrapper.

```
cd android
export JAVA_HOME=<path to a JDK 17>
./gradlew :app:testDebugUnitTest      # decoder parity vs Python (th+en), KeyboardView touch->decoder, composing text
./gradlew :app:installDebug           # or take app/build/outputs/apk/debug/app-debug.apk
```

On the phone: open **Slop Swipe Keyboard** -> "เปิดใช้งานแป้นพิมพ์" -> switch it on -> "เลือกแป้นพิมพ์นี้".
Switch to other keyboards with the system's own keyboard switcher.

## Using it

- **TH / EN key** (bottom row) switches the swipe language; each has its own dictionary (Thai 61k words, English 50k).
- The swiped word is **underlined** (composing text). Backspace removes the whole word; tapping another candidate in the
  strip replaces it in place; typing or swiping again accepts it. English swipes add a space (setting); Shift on an
  English swipe capitalises the first letter.
- **Score display** (settings -> 3): under every candidate shows the total score and `l` (location distance) / `s` (shape
  distance); lower distance = closer to the finger path. Total = exp(-(l+s)) x user boost x frequency weight.

## Firebase Crashlytics

1. Firebase console -> add an Android app with package name `com.bitfactory.slopswipekeyboard`.
2. Download `google-services.json` into `android/app/` (it is git-ignored) and rebuild.
   Without the file the app builds and works, Crashlytics is simply off (settings screen says so).
3. Enable Crashlytics in the console. Check with settings -> "ส่ง non-fatal ทดสอบ" / "ทดสอบ crash"
   (a crash is uploaded the next time the app starts; reports take a few minutes to appear).

What is reported: uncaught crashes, caught decoder/dictionary-load errors as non-fatals, one "slow decode" (>150 ms)
non-fatal per process, custom keys (`dict_words`, `dict_load_ms`, `last_decode_ms`, `swipe_count`, `user_words`,
device/heap info), breadcrumbs per swipe (point count, candidate count, ms) and the tester name from settings.
**Never** reported: typed text, swiped words, user-dictionary words. Keep it that way: this is a keyboard.

## User dictionary

Settings -> "คำศัพท์ของฉัน": one word per line, optional boost (`สวัสดี 6`). Stored in `filesDir/user_dict.txt`
(`word<TAB>boost`, same format as `../data/user_dict.txt`). The keyboard picks up changes the next time a text field
is focused. Words not in the bundled dictionary are added; words with letters off the layout or all on one key are rejected with a reason.

## Layout of the code

| file | role |
|---|---|
| `decoder/Layout.kt`, `decoder/SwipeDecoder.kt` | port of `layout.py`, `geometry.py`, `decoder.py` (pure Kotlin, no Android) |
| `decoder/Dictionary.kt` | parsing of the bundled `assets/dict_th.tsv` and user-dictionary text |
| `ime/ComposingText.kt` | underlined last word: backspace-whole-word, candidate replace, pending space |
| `ime/KeyboardView.kt` | draws keys, tap vs swipe, converts touch to key-width units in the decoder's frame |
| `ime/SwipeInputMethodService.kt` | IME glue: dictionary load (background), decode (worker thread), commit, candidate replace |
| `settings/` | settings screen + `UserDictionary` |
| `CrashReporter.kt` | the only file that touches Firebase |

`../tools/gen_android_assets.py` regenerates `assets/dict_th.tsv`, `assets/dict_en.tsv` and the parity fixtures from the Python code
(English list: `../tools/build_en_dict.py` -> `../data/en_freq.tsv`).
If you change the layout or decoder parameters in Python, regenerate and re-run the unit test.

## Known limits

- Thai and English letter layers (+shift) and a small symbols layer. No emoji, no long-press alternates, no prefix prediction, no apostrophes in English swipes (`don't` is not in the list; add it as a user word if you type `dont`).
- English parameters are the Thai-tuned ones; synthetic swipes give top-1/top-5 of 91/99 (easy), 78/94 (medium), 51/74 (hard) %. Real fingers will differ.
- Swipes are disabled in password fields; tapping still works.
- Not yet run on a physical device or emulator. Verified: decoder vs Python, KeyboardView touch events -> decoder (Robolectric),
  composing-text behaviour against a real Editable. Not verified: the `InputMethodService` glue itself (focus changes, apps that
  ignore composing text and so show no underline), drawing on a real screen, haptics, Crashlytics upload.
