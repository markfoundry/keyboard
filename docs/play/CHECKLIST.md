# Play Console checklist

DRAFT for the owner. Tick each box when it is done in Play Console. The text for most sections is in this folder. Section names follow Play Console as of writing and may have moved. [verify in Play Console]

## Decisions only the owner can make (before anything is uploaded)

- [ ] App name (30 characters). It replaces `app_name` and `ime_name` in `app/src/main/res/values/strings.xml`, the README title and the website. Check that it does not clash with an existing Play app or trademark, and does not mention another company's product or "iOS" or "Apple".
- [ ] Launcher icon: replace the placeholder (`ic_launcher_foreground.xml`, `ic_launcher_background`), then draw the 512 x 512 PNG for the store from it.
- [ ] Free or paid. A free app cannot be made paid later.
- [ ] Contact email for the listing and the privacy policy (shown publicly).
- [ ] What to do about the personal phone's debug-signed copy: uninstall it (loses learned words) or later move the personal build to another `applicationId`. See `RELEASING.md`.
- [ ] Target audience: 13 and over (see `store-listing.md`).
- [ ] First `versionCode` (2 today) and `versionName`.

## Repository and files

- [ ] Upload keystore created, backed up in two places, passwords in the password manager (`RELEASING.md`).
- [ ] `keystore.properties` created (never committed).
- [ ] `./gradlew :app:bundleRelease` built (it stops if the upload key is missing); signer checked with `keytool -printcert -jarfile`.
- [ ] Privacy policy published at a public web address, for example as a page on the GitHub Pages site (`site/`), and the address opens without a login. A GitHub link to the Markdown file also works as a stop-gap but a real page is better. [owner to publish]
- [ ] `[contact email]`, `[app name]` and `[date of first release]` filled in everywhere in `docs/play/`.
- [ ] Screenshots, icon PNG and feature graphic made (`store-listing.md`).

## Account

- [ ] Developer account created, identity verified, payment profile set up.
- [ ] 2-step verification on for the account.
- [ ] Developer contact details filled in (email, and phone number if asked). Check what is shown publicly.
- [ ] EU trader status declared if asked (the Digital Services Act asks distributors to say whether they are traders). [verify in Play Console]
- [ ] Any current developer verification or registration step Google requires for distributing apps on Android. [verify in Play Console]

## Create app

- [ ] App name, default language (English), type "App", "Free".
- [ ] Declarations accepted (Developer Program Policies, US export laws).

## Set up your app (Dashboard)

- [ ] Privacy policy (URL).
- [ ] App access: all features available without a login. Add reviewer instructions on turning the keyboard on (`data-safety.md`).
- [ ] Ads: the app contains no ads.
- [ ] Content rating questionnaire (`store-listing.md`).
- [ ] Target audience and content (`store-listing.md`).
- [ ] Data safety form (`data-safety.md`).
- [ ] Advertising ID: not used.
- [ ] Government apps: no.
- [ ] Financial features: none.
- [ ] Health apps: none.
- [ ] News app: no.
- [ ] Account deletion: not applicable, no accounts.
- [ ] Any other declaration the Dashboard lists for a new app today (new ones appear from time to time).

## Store presence

- [ ] App category (Tools) and tags.
- [ ] Contact details on the listing: email, website (<https://markfoundry.github.io/keyboard/>), phone if required.
- [ ] Main store listing: title, short description, full description (`store-listing.md`).
- [ ] App icon 512 x 512.
- [ ] Feature graphic 1024 x 500.
- [ ] Phone screenshots (at least 2); tablet screenshots (optional).
- [ ] Countries and regions to distribute to.
- [ ] Store listing translations: none planned. English only.

## Release

- [ ] Play App Signing: enrolled at the first upload; the upload certificate fingerprint noted.
- [ ] Internal testing: release created, bundle uploaded, tester list added, opt-in link sent, installed and the keyboard turned on by at least one tester.
- [ ] Pre-launch report read.
- [ ] Closed testing: release created, testers added (check the current minimum number and number of days).
- [ ] Production access applied for (new personal accounts), answers submitted.
- [ ] Production release created with a staged rollout, release notes written.
- [ ] Submitted for review. Review can take days for a new account. [verify in Play Console]

## After release

- [ ] Git tag for the released version.
- [ ] First-week watch list done (`RELEASING.md`).
- [ ] Android vitals, ratings and policy status checked after each update.
- [ ] `versionCode` raised before the next bundle.
