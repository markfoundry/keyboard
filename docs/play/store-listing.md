# Store listing

DRAFT for the owner. The app name and the icon are the owner's decision, so they are placeholders here. Every claim below was checked against the code or the build; the check is in brackets where it is not obvious. Items marked `[owner to confirm]` or `[verify in Play Console]` cannot be checked from the repository.

## Title

Working title: **[app name]** (the app is called "Keyboard" in `strings.xml` until the owner decides). Play allows 30 characters. Do not put keywords, prices or the name of another product in it.

## Short description (80 characters at most)

```
Glide typing, 16 languages, clipboard history. No internet permission.
```

70 characters.

## Full description (4,000 characters at most)

```
A keyboard for Android that does its typing on your phone and nowhere else. It has no internet permission: the only permission it asks for is vibration, for the key buzz. This keyboard does not send what you type or what you copy anywhere.

TYPING
- Glide typing: slide a finger across the letters and lift. A live trail follows your finger.
- Autocorrect that you can undo with one tap on delete, and suggestions for the word you are typing and for the next one.
- It learns the words and names you use, on your phone only. A word is suggested once you have used it twice, so a one-off typo is not offered back to you. You can erase everything it learned in Settings.
- Text shortcuts: type "omw", get "On my way!" Your own list, up to 100.
- Smart punctuation, automatic capitals and a double space for a full stop. Each can be switched off.
- Hold the space bar to move the cursor like a trackpad. Slide the delete key left to select back by words and lines.
- One-handed mode: hold the emoji key and choose a side.
- The keys follow the field: email, web address, number, decimal and phone fields each get their own layout.

16 LANGUAGES
English, Hinglish (Hindi written in English letters), Spanish, French, German, Portuguese (Brazil), Italian, Dutch, Turkish, Polish, Swedish, Romanian, Czech, Danish, Norwegian Bokmål and Finnish. Each has its own word list, next-word suggestions and learned words, and its own keys: QWERTY, QWERTZ, AZERTY, Turkish Q and the Nordic layouts. Switch on as many as you like and hold the emoji key, then slide to the globe, to move between them. Words from your other languages are not marked as mistakes.

EMOJI
Emoji page with search, recents and skin tones. In English and Hinglish the suggestion bar can offer an emoji for the word you are typing.

CLIPBOARD
- Clipboard history under the emoji key: the last 30 copies for an hour, and up to 20 pinned clips that stay until you remove them.
- Nothing is recorded from a copy an app marks as sensitive, in password fields, in private or incognito fields, or while the phone is locked.
- The latest copy can also show at the end of the suggestion bar for two minutes. Hold it to put it away.
- Both are on by default and each has its own switch. "Clear clipboard history" removes everything, pins included.

AUTOFILL
- Where your phone's autofill service has something for a field, such as the code from a text message or a saved login, it shows above the keys. Your phone draws it and fills the field; the keyboard cannot read a chip, and once you tap one its text is in the field like anything you type. This needs no extra permission, and it has its own switch in Settings.

LOOK AND FEEL
- Four looks: Classic (light, dark or follows your phone), Midnight (true black), Paper and High contrast.
- Six accent colours and five key heights.
- Key buzz with adjustable strength, and an optional key click sound.

PRIVACY, IN PLAIN WORDS
- No internet permission, no accounts, no ads, no analytics.
- Learned words, shortcuts, pinned clips and settings stay in the app's private storage and are left out of Android backup and phone transfer.
- A microphone key can hand over to your phone's own voice typing keyboard. This keyboard never records anything and asks for no microphone permission.
- The source code is public, so you can read what it does: https://github.com/markfoundry/keyboard

SET UP
Open the app, tap "Open keyboard list", switch the keyboard on, then choose it. Android shows a standard warning when you turn on any keyboard; this one has no internet permission and does not send your text anywhere.

Needs Android 11 or newer.

Word lists come from the Android Open Source Project and the Tatoeba project, the Hinglish data from COMI-LINGUA, the emoji names from Unicode and the typeface from the Inter project. Licences and credits are in the app's Settings, under About.
```

## What is new (first release, 500 characters at most)

```
First release.
```

## Claims that were checked

| Claim | Where |
|---|---|
| 16 languages and their names | `engine/Language.kt`, 16 `dict/*.bin` in the bundle |
| Glide with a live trail | `README.md`, `GlideMatcher`, `KeyboardView` |
| Undo autocorrect with delete | `InputController.revert` |
| Learns words on the phone only, erase in Settings | `UserWords`, `SettingsActivity.confirmForget` |
| 100 shortcuts | `TextReplacements.MAX_ENTRIES` |
| Trackpad on space, slide delete to select | `Tips` in `SettingsInfo.kt` |
| Clipboard: 30 copies, 60 minutes, 20 pins, 2 minute bar | `ClipboardHistory`, `KeyboardService.CLIP_FRESH_MS` |
| Four looks, six accents, five heights | `Theme`, `HEIGHT_NAMES` in `Prefs.kt` |
| Emoji suggestions in English and Hinglish only | `README.md` (smart text section) |
| Autofill chips come from the phone's autofill service; the keyboard cannot read them | `KeyboardService.onInlineSuggestionsResponse`, `res/xml/method.xml` (`supportsInlineSuggestions`) |
| Only the vibration permission | release APK `aapt2 dump permissions` |
| Android 11 or newer | `minSdk = 30` |
| Public source | the repository is public |

## Claims left out on purpose

- No accuracy or speed numbers from the benchmarks: they are on short everyday sentences and say little about real typing.
- No "open source": the licence is PolyForm Strict (personal and noncommercial use), which is source-available, not open source.
- No other keyboard, company or phone brand is named, and nothing about "typing like" another product.
- No promise about future languages or features.

## Category and tags

- Category: **Tools**. [verify in Play Console: Tools and Productivity are both used by keyboards]
- Tags: Play offers a fixed list and a handful may be chosen. Look for ones close to "Keyboard", "Typing" and "Personalization". [verify in Play Console]
- Free, with no ads and no in-app purchases. A free app cannot be made paid later. [owner to confirm]

## Content rating questionnaire (IARC)

Play Console > App content > Content rating. Category: "Utility, Productivity, Communication or Other". [verify in Play Console]

| Question | Answer |
|---|---|
| Violence, blood, fear | No |
| Sexual content or nudity | No |
| Profanity or crude humour | No (the word lists are general vocabulary; the app produces no content of its own) |
| Controlled substances | No |
| Gambling or simulated gambling | No |
| Can users interact or exchange content with each other through the app? | No (the keyboard types into other apps; the app has no sharing or chat feature of its own) |
| Does the app share the user's location? | No |
| Does the app let users buy things? | No |
| Digital purchases, unrestricted internet access | No (no internet permission) |
| Does the app contain user-generated content? | No |

Expected result: the lowest rating in every system (for example PEGI 3, Everyone). [verify in Play Console]

## Target audience and content

- Target age groups: 13 and over (13 to 15, 16 to 17, 18 and over). Do not select any group under 13: that opens the Families Policy requirements and the app is not built for that. [owner to confirm]
- "Does the app appeal to children?" No.
- Ads: none.

## Graphics required, and what exists today

| Asset | Size and format | Exists today? |
|---|---|---|
| App icon | 512 x 512 px, 32-bit PNG, up to 1,024 KB, full square (Play rounds it) | **No.** The launcher icon is a vector placeholder (`ic_launcher_foreground.xml`, background `#1C1C1E`) and says so in its comment. A PNG must be drawn once the owner picks the icon. |
| Feature graphic | 1024 x 500 px, JPEG or 24-bit PNG, no transparency | **No.** `site/og.png` on `main` is 1200 x 630 and is a web preview, not this. |
| Phone screenshots | At least 2, up to 8. JPEG or 24-bit PNG, each side 320 to 3,840 px, longest side no more than twice the shortest. Several at 1080 px or more are better. [verify in Play Console] | **No.** The mockups in `docs/design.html` and the drawings on the website are not screenshots, and Play wants real screens. |
| 7-inch and 10-inch tablet screenshots | Same format, optional | No. Recommended, because the app does not block tablets. |
| Promo video | A YouTube link, optional | No. |

Screens worth capturing, from an emulator or the owner's phone with made-up text and no personal data:

1. The keyboard open in a plain note, with the suggestion bar showing.
2. A glide in progress with the trail drawn.
3. The emoji page.
4. The clipboard page with a few harmless clips.
5. Two of the looks, such as Midnight and Paper.
6. The Settings screen with the set-up card.

Do not show another keyboard, a phone brand's logo or system skin that names one, or any real message.

## Contact details (store settings)

- Email: [contact email] (shown publicly on the listing)
- Website: <https://markfoundry.github.io/keyboard/> [owner to confirm this is the live address]
- Privacy policy URL: [owner to publish `privacy-policy.md`, then paste the URL]
