# Releasing to Google Play

DRAFT for the owner. Written from the build files in this repository; the parts about Play Console come from how it works today and carry `[verify in Play Console]` where the rule can change.

## What Play gets

- Command: `./gradlew :app:bundleRelease`, with no flags. Output: `app/build/outputs/bundle/release/app-release.aab` (about 7.1 MB).
- Never add `-PlauncherIcon=false` to it. That flag is for the owner's own phone; it hides the app-list icon. Every task that makes the release bundle stops with a message if it is given.
- The bundle is signed with the **upload key**, but only when `keystore.properties` exists (below). Without it, or if it names the debug key (`keyAlias` of `androiddebugkey`), every task that makes or signs the release bundle stops the build with a message, also under `-q`: Play rejects a debug-signed bundle, so one is never produced. (Only the release APK from `assembleRelease` may be debug-signed, for local use, and it ends with a loud `WARNING`.)
- The bundle holds all 16 languages, the emoji data, the typeface and the R8 mapping (`BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`), which Play uses to read crash reports. Language and screen-density splitting cannot drop any asset: the files are not in language or density folders, and the app has no translated or density-specific resources.
- The only permission is `VIBRATE`.

## One time: the upload key

Play App Signing keeps the real app signing key at Google. You sign each upload with a separate **upload key**. If the upload key is lost or leaks, Play can reset it for you; if there were no Play App Signing, the app would be lost. Enrol in Play App Signing (below).

1. Create the keystore, outside the repository. The folder `~/markLab/keyboard-signing/` already holds the debug keystore:

   ```sh
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   "$JAVA_HOME/bin/keytool" -genkeypair -v \
     -keystore ~/markLab/keyboard-signing/upload.keystore -storetype PKCS12 \
     -alias upload -keyalg RSA -keysize 2048 -validity 10000
   chmod 600 ~/markLab/keyboard-signing/upload.keystore
   ```

   `keytool` asks for the passwords and the name fields. Type the passwords at the prompt; do not put them on the command line. `-validity 10000` is about 27 years.

2. Back it up now, before the first upload: copy the keystore to two places that are not this laptop (for example an encrypted drive and the password manager's file storage), and keep the store password, the key password and the alias in the password manager. Check the backup opens: `keytool -list -keystore <copy>`.
3. Create `keystore.properties` in the repo root. It is ignored by git, as are `*.keystore`, `*.jks`, `*.p12`, `*.pfx` and `*.pepk`. It is a plain text file with four lines, each written as the property name, an equals sign and its value:

   | Property | Value |
   |---|---|
   | `storeFile` | the full path of the keystore, for example `/Users/<you>/markLab/keyboard-signing/upload.keystore` |
   | `storePassword` | the store password you typed in step 1 |
   | `keyAlias` | `upload` |
   | `keyPassword` | the key password you typed in step 1 (with a PKCS12 keystore it is the same as the store password) |

   Then `chmod 600 keystore.properties`. If the file exists but is empty, incomplete or points at a missing keystore, the build stops with a message. It never falls back silently.

Never commit the keystore or `keystore.properties`. Run `gitleaks detect --source . --no-banner --redact` before pushing.

## Every release: build and check

1. Raise the version (see "Versions" below).
2. Run the tests, then build the bundle:

   ```sh
   export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"
   ./gradlew :app:testDebugUnitTest
   ./gradlew :app:bundleRelease
   ```

3. The build must end with `BUILD SUCCESSFUL`. Without the upload key in `keystore.properties` it stops before it starts, with a message that says so.
4. Confirm who signed it. The Owner line must be the upload key, never `CN=Android Debug`:

   ```sh
   "$JAVA_HOME/bin/keytool" -printcert -jarfile app/build/outputs/bundle/release/app-release.aab
   ```

   Its SHA-256 fingerprint must match `keytool -list -v -keystore ~/markLab/keyboard-signing/upload.keystore -alias upload`. (`apksigner` does not read a bundle; it is for APKs.)
5. Confirm the permission list on a release APK built from the same code. It must be the package name and `android.permission.VIBRATE`, nothing else, and no `INTERNET`:

   ```sh
   ./gradlew :app:assembleRelease
   ~/Library/Android/sdk/build-tools/36.0.0/aapt2 dump permissions app/build/outputs/apk/release/app-release.apk
   ~/Library/Android/sdk/build-tools/36.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
   ```

6. Confirm the bundle is whole: `unzip -l app/build/outputs/bundle/release/app-release.aab` lists 16 `base/assets/dict/*.bin`, 16 `*.next.bin`, `emoji/emoji.tsv`, `fonts/Inter.ttf` and the `proguard.map`.
7. Tag the commit that was built, after the upload works: `git tag v<versionName>`.

## Versions

The two lines are in `app/build.gradle.kts`, in `defaultConfig`:

```kotlin
versionCode = 2
versionName = "0.2.0"
```

- **`versionCode` must be higher on every upload.** Play refuses a bundle whose `versionCode` it has seen before, in any track, even from a release that was never published. It is a whole number users never see. Raise it by one each time.
- `versionName` is the text users see. Any text works; follow `MAJOR.MINOR.PATCH`.
- The current values (2 and 0.2.0) have not been changed for Play. The first upload may use 2; every later one needs 3, 4 and so on.

## One time: Play Console

See `CHECKLIST.md` for every section to fill in. The order that works:

1. Create the app: name, default language, "App", "Free" (a free app cannot be changed to paid later), accept the declarations.
2. Fill in the sections in `CHECKLIST.md` that are not about a release (privacy policy, data safety, content rating, target audience, store listing). The text for most of them is in this folder.
3. **Play App Signing**: on the first upload Play asks how to sign. Choose "Let Google manage and protect your app signing key" (the default for new apps). You keep only the upload key. [verify in Play Console]
4. Upload to **Internal testing** first: Testing > Internal testing > Create new release > upload `app-release.aab` > release notes > Save > Review > Start rollout. Add testers on the Testers tab (an email list); they open the opt-in link on their phone and install from Play. Internal testing needs no review and is available within minutes. [verify in Play Console]
5. Check the **Pre-launch report** that Play makes for a testing upload. Its robot cannot turn a keyboard on, so it may report few real problems; read its crash list anyway.
6. Run a **closed test** (Testing > Closed testing) with real people. A personal developer account made after November 2023 may be required to run a closed test with a minimum number of testers (it has been 12) who stay opted in for 14 days in a row before it can apply for production access. Verify the current rule in Play Console before you plan the dates.
7. When the closed test is long enough, apply for production access (Dashboard), answer its questions, then create a **Production** release with the same or a newer bundle. Use a **staged rollout** (for example 20 percent) for the first release and widen it when the crash rate looks calm.

## A phone that gets the Play build

**The personal copy conflicts.** The keyboard on the owner's phone is signed with the debug key. A copy from Play is signed with Google's key, so Android refuses to update one into the other. Uninstall the personal copy first. The learned words, shortcuts, pins and settings are not backed up, so they are lost. (Keeping both would need a different `applicationId` for the personal build, a code change the owner has not asked for.)

Turn the keyboard on (the app's first screen is a three-step card):

1. Open the app. In "Turn on the keyboard" tap **Open keyboard list** and switch the keyboard on. Android warns that a keyboard may be able to collect what you type. Tap OK. That warning is standard for every keyboard.
2. In "Choose it" tap **Choose this keyboard** and pick it in the list.
3. In "Try it" tap the box and type a few words. The card shrinks to "Keyboard is ready".

Without Play, an APK can be installed with `adb install -r app-release.apk` then `adb shell ime enable com.markfoundry.keyboard/.ime.KeyboardService` and `adb shell ime set com.markfoundry.keyboard/.ime.KeyboardService`. To test the actual bundle on a phone, `bundletool build-apks --connected-device` makes the same split APKs that Play would serve (bundletool is not installed on this machine).

## First week watch list

Check once a day for the first week, and again after each update:

- **Android vitals** (Quality > Android vitals): user-perceived crash rate and ANR rate, for the whole app and by device and Android version. Play marks an app "bad behaviour" above fixed thresholds [verify the numbers in Play Console]. A keyboard that freezes is far more painful than other apps, so ANRs matter first.
- **Crashes and ANRs** (Quality > Crashes and ANRs): the stack traces are readable because the bundle carries its R8 mapping. Look for `KeyboardService`, `KeyboardView` and out-of-memory errors; the app holds at most two language engines at a time.
- **Ratings and reviews**: reply to every review in the first week. Typical keyboard problems: "cannot switch to it", "does not show in field X", a missing language, glide on a particular phone.
- **Pre-launch report** and **Policy status** (Policy and programs > App content): a policy message arrives by email and in the Console; answer within the time it gives.
- **Statistics**: installs against uninstalls in the first days. A high early uninstall rate usually means the set-up step was missed.
- If a release is bad: halt the staged rollout, fix, raise `versionCode`, and upload a new bundle. A published version cannot be taken back, only replaced.
