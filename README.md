# Keyboard (working name)

An Android keyboard that types like the iPhone one. Small, fast, and it never uses the network (no `INTERNET` permission).
Design doc with mockups: [`docs/design.html`](docs/design.html).

## Build

The only JDK on this machine is the one inside Android Studio:

```sh
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
./gradlew :app:testDebugUnitTest      # JVM unit tests (engine, input controller, layouts, font subset)
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # shrunk build, app/build/outputs/apk/release/app-release.apk
```

Toolchain matches the other AGP 9 project here: Gradle 9.1.0, AGP 9.0.1, Kotlin 2.3.20, minSdk 30, target 36.
`local.properties` (not committed) needs `sdk.dir`.

### Signing

The release build is signed with the **debug key** unless a `keystore.properties` exists. Keep it that way for now: the
copy installed on the phone is signed with the debug key, and Android refuses to update an app to a build signed with a
different key, so switching means uninstalling first, which wipes the learned words and settings.

To sign with another key, create `keystore.properties` in the repo root (gitignored, as are `*.keystore` and `*.jks`)
with four properties: `storeFile` (for example `storeFile=/absolute/path/to/release.keystore`), `storePassword`,
`keyAlias` and `keyPassword`. `storeFile` may also start with `~/` or be relative to the repo root. If the file exists
but is incomplete, or the keystore is missing, the build stops with a message instead of silently falling back.

A copy of the debug keystore is kept outside the repo at `~/markLab/keyboard-signing/debug.keystore` (mode 600), so the
signing key survives a lost `~/.android`. To build with that copy, point `storeFile` at it and use the standard debug
credentials from the Android documentation. Never commit a keystore or `keystore.properties`.

Check which key signed a build:

```sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

A build signed with the debug key shows `CN=Android Debug`.

## What it does

Typing: QWERTY, numbers, symbols, accents on long-press, key preview bubble, shift and caps lock, space-bar trackpad,
held delete (by character, then by word), auto-capital, double-space full stop, one-handed mode (hold the emoji key).
Smart text: autocorrect with undo, distance-2 corrections ranked by key proximity, words run together are split,
next-word suggestions, smart punctuation (curly quotes, em dash, ellipsis), text replacement shortcuts, learned words.
Languages: English and Hinglish (Hindi in Roman letters). Hold the emoji key and let go on the globe to switch between them (no extra row under the keys), and Hinglish can be turned
off in settings.
Also: glide typing with a live trail, emoji page with search, recents and skin tones, and layouts that follow the field
(email, web address, number, decimal, phone). Nothing leaves the phone.

Settings (the launcher icon, or the keyboard's settings entry in the phone's keyboard list): set-up status, a field to try the keyboard, Hinglish, theme
(automatic, light, dark) and key height, haptic feedback and an optional key click sound, the typing switches, text
replacements, "Forget learned words" (asks first) and the licence credits. Look, feel and typing options take effect on a
keyboard that is already open, not only on the next field.

## Layout

| Path | What |
|---|---|
| `app/.../ui/` | `KeyboardView` (draws everything, tracks fingers), layouts, theme, emoji grid, fonts, key clicks |
| `app/.../ime/` | `InputController` (all typing rules, unit-tested), `KeyboardService` (Android glue), field rules, smart punctuation, text replacements |
| `app/.../engine/` | `Dictionary`, `Suggester` (+ `DeleteIndex`, `TypingCost`), `NextWords`, `GlideMatcher`, `EmojiIndex`, `UserWords`, `Language` |
| `app/.../SettingsActivity.kt`, `Prefs.kt` | the settings screen (plain framework views) and the preferences it shares with the keyboard |
| `app/src/main/assets/` | dictionaries (`dict/`), emoji names (`emoji/`), the Inter subset (`fonts/`, see its `README.txt` to regenerate) |
| `app/src/main/res/` | launcher icon (adaptive, with a themed layer), backup rules, input-method definition |
| `app/src/debug/` | `FieldsDebugActivity`: fields of every type, debug builds only |
| `tools/` | `build_dict.py`, `build_next.py`, `build_hinglish.py`, `build_emoji.py` (assets; rebuild next after the dictionary), `glide_dataset.py` |

## Testing

- `./gradlew :app:testDebugUnitTest` runs the JVM tests. Two benchmarks skip themselves unless `GLIDE_DATASET` (and
  `GLIDE_TUNE`) are set. Tests that read the shipped dictionaries and the font run again whenever `src/main/assets` changes.
- The JVM tests cover the engine, the typing rules in `InputController` and the key layouts. They do not draw or touch
  anything: the view, the service, the settings screen and the icon are checked by hand on a phone or emulator. The debug
  build adds `FieldsDebugActivity` for that.
- Before a release, confirm the build still has no permissions and the expected signer:
  `"$ANDROID_HOME/build-tools/36.0.0/aapt2" dump permissions app/build/outputs/apk/release/app-release.apk` should print
  only the package name.

### Measuring quality

- Autocorrect: `CorrectionsBenchmark` plus the typo samples in `app/src/test/resources/corrections`.
- Glide on real swipes (opt-in, needs the "How We Swipe" dataset converted with `tools/glide_dataset.py`):
  `GLIDE_DATASET=/path ./gradlew :app:testDebugUnitTest --tests '*GlideRealSwipeBenchmark*'`.
  Held-out result when it was tuned: top-1 84.3%, top-3 93.6% (traces were filtered to swipes near the right letters).

## Rules for this repo

- No runtime dependencies beyond the Kotlin stdlib. Size and startup time are the product.
- No `INTERNET` permission, and app data is excluded from cloud backup and device transfer.
- No GPL code, so it stays publishable if that ever changes.
- No Apple assets: no SF font, icons or sounds, and the name must not mention iOS or Apple.

## Licences

Data sources and licences are listed in [`NOTICE`](NOTICE) and shown in the settings screen (Licences), each with its
licence link and what was changed: the AOSP word list (Apache-2.0), Tatoeba (CC BY 2.0 FR), COMI-LINGUA (CC BY 4.0),
Unicode emoji data (Unicode License v3) and Inter (SIL OFL 1.1, subset; full text in `app/src/main/assets/fonts/OFL.txt`).

## Try it on the emulator

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.markfoundry.keyboard/.ime.KeyboardService
adb shell ime set com.markfoundry.keyboard/.ime.KeyboardService
```
