# Data safety form: answers

DRAFT for the owner. Answers for Play Console > App content > Data safety. Each answer has the evidence in the code, so it can be re-checked before every release. Anything marked `[verify in Play Console]` is about how the form or Google's rules work today, which cannot be checked from the code: read the on-screen help next to each question.

## The basis for every answer

Play counts data as **collected** when it is sent off the user's device (to the developer or to anyone else), and as **shared** when it goes to a third party. Data that the app only processes or stores on the device is not collected. [verify in Play Console: the definitions in the form's help text]

This app does not send anything off the device. It has no network access, and it starts no other app with user data (its only intents open its own settings screen and Android's keyboard settings).

| Evidence | Where |
|---|---|
| The only permission is `VIBRATE`. No `INTERNET`, no `ACCESS_NETWORK_STATE`. | `app/src/main/AndroidManifest.xml`, and `aapt2 dump permissions` on the release APK prints only `android.permission.VIBRATE` |
| No network code | no `HttpURLConnection`, `Socket`, `WebView` or `URL(` anywhere in `app/src/main` |
| No libraries | `app/build.gradle.kts` has no runtime dependency (only `testImplementation("junit:junit")`), so no analytics, ads or crash-reporting code |
| No backup | `allowBackup="false"`; `data_extraction_rules.xml` and `backup_rules.xml` exclude all files, preferences and databases; `ReleaseHygieneTest` checks this |

## Section 1: Data collection and security

| Question | Answer | Evidence |
|---|---|---|
| Does your app collect or share any of the required user data types? | **No** | Nothing leaves the device (table above). |
| Is all of the user data collected by your app encrypted in transit? | Not asked, or "not applicable", when nothing is collected [verify in Play Console] | No data is transmitted. |
| Do you provide a way for users to request that their data is deleted? | If the form asks: **Yes**. Users delete it themselves on the phone, and nothing is held by the developer. | In-app actions "Forget learned words" and "Clear clipboard history" (`SettingsActivity.kt`), Android "Clear storage", and uninstall. See the privacy policy. |
| Data deletion URL | Not needed, no data is collected [verify in Play Console] | |
| Does the app let users create an account? | **No** | No sign-in code. |
| Independent security review (optional badge) | **No** | None done. |
| Committed to follow the Play Families Policy | **No** (the app is not designed for children) [owner to confirm with the target audience in `store-listing.md`] | |

If the form still shows the data types list after "No", answer **not collected** for every category. The categories most likely to be questioned for a keyboard:

| Data type | Answer | Evidence |
|---|---|---|
| Messages (emails, SMS, other in-app messages) | Not collected | Typed text is processed in memory by `InputController`; the only things written to disk are the learned words and pairs, the user's own shortcuts and pinned clips, all in `filesDir` and never sent. |
| Autofill suggestions (a code from a text message, a saved login) | Not collected | The keyboard only shows chips that the phone's autofill service makes: Android keeps their content from the keyboard, and the service fills the field when one is tapped. `KeyboardService.onInlineSuggestionsResponse` turns each into a view and never reads it. Once a chip is tapped, its text is in the field and is handled like any other typed text (see the rows above and below). No SMS, notification or accessibility permission is used. |
| Other user-generated content (what the user types) | Not collected | Same as above. |
| App activity: app interactions, in-app search history, other user-generated content | Not collected | No analytics. Interactions are not logged unless the user switches on the optional Diagnostic Log (off by default), which writes feature names and counts, never typed text, to the local system log only. |
| Audio files, voice or sound recordings | Not collected | No `RECORD_AUDIO` permission. The mic key calls `switchInputMethod` to another keyboard's voice subtype (`KeyboardService.startVoice`). |
| Photos and videos | Not collected | A copied picture is never opened; only its address is passed to the target app (`KeyboardService.pasteImage`, `ImageClip`). No storage or media permission. |
| Contacts, Calendar, Files and docs | Not collected | No such permission, no `ContactsContract` or `MediaStore` use. |
| Location (approximate or precise) | Not collected | No location permission or `LocationManager` use. |
| Personal info (name, email, address, user IDs, phone) | Not collected | No account, no form that sends anything. |
| Financial info, Health and fitness | Not collected | None used. |
| Web browsing history | Not collected | The app does not see the browser; it only sees the focused text field. |
| Device or other IDs (including advertising ID) | Not collected | No `ANDROID_ID`, `AdvertisingId` or `TelephonyManager` use. The system state it reads, none of it an identifier and none of it stored or sent: the haptic-feedback setting (`KeyHaptics`); the default input method and whether this keyboard is enabled (`SettingsActivity`, to tick off the set-up steps); the enabled keyboards and their subtypes, to find a voice typing keyboard for the mic key (`KeyboardService.findVoiceTarget`); whether the phone is locked (`KeyboardService.deviceLocked`); whether an accessibility service such as a screen reader is on (`AccessibilityManager` in `KeyboardView`); and the window metrics, for the strip under the keys (`KeyboardView`). |
| App info and performance (crash logs, diagnostics, other performance data) | Not collected | No crash SDK. A few numeric or error-name lines, and the optional Diagnostic Log's event lines, go to the local system log only (see the privacy policy). Android vitals data comes from Google, not from the app. |

## Section 2: Data usage and handling (only shown if something is collected)

Not applicable. If Play Console forces it, nothing is collected, nothing is shared, no purpose applies.

## Other declarations in App content

| Declaration | Answer | Evidence |
|---|---|---|
| Privacy policy URL | Required. Publish `privacy-policy.md` on a public page and paste its URL. | A keyboard handles what users type, so Play expects a policy even when nothing is collected. [owner to publish; see `CHECKLIST.md`] |
| Ads | **No ads** | No ad code. |
| App access | All functionality is available without logins or special access. Add a note for the reviewer that the keyboard must be turned on in Android Settings > System > Keyboard (the app's first screen walks through it). [verify in Play Console] | `SetupSteps.kt`, `SettingsActivity.kt` |
| Advertising ID | **The app does not use it** | No `AD_ID` permission in the manifest. |
| Government app, Financial features, Health, News, COVID-19 tracing | **No** to each | None of these. |
| Account deletion | Not applicable | No accounts. |
| Foreground service, exact alarm, photo and video, full-screen intent, other restricted-permission declarations | None to declare | `VIBRATE` is a normal permission with no prompt and no declaration. No foreground service, alarm or media permission in the manifest. |
| Query all packages (`QUERY_ALL_PACKAGES`) | **Not used** | The manifest has only a narrow `<queries>` entry for the `android.view.InputMethod` action, so the mic key can see which other keyboards are enabled. It is not the permission and needs no declaration. [verify in Play Console] |

## Input-method (keyboard) specific points

No separate keyboard-only form could be identified from the code side. These are the points a reviewer of a keyboard looks at, and where the app stands:

1. **Typed text is the most sensitive data a keyboard sees.** Play's User Data policy asks for a privacy policy and honest disclosure. The policy in `privacy-policy.md` states what is read, what is kept and for how long, and that nothing leaves the phone. [verify in Play Console]
2. **No accessibility service.** The manifest declares no `AccessibilityService`, so the Accessibility API declaration does not apply.
3. **No microphone.** The mic key hands over to another keyboard; this app never records. Say this in the policy (it does) so a reviewer who sees the key understands it.
4. **Clipboard.** The app reads the primary clip only as the active keyboard (`ClipboardManager` listener in `KeyboardService.onCreate`), keeps it in memory, saves only pins, and skips copies marked `android.content.extra.IS_SENSITIVE`, password fields, incognito fields and a locked phone. One exception, with its own switch ("Paste Code Button"): a sensitive copy that is entirely a 4 to 8 digit code is held in memory for 2 minutes so the bar can offer a "Paste code" button (`OneTimeCode`, `KeyboardService.readClip`); the digits are never drawn, recorded, saved or logged. A sensitive copy is read only to test whether it is such a code (and only with that switch on), then dropped unseen if it is not. This is covered in the policy. No separate declaration is known to exist. [verify in Play Console]
5. **Service binding.** `KeyboardService` is exported and protected by `android.permission.BIND_INPUT_METHOD`, which only the system holds, as Android requires for keyboards.
6. **Backups are off**, so typed-word statistics cannot reach Google's cloud backup.
7. **Target API.** `targetSdk` is 36. Play's minimum target level for new apps changes every year, so check it on the day of upload. [verify in Play Console]
