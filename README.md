# Keyboard (working name)

An Android keyboard that types like the iPhone one. Small, fast, and it never uses the network (no `INTERNET` permission).
Design doc with mockups: [`docs/design.html`](docs/design.html).

## Build

The only JDK on this machine is the one inside Android Studio:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:testDebugUnitTest      # JVM unit tests (engine + input controller)
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # shrunk build, signed with the debug key locally
```

Toolchain matches the other AGP 9 project here: Gradle 9.1.0, AGP 9.0.1, Kotlin 2.3.20, minSdk 30, target 36.
`local.properties` (not committed) needs `sdk.dir`.

## What it does

Typing: QWERTY, numbers, symbols, accents on long-press, key preview bubble, shift and caps lock, space-bar trackpad,
held delete (by character, then by word), auto-capital, double-space full stop, one-handed mode (hold the emoji key).
Smart text: autocorrect with undo, distance-2 corrections ranked by key proximity, words run together are split,
next-word suggestions, smart punctuation (curly quotes, em dash, ellipsis), text replacement shortcuts, learned words.
Also: glide typing with a live trail, emoji page with search, recents and skin tones, and layouts that follow the field
(email, web address, number, decimal, phone). Light and dark. Nothing leaves the phone.

## Layout

| Path | What |
|---|---|
| `app/.../ui/` | `KeyboardView` (draws everything, tracks fingers), layouts, theme, emoji grid |
| `app/.../ime/` | `InputController` (all typing rules, unit-tested), `KeyboardService` (Android glue), field rules, smart punctuation, text replacements |
| `app/.../engine/` | `Dictionary`, `Suggester` (+ `DeleteIndex`, `TypingCost`), `NextWords`, `GlideMatcher`, `EmojiIndex`, `UserWords` |
| `app/.../SettingsActivity.kt` | set-up screen and options |
| `app/src/debug/` | `FieldsDebugActivity`: fields of every type, debug builds only |
| `tools/` | `build_dict.py`, `build_next.py`, `build_emoji.py` (assets; rebuild next after the dictionary), `glide_dataset.py` |

## Measuring quality

- Autocorrect: `CorrectionsBenchmark` plus the typo samples in `app/src/test/resources/corrections`.
- Glide on real swipes (opt-in, needs the "How We Swipe" dataset converted with `tools/glide_dataset.py`):
  `GLIDE_DATASET=/path ./gradlew :app:testDebugUnitTest --tests '*GlideRealSwipeBenchmark*'`.
  Held-out result when it was tuned: top-1 84.3%, top-3 93.6% (traces were filtered to swipes near the right letters).

## Rules for this repo

- No runtime dependencies beyond the Kotlin stdlib. Size and startup time are the product.
- No GPL code, so it stays publishable if that ever changes. Data sources and licenses are listed in `NOTICE`.
- No Apple assets: no SF font, icons or sounds, and the name must not mention iOS or Apple.

## Try it on the emulator

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.markfoundry.keyboard/.ime.KeyboardService
adb shell ime set com.markfoundry.keyboard/.ime.KeyboardService
```
