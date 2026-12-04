# Keyboard (working name)

An Android keyboard that types like the iOS one. Small, fast, and it never uses the network (no `INTERNET` permission).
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

## Layout

| Path | What |
|---|---|
| `app/.../ui/` | `KeyboardView` (draws everything, tracks fingers), layouts, theme |
| `app/.../ime/` | `InputController` (all typing rules, unit-tested), `KeyboardService` (Android glue) |
| `app/.../engine/` | `Dictionary`, `Suggester` (autocorrect + completions), `UserWords` |
| `app/.../SettingsActivity.kt` | set-up screen and options |
| `tools/build_dict.py` | builds the word list asset from the AOSP English list |

## Rules for this repo

- No runtime dependencies beyond the Kotlin stdlib. Size and startup time are the product.
- No GPL code (keeps open vs closed source undecided). Data sources and licenses are listed in `NOTICE`.
- No Apple assets: no SF font, icons or sounds, and the name must not mention iOS or Apple.

## Try it on the emulator

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable com.markfoundry.keyboard/.ime.KeyboardService
adb shell ime set com.markfoundry.keyboard/.ime.KeyboardService
```
