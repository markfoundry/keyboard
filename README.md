<p align="center">
  <img src="docs/brand/icon.png" width="120" alt="Keyboard (working name) icon">
</p>

<h1 align="center">Keyboard (working name)</h1>

An Android keyboard for people who want typing to stay out of the way: 16 languages, autocorrect with undo, glide typing,
next-word suggestions and a clipboard history. Small, fast, and it never uses the network (no `INTERNET` permission).
Design doc with mockups: [`docs/design.html`](docs/design.html).

Website: <https://markfoundry.github.io/keyboard/>

## Build

Needs JDK 17 or newer (the one bundled with Android Studio works) and the Android SDK:

```sh
./gradlew :app:testDebugUnitTest      # JVM unit tests (engine, input controller, layouts, languages, clipboard, themes, set-up rules, font subset)
./gradlew :app:assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:assembleRelease        # shrunk build, app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleRelease -PlauncherIcon=false   # the same, without an app-list icon (see below)
./gradlew :app:bundleRelease          # the Google Play bundle, app/build/outputs/bundle/release/app-release.aab (see docs/play/RELEASING.md)
```

Toolchain: Gradle 9.1.0, AGP 9.0.1, Kotlin 2.3.20, minSdk 30, target 36.
`local.properties` (not committed) needs `sdk.dir`.

The release APK is about 7.1 MB, and the Play bundle about the same. It was 1.6 MB with English and Hinglish only: the
14 other languages add a word list and a next-word table each.

### App-list icon

The icon is on by default, so a new user can find the app. `-PlauncherIcon=false` builds without it: the Gradle property sets the
manifest default of `LauncherAlias`, and Settings then offers a "Show in Apps" switch (it is not offered when the icon is on by
default). Only `true` and `false` are accepted; anything else stops the build. Every release bundle task (`bundleRelease`, the Play build) refuses `false`. The flag is for the author's own phone and must not
go in `gradle.properties` (`ReleaseHygieneTest` fails if it does). Hiding only works as "never on by default": since Android 10 an
app that asks for a permission and has a launcher entry that is on by default keeps a plain App Info icon even after the entry is
switched off at run time.

### Signing

The release APK is signed with the **debug key** unless a `keystore.properties` exists, and then `assembleRelease` ends with
a loud warning. Keep it that way for local builds: the copy installed on the phone is signed with the debug key, and Android
refuses to update an app to a build signed with a different key, so switching means uninstalling first, which wipes the
learned words and settings. The Play bundle is different: Google Play rejects a debug-signed bundle, so `bundleRelease` (and
every other task that makes or signs the release bundle) stops the build unless `keystore.properties` exists and points at the
upload key: see [`docs/play/RELEASING.md`](docs/play/RELEASING.md). A `keystore.properties` that names the debug key (a
`keyAlias` of `androiddebugkey`) counts as the debug key for both.

To sign with another key, create `keystore.properties` in the repo root (gitignored, as are `*.keystore` and `*.jks`)
with four properties: `storeFile` (for example `storeFile=/absolute/path/to/release.keystore`), `storePassword`,
`keyAlias` and `keyPassword`. `storeFile` may also start with `~/` or be relative to the repo root. If the file exists
but is empty or incomplete, or the keystore is missing, the build stops with a message instead of silently falling back.

Never commit a keystore or `keystore.properties`.

Check which key signed a build:

```sh
"$ANDROID_HOME/build-tools/36.0.0/apksigner" verify --print-certs app/build/outputs/apk/release/app-release.apk
```

A build signed with the debug key shows `CN=Android Debug`.

## What it does

Typing: the language's own letter layout (QWERTY unless a language needs another), numbers, symbols, accents on long-press,
key preview bubble, shift and caps lock, space-bar trackpad, held delete (by character, then by word), auto-capital,
double-space full stop, one-handed mode (hold the emoji key). On the numbers and symbols pages a punctuation mark followed by
space puts the letters back, as on an iPhone; digits and marks like `-`, `/`, `@` and `$` do not. Sending also does it: the send key, or an app that empties the field after
its own send button.
Smart text: autocorrect with undo, distance-2 corrections ranked by key proximity, words run together are split,
next-word suggestions, smart punctuation, text replacement shortcuts, learned words. Smart punctuation turns `--` into an
em dash and `...` into an ellipsis in every language; the quotes follow the language: curly for English and Hinglish, „German“
and «French», straight in the other twelve. Emoji suggestions in the bar work in English and Hinglish only. Emoji shortcodes work in every language: type a colon and a word (`:eyes`, `:lol`) and the bar shows the best three matches, a tap swaps them in, and `:fire:` types the emoji when the name is exact (a switch in settings).
Also: glide typing with a live trail, emoji page with search, recents and skin tones, a clipboard history (below), autofill
chips (below), and layouts that follow the field (email, web address, number, decimal, phone). Nothing leaves the phone.

### Autofill chips

Where the phone's autofill service has something for the open field (the code from a text message, a saved login), the keyboard
shows it as a chip over the suggestion bar and the service fills the field when it is tapped. The keyboard asks for the chips
through Android's inline suggestions (`supportsInlineSuggestions`, `KeyboardService.onCreateInlineSuggestionsRequest`), dressed in
its own look (`ChipStyle`), and Android keeps their content from it, so it needs no SMS or notification permission and cannot read
them (once a chip is tapped its text is in the field, and is handled like any other text there). Whether a chip appears is up to the service: a code from a text message shows only where the phone's autofill service offers
one. Settings > Typing > Autofill Suggestions turns it off. Debug builds carry `DebugAutofillService`, a stand-in service for trying
it (see "Try it on the emulator").

### Diagnostic log

Settings > Privacy > Diagnostic Log (off by default) makes the keyboard write short event lines to the system log, so a change can
be checked on a real phone: the field that opened (input type, action, which typing aids are on), the numbers page going back to
letters and why, an app emptying the field, a shortcode's matches, the autofill chips Android offered, the latest copy's
flags and age (marked sensitive, a picture, put away, a one-time code: each a yes or no, and its age in seconds), how long the
dictionary, the keyboard view and the first frame took to come up. A line holds counts,
lengths and positions, never a letter, a word, an emoji, copied text or an app name (`TraceTest` scans every `Trace.event` call
for that). Read them with `adb logcat -d -s KBEvents`. The privacy policy says the same.

### Languages

16, each offered only when its word list `assets/dict/<id>.bin` is in the build: English, Hinglish (Hindi in Roman letters),
Spanish, French, German, Portuguese (Brazil), Italian, Dutch, Turkish, Polish, Swedish, Romanian, Czech, Danish, Norwegian
Bokmål and Finnish. Each has its own word list, next-word table and learned words (Hinglish shares English's), and its own keys:
QWERTY, QWERTZ for German and Czech, AZERTY for French, Turkish Q, Nordic (å ö ä for Swedish and Finnish, æ ø for Danish and
Norwegian) and Spanish with ñ. Email and web address fields always get plain English keys.

- Switch on any number of them in Settings > Languages. A new install starts with the phone's language when it is one of these,
  English, and Hinglish on a phone set to India.
- Hold the emoji key and let go on the globe to go to the next language, in the order they were switched on. The space bar
  names the new language for a moment. There is no extra row under the keys.
- A word of another switched-on language is never marked unknown or corrected. Suggestions and next words still come from the
  language being typed in, so there is no mixed-language typing without switching. Hinglish is the exception: its list already
  holds every English word.
- Engines are built in the background when a language is first used; at most two are held, so two languages switch instantly
  and a third is rebuilt when it is chosen.
- Sources, sizes, measurements and known limits of the data: [`tools/LANGUAGES.md`](tools/LANGUAGES.md).

### Clipboard history

Hold the emoji key, slide to the clipboard cell and let go. The list holds up to 30 copies for 60 minutes, newest first, with up
to 20 pinned clips on top that do not expire. A copy of text already in the list moves it to the top (dedupe); a copy of over
5,000 characters is not kept. Tap a row to paste it, tap its pin to pin or unpin it, or delete it with its button or a swipe to
the left. TalkBack gets a "Clipboard" action on the emoji key. The separate "Clipboard in the Bar" offer (the latest copy, for two
minutes) has its own switch. It is drawn as iOS draws a suggestion: a flat cell in the right-most slot, "From clipboard" over the text, between hairlines.

On a number pad, which has no bar, an ordinary copy that is only a 4 to 8 digit code is offered over the middle key column, in that same flat cell, with the digits grouped (481 516). A one-time code is the one sensitive copy the bar offers. When an app marks a copy sensitive (a message's "Copy code" does) and
the whole copy is 4 to 8 digits, the bar shows "Paste code" in that cell for two minutes, on the number pad too.
The digits are never drawn, recorded or logged, and a sensitive copy that is not a code is dropped unseen. It has its own
switch, Settings > Clipboard > Paste Code Button (with it off a sensitive copy is not looked at at all), and is not offered in
a text password field.

Privacy, in plain terms:

- History is **on by default**, and can be switched off in Settings > Clipboard. The text is kept in memory only.
- A clip expires after 60 minutes.
- Nothing is recorded from a copy that the app marked as sensitive (a one-time code on offer as "Paste code" is held in
  memory for two minutes and not recorded), nor while a password or incognito field is open, nor while the phone is locked.
- A pin is saved only when you tap the pin. Pinned text is then stored as plain text in `filesDir/clip_pins.txt`, which is deleted
  when the last pin is removed and by Settings > Clear clipboard history.
- The list, and the cell that opens it, are hidden while the phone is locked.

Known limits:

- Anyone holding the unlocked phone can open the last hour of copies.
- An app that does not set the sensitive flag on its copies is still recorded.
- A copy made outside a text field (for example on an incognito web page) is recorded.
- Unpinned history ends whenever the keyboard service is destroyed (for example when the mic key hands over to voice typing).

One more file, `filesDir/clip_seen.txt`, holds the timestamp of the last copy the keyboard looked at: a number, no text. It is
written on every new copy, even with History off, and it survives Settings > Clear clipboard history. Both are on purpose: a copy
made while the switch is off never turns up in the list when it is switched on, and a cleared clip does not come back from the
unchanged clipboard. The file domain, which holds both files, is excluded from cloud backup and
device transfer.

### Settings

Reached from the app-list icon, the gear on the emoji key's hold strip, or the keyboard's entry in the phone's keyboard list.
From the top: a guided set-up card (turn it on, choose it, try it) that shrinks to "Keyboard is ready" once something has been
typed, a field to try the keyboard, a Tips card, Languages, Look, Feel, Typing, Clipboard, the voice key, text replacements,
"Forget learned words" (asks first) and an About card (version, one privacy sentence, licence credits).

- Look: Theme is Classic, Midnight (true black), Paper or High contrast. Classic keeps the Automatic, Light and Dark choice. Six
  accent colours, and five keyboard heights. Every look and accent is contrast-tested (`ThemeTest`).
- Feel: haptic feedback and its strength, and an optional key click sound.
- Look, feel and typing options take effect on a keyboard that is already open, not only on the next field.
- The screen is plain framework views. Controls carry descriptions for a screen reader, touch targets are at least 48 dp and
  large text wraps instead of clipping.

## Layout

| Path | What |
|---|---|
| `app/.../ui/` | `KeyboardView` (draws everything, tracks fingers), `KeyboardRoot` (lays the autofill chips over the bar) and `ChipStyle` (their look), layouts, `Theme` (four looks, six accents, plain colour data) and `Swatches` (the picker's tiles), `ClipboardPage` and `ClipboardPainter`, emoji grid, fonts, key clicks and haptics |
| `app/.../ime/` | `InputController` (all typing rules, unit-tested), `KeyboardService` (Android glue), `LanguageEngines` (one word engine per language, two held at most), `OtherWords` (the word lists of the other languages switched on), `ClipboardCoordinator` (what is recorded and shown), `ChipBatches` (which autofill answer may reach the bar), field rules, smart punctuation, text replacements |
| `app/.../engine/` | `Dictionary`, `Suggester` (+ `DeleteIndex`, `TypingCost`), `NextWords`, `GlideMatcher`, `EmojiIndex`, `UserWords`, `Language` (the 16 languages and the rules for choosing them), `LetterLayout` (the key layouts), `ClipboardHistory` (clips, pins, expiry) |
| `app/.../SettingsActivity.kt`, `Prefs.kt`, `SettingsInfo.kt`, `SetupSteps.kt` | the settings screen (plain framework views), the preferences it shares with the keyboard, and the set-up, tips, About and icon-switch rules as plain functions |
| `app/src/main/assets/` | dictionaries (`dict/<id>.bin` and `<id>.next.bin` per language), emoji names (`emoji/`), the Inter subset (`fonts/`, see its `README.txt` to regenerate) |
| `app/src/main/res/` | launcher icon (adaptive, with a themed layer), backup rules, input-method definition |
| `app/src/debug/` | `FieldsDebugActivity`: fields of every type, debug builds only |
| `tools/` | `build_dict.py`, `build_next.py`, `build_hinglish.py`, `build_emoji.py` (assets; rebuild next after the dictionary), `langs.py` and `corpus.py` (per-language settings and Tatoeba counts), `language_report.py`, `glide_dataset.py`; `LANGUAGES.md` has the data sources and limits |

## Testing

- `./gradlew :app:testDebugUnitTest` runs 642 JVM tests. Three skip themselves: the two in `GlideRealSwipeBenchmark` (they need
  `GLIDE_DATASET`, the second also `GLIDE_TUNE`) and `LanguageBenchmark.typoBenchmark` (opt in with `LANGUAGE_BENCH=1`). Tests
  that read the shipped dictionaries and the font run again whenever `src/main/assets` changes.
- The JVM tests cover the engine, the typing rules in `InputController`, the key layouts of every language, the clipboard
  rules, the contrast of every look and accent (`ThemeTest`), the set-up rules and what a release must keep true
  (`ReleaseHygieneTest`: backup rules, manifest permissions, no icon flag in `gradle.properties`). They do not draw or touch
  anything: the view, the service, the settings screen and the icon are checked by hand on a phone or emulator. The debug
  build adds `FieldsDebugActivity` for that.
- The data tools have their own tests: `python3 -I -B -m unittest discover -s tools -p 'test_*.py'`.
- Before a release, confirm the build asks for nothing but the key buzz and has the expected signer:
  `tools/check-release-permissions.sh` runs `aapt2 dump permissions` on the release APK and fails unless the only permission
  is `android.permission.VIBRATE`.
- CI (`.github/workflows/ci.yml`) runs the unit tests, the release build and that permission check on every push and pull
  request to `main`.

### Measuring quality

- Autocorrect: `CorrectionsBenchmark` prints the report, `CorrectionsTest` holds the gates. The typo sample and the guard list
  are in `app/src/test/resources/corrections`: 106 hand-written typos (plus 7 run-ons that need a split) and 573 valid words
  that must not be changed.

  | | before the retune | now |
  |---|---:|---:|
  | Sample typos fixed on space (n=106) | 86.8% (92) | 94.3% (100) |
  | Right word among the top 3 | 100% | 100% |
  | Held-out third of the sample (n=35) | 80.0% (28) | 91.4% (32) |
  | Valid words wrongly changed (of 573) | 35 | 19 (23 when capitalised at a sentence start) |
  | The same sample typed in Hinglish mode | 84.9% | 92.5% (top 3: 99.1%) |

  The weights were tuned on two thirds of the sample and of the guard list (every third entry is held out), so the held-out
  row is the fairer number. The sample is small: one typo is about one point. It is a precision-for-recall trade-off, not a net
  gain in every class: a word of up to six letters now needs a surer fix (threshold 0.20 to 0.23), so short rare Hinglish words
  are fixed a little less often, and omissions and neighbour-key insertions are net negative as classes.
  A second trade-off: in a field that capitalises every word (not a person-name field), the automatic capital is read like a
  sentence start, so a rare name typed there can be changed into a common word. A probe of 30 names changed 4: Sagar to Sugar,
  Meera to Meets, Bjorn to Born and Karan to Karen. Person-name fields have autocorrect off, and a capital you chose with shift in
  the middle of a sentence is kept.
- Languages: `LanguageBenchmark` (opt-in, see above) types seeded slips of each dictionary's 1,500 most frequent words of 4 to 12
  letters, with the engine built as it ships (the language's own layout, accent search and lowercasing). Across the 15 languages
  it scores top-1 86.4% (Norwegian) to 91.7% (Polish) and top-3 96.7% (Danish) to 98.3% (Polish), English 88.0% and 97.3%, and
  autocorrect applies the right fix on 77.7% to 84.3% of the slips. Accent-dropped spellings (top-1 / top-3) are best in Spanish
  and Turkish (100 / 100) and weakest in Danish (91 / 95) and Norwegian (93 / 96). An earlier version of this test built the
  engine without its language, so figures written before 2026-12-05 evening read lower; `tools/LANGUAGES.md` has the table.
  On held-out Tatoeba sentences the next-word table has the real next word among its three 21.6% to 28.5% of the time, and
  Turkish (86.6% of words known) and Finnish (84.6%) are the weakest dictionaries. Tatoeba is short everyday sentences, so these
  numbers say little about longer or formal text.
- Glide on real swipes (opt-in, needs the "How We Swipe" dataset converted with `tools/glide_dataset.py`):
  `GLIDE_DATASET=/path ./gradlew :app:testDebugUnitTest --tests '*GlideRealSwipeBenchmark*'`.
  Held-out result when it was tuned: top-1 84.3%, top-3 93.6% (traces were filtered to swipes near the right letters).

## Rules for this repo

- No runtime dependencies beyond the Kotlin stdlib. Size and startup time are the product.
- No `INTERNET` permission (only `VIBRATE`, for the key buzz), and app data (learned words, text shortcuts, pinned clips,
  settings) is excluded from cloud backup and device transfer.
- Clipboard text lives in memory; only pinned clips reach disk, and copied text is kept out of logs.
- Every look and accent passes the contrast bars in `ThemeTest`.
- A language is data: its entry in `engine/Language.kt` plus `dict/<id>.bin` (and `<id>.next.bin`); it is offered only when the
  word list is shipped.
- No GPL code, so it stays publishable if that ever changes.
- No assets from other products: no proprietary fonts, icons or sounds, and the name mentions no other company or product.

## Licences

The code in this repository is (c) 2026 Priyanshu Garg, under the [PolyForm Strict License 1.0.0](LICENSE): personal and other noncommercial use is fine. Sharing it or changing it is not, unless the owner agrees; a pull request to `main` is always welcome (see [`CONTRIBUTING.md`](CONTRIBUTING.md)).

Third-party parts keep their own licences. Data sources and licences are listed in [`NOTICE`](NOTICE). The About card in Settings shows the credits (word lists, next-word
data, Hinglish data, emoji names, typeface), each with its licence link and what was changed. In short:

- AOSP LatinIME word lists (Apache-2.0) for English and the 14 other languages (`NOTICE` entries 1 and 7; the licence text is in
  `licenses/Apache-2.0.txt`). The autocorrect edit costs in `engine/TypingCost.kt` are adapted from LatinIME's scoring
  parameters (same project and licence).
- Tatoeba sentences (CC BY 2.0 FR) for the next-word tables of English and the 14 other languages, for the English pairs in the
  Hinglish table, and for words those lists add (entries 2, 7 and 8). Only word and word-pair counts are kept; no sentences are
  in the app.
- COMI-LINGUA by LingoIITGN (CC BY 4.0) for the Hinglish words and next-word table, merged with the English list and pairs above
  (entry 5).
- Unicode emoji data (Unicode License v3) and Inter (SIL OFL 1.1, subset; full text in `app/src/main/assets/fonts/OFL.txt`).
- The "How We Swipe" dataset (MIT) only to tune and measure glide typing; it is not in the repo or the app (entry 4).

## Try it on the emulator

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.markfoundry.keyboard/.ime.KeyboardService
adb shell ime set com.markfoundry.keyboard/.ime.KeyboardService
```

Autofill chips need an autofill service that offers something. The debug build has a stand-in, `DebugAutofillService`: it offers a
code "From Messages" to the `otp` field of `FieldsDebugActivity` and two saved logins to its `login` field.

```sh
adb shell settings put secure autofill_service com.markfoundry.keyboard/.DebugAutofillService
adb shell am start -n com.markfoundry.keyboard/.FieldsDebugActivity --es focus text    # opens the keyboard
adb shell am start -n com.markfoundry.keyboard/.FieldsDebugActivity --es focus otp     # a chip on the number pad; "login" gives two
```

Open some other field first: Android asks a keyboard for chips as a field takes focus, and one that is still starting misses the
request. Do not reinstall the app between the two steps, and do not `force-stop` it (the phone then falls back to its own
keyboard: run `ime set` again). If chips stop appearing after the keyboard crashed, the system's chip renderer can be left stuck:
`adb shell am force-stop com.google.android.ext.services`, wait a few seconds and try again.
