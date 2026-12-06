# Privacy policy

DRAFT for the owner to review before it is published. Items in square brackets are for the owner to fill in or confirm.

**App:** [app name] (Android package `com.markfoundry.keyboard`)
**Developer:** Priyanshu Garg
**Effective date:** [date of first release]
**Contact:** open an issue at <https://github.com/markfoundry/keyboard/issues>, or write to [contact email]

## The short version

- The keyboard has no internet permission. Android does not let an app without it use the network, so the keyboard cannot send anything anywhere: not what you type, not what you copy, not statistics, not crash reports.
- Everything it remembers stays in the app's private storage on your phone, and is excluded from Android backup and from phone-to-phone transfer.
- The developer does not receive, collect, store, sell or share any data about you. There are no accounts, no ads, no analytics and no third-party code in the app other than the Kotlin standard library.
- The only permission the app asks for is vibration, for the key buzz.

## What a keyboard can see, and what this one does with it

Like every keyboard, this one receives what you type in the text field that is open, and it reads the text just before the cursor in that field so it can correct and suggest words. It does this in memory, on your phone. It does not keep the text you type. The only things it keeps are listed in the next section. When you type in a password field, a number or phone field, or a field that asks for no personalised learning (for example a private or incognito window), nothing is learned from it (details below).

Android shows its own warning when you turn on any keyboard, saying that it may be able to collect everything you type. For this app the answer is in the first section of this policy: it has no way to send it off your phone.

## What is stored on your phone

All of the following is in the app's private storage. Other apps cannot read it, and it is not part of any backup.

1. **Learned words and word pairs**, one file per language (`user_words_<language>.txt`).
   - Words: lower-case words the keyboard did not know, made only of letters and apostrophes, up to 64 characters. A word is added after you type it more than once, or when you choose your own spelling in the suggestion bar, or when you undo an autocorrection to keep it. Digits, symbols, email addresses and web addresses are never stored.
   - Word pairs: which ordinary word you wrote after which (for example "good" then "morning"), to suggest the next word. These include words that were already in the dictionary, so the file is a small statistical record of the words you often write next to each other. It holds a count and a use marker for each entry, not the text of your sentences, and no times or dates.
   - At most 5,000 words and 10,000 pairs per language are kept. An entry you stop using fades and is removed. The least used entries are dropped first when the limit is reached.
   - Nothing is learned in password fields, in email address and web address fields, in search-style fields that ask for no suggestions, in number and phone fields, or in a field that asks for no personalised learning (incognito).
2. **Text shortcuts** you add yourself in Settings (a short word and the phrase it expands to, for example "omw" and "On my way!"), in `text_replacements.tsv`. Up to 100.
3. **Clipboard history**, if it is on (it is on by default):
   - Copies are kept in memory only, up to 30 of them, newest first. Each is removed 60 minutes after it was copied. A copy of more than 5,000 characters is not kept.
   - A clip you pin is saved as plain text in `clip_pins.txt` until you unpin it. Up to 20 can be pinned. Pins do not expire.
   - A second file, `clip_seen.txt`, holds one number: the time stamp of the last copy the keyboard looked at. It contains no text. It is written for every new copy, even when history is off, so that a copy made while history was off does not appear later and a cleared clip does not come back. It stays after "Clear clipboard history".
   - A copy is not recorded if the app that made it marked it as sensitive (for example a password manager), while a password field or an incognito field is open, while the phone is locked, or while history is switched off.
   - Copies are recorded when you copy in any app while this is the keyboard your phone is using, even if no text field is open at that moment. A copy made outside a text field (for example on an incognito web page) is recorded too, unless the app marked it sensitive.
   - The list is hidden while the phone is locked and in password fields.
   - "Clipboard in the Bar" is a separate switch: it shows the latest copy at the right end of the suggestion bar for 2 minutes. It never shows a copy marked sensitive and is not shown in password fields. A copied picture is only offered, as the word "Image", in a field that says it accepts pictures. The keyboard never opens the picture; it hands the picture's address to the app you paste into.
4. **Settings**: which languages are on, the look and accent colour, key height, the on and off switches, and the 30 most recently used emoji (not recorded from password or incognito fields). They are in the app's preferences file.
5. **Generated key click sounds** in the app's cache folder. The app makes them itself. They contain no data about you.

## What the keyboard never does

- It never uses the network, an account, an advertising ID or any device identifier. It does not read your contacts, location, photos, files or the messages stored on your phone, and it has no microphone permission.
- The microphone key does not record anything. It hands over to the voice typing keyboard that is already turned on in your phone, if there is one. That other keyboard, and whatever it sends, is covered by its own privacy policy, not this one. The key is hidden in password and incognito fields, and you can turn it off in Settings.
- To place that key it checks which other keyboards your phone has turned on. It does not store or send that list.
- It does not read the screen or other apps. It does not use an accessibility service.
- It does not put anything on the clipboard.

## Diagnostic log lines

The keyboard writes a few short lines to the Android system log (the log developers read with debugging tools; ordinary apps cannot read it). Every log call in the source code is limited to technical facts, never what you typed or copied: pixel sizes of the strip under the keys, language identifiers, the names of errors, and short error messages from Android or about the app's own files (for example that a word list could not be read or that voice typing could not start). Developer builds log a few more numbers, such as the field's input type, and the Play build does not.

Google may collect crash and ANR (app not responding) reports itself if you chose to share usage and diagnostics data on your phone. That is Google's collection, under Google's policy, and not something this app sends. The developer sees only anonymous crash reports and totals in Google Play Console.

## Backups

Android backup is switched off for this app (`allowBackup` is false), and its files are excluded from cloud backup and from device-to-device transfer. If you move to a new phone, the learned words, shortcuts, pins and settings do not come with you.

## Deleting your data

Everything is on your phone, and you control it there:

- **Settings > Forget learned words** removes every learned word and word pair, in every language. It is carried out as soon as the keyboard is running, or the next time you open the keyboard if it is not.
- **Settings > Clear clipboard history** removes every clip and every pin, and deletes the pins file.
- Switching **Clipboard History** off removes the unpinned clips from memory at once.
- Text shortcuts are removed one by one with the Remove button next to each.
- The recent emoji and the settings have no delete button of their own. To remove them, and everything above in one step, use Android **Settings > Apps > [app name] > Storage > Clear storage**, or uninstall the app. Uninstalling removes all of the app's files.

Because the developer never receives any of this data, there is nothing the developer holds that could be accessed, corrected or deleted on request. The steps above are how you do it.

## Children

The keyboard is a general-purpose tool and is not directed at children under 13 [owner to confirm the target audience chosen in Play Console]. It collects no personal information from anyone.

## Third parties and licences

No third party receives any data from this app. The word lists, next-word tables and emoji names are built into the app and used offline. They come from open data sets; the credits and licences are in the About card in Settings and in the `NOTICE` file of the source code at <https://github.com/markfoundry/keyboard>.

## Changes to this policy

If the app ever changes what it stores, or asks for a permission, this policy will be updated first and the date above will change. The change history is public in the repository.

## Contact

Questions or concerns: open an issue at <https://github.com/markfoundry/keyboard/issues> or write to [contact email].
