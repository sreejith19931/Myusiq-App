# Review: repository and live site

Date: 2026-12-12. App version stays 1.9.1. No tag, no release, no Telegram post.

## How this review was done

- Read the whole repository: `app/`, `shared/`, `wear/`, the Gradle setup, `.github/workflows/build.yml`, `scripts/`, `README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`, `fastlane/`, `internal/`, and every file under `docs/`.
- Fetched every page and asset of https://myusiq.vercel.app and checked every link, download URL, anchor, meta tag, header and image size.
- Checked every claim in the prose documents against the Gradle files, the workflow, the scripts and the live release.
- Tests after the fixes: `./gradlew :app:assembleSideloadDebug :wear:assembleDebug :app:testSideloadDebugUnitTest :app:lintSideloadRelease` → `BUILD SUCCESSFUL`. The changed `docs/main.js` was parsed by `bun build` → `Bundled 1 module`. The changed pages were served locally on `127.0.0.1:8124` and every page and asset answered 200. The GitHub API says the latest release is still `v1.9.1`.

Severity counts: **Must fix 9, Should fix 17, Nice to have 14**.

---

## Must fix (9)

1. **The light theme lost its contrast while scrolling.** `docs/main.js`, `initScrollThemeMorphing()`. It wrote `--primary` and `--primary-container` inline on `<html>`, which beats the `.light-mode` rules in `docs/style.css`. Result: links and badge text fell to about 2.6:1 instead of 4.5:1. Fixed: the morph skips light mode. **Fixed with `86eae39`.**
2. **README linked a Telegram handle that is not the channel.** `README.md:135` pointed at `t.me/myusiq_updates`; that page is a "Contact" page for another handle. The channel is `t.me/MYUSIQUPDATES` (`og:title` "Myusiq Music Player | Updates"). **Fixed with `ba3c102`.**
3. **README named a debug APK folder that no longer exists.** `README.md:150` said `app/build/outputs/apk/debug/`; with two channels Gradle writes `app/build/outputs/apk/play/debug/` and `.../sideload/debug/`. **Fixed with `ba3c102`.**
4. **SECURITY.md supported the wrong versions.** `SECURITY.md:9-10` listed `2.x` as supported and `1.9.1` as unsupported. Now `1.9.x` / `< 1.9`. **Fixed with `ba3c102`.**
5. **The Play short description was over the limit.** `fastlane/metadata/android/en-US/short_description.txt` was 86 characters; Google Play allows 80. Now 67. **Fixed with `ba3c102`.**
6. **The Play full description made a false privacy claim.** `fastlane/metadata/android/en-US/full_description.txt` said "100% offline … zero analytics or telemetry" while the app has metadata lookups, update checks and scrobbling. Rewritten to the accurate wording. **Fixed with `ba3c102`.**
7. **README understated the app's network use.** `README.md:113` listed lookups, lyrics and update checks but not scrobbling to Last.fm and ListenBrainz (`app/src/main/java/com/music/myusiq/utils/ScrobbleManager.kt`). **Fixed with `ba3c102`.**
8. **The in-app "Report a bug" button opened the old repository name.** `app/src/main/java/com/music/myusiq/ui/AboutFragment.kt:62` used `sreejith19931/Myusiq-App/issues`. It works only through a redirect and would point at a stranger's repo if that name is ever taken. **Fixed with `f1bd28f`.**
9. **The What's New card described 1.9.0 under a "Version 1.9.1" title.** `app/src/main/res/values/strings.xml`, `values-hi`, `values-ta`, `values-ml`. The card is gated on the version code (`app/src/main/java/com/music/myusiq/utils/ChangelogManager.kt:71`), so the first launch after 1.9.1 showed eight 1.9.0 items. Now the three 1.9.1 changes, in all four languages. **Fixed with `f1bd28f`.**

## Should fix (17)

10. **One string was missing from all three translations.** `update_view_releases` existed only in English, so Hindi, Tamil and Malayalam screens showed English — the opposite of the 1.9.1 claim. Added to the three locale files. **Fixed with `f1bd28f`.**
11. **A closed release banner never came back.** `docs/main.js`, `closeBanner()` / `initAnnouncementBanner()`: the flag was a plain `'1'`, so a visitor who hid the 1.9.0 banner never saw the 1.9.1 one. The flag now stores the release version. **Fixed with `86eae39`.**
12. **Two shared pages had no social tags.** `docs/changelog.html` and `docs/privacy.html` had title, description and canonical but no `og:*` or `twitter:*` tags, so a shared link showed no card. Added. **Fixed with `86eae39`.**
13. **The web manifest declared an icon size the file does not have.** `docs/manifest.webmanifest` said `512x512` for a 1024×1024 PNG, and had no small icon. Now a 180×180 entry plus the real `1024x1024`. **Fixed with `86eae39`.**
14. **CSS, images and store graphics were revalidated on every visit.** `docs/vercel.json` set caching only for HTML and `main.js`; Vercel sent `max-age=0, must-revalidate` for everything else. Added one-day rules for `/style.css`, `/images/*` and `/store/*`; the live server now sends `Cache-Control: public, max-age=86400`. **Fixed with `86eae39`.**
15. **The footer was dated 2025.** `docs/index.html` and `docs/privacy.html` footer. Now 2026 (live page confirms). **Fixed with `86eae39`.**
16. **Text under 10px.** `docs/style.css:672-681`: `.eq-badge` 9.9px, `.eq-freq` 8.8px. Both raised to 12px. **Fixed with `86eae39`.**
17. **A tag build never ran lint.** `.github/workflows/build.yml`: the tag path ran `assembleRelease`/`assembleBeta` and unit tests only, so a release could ship with lint errors that a push to `main` would report. Added `:app:lintSideloadRelease`; the task passes locally. **Fixed with `0582190`.**
18. **`og:url` and `canonical` disagreed.** `docs/index.html:23` had no trailing slash while `canonical` had one. Both use the slash form now. **Fixed with `86eae39`.**
19. **The README stack table was incomplete.** `README.md:124,126` left out `LoudnessEnhancer` (`app/src/main/java/com/music/myusiq/service/EqualizerManager.kt`), the parametric EQ (`app/src/main/java/com/music/myusiq/audio/ParametricEqProcessor.kt`) and MusicBrainz (`MatchSearchUseCase`, `MoodEngine`). **Fixed with `ba3c102`.**
20. **README licence year did not match LICENSE.** `README.md:185` said 2026, `LICENSE` says 2024. **Fixed with `ba3c102`.**
21. **The promotion kit still used the old repository name and old release.** `internal/PROMOTION_KIT.md:32,96` had `Myusiq-App` links and a v1.4.1 release link. Links fixed and a note added that the copy is from v1.4.1. **Fixed with `ba3c102`.**
22. **The New Issue page listed every template twice.** `.github/ISSUE_TEMPLATE` had both `bug_report.md` + `bug_report.yml` and `feature_request.md` + `feature_request.yml`. The two `.md` files are removed; the forms cover the same fields. **Fixed with `ba3c102`.**
23. **The bug form asked for an old version.** `.github/ISSUE_TEMPLATE/bug_report.yml:25` said 1.8.2. Now 1.9.1. **Fixed with `ba3c102`.**
24. **Two development HTML files sat at the repository root.** `roadmap_play.html` and `roadmap_v19_v20.html`, linked from nothing and not served (the site root is `docs/`). Moved to `internal/`. **Fixed with `ba3c102`.**
25. **The Wear notification uses the launcher icon as its small icon.** `wear/src/main/java/com/music/myusiq/wear/service/WearableDataListenerService.kt:83` passes `R.mipmap.ic_launcher`; Android expects a monochrome drawable there, so some watches draw a grey or blank square. The phone module uses `R.drawable.ic_music_note_2`. **Not fixed:** it needs a new drawable and a look on a real watch.
26. **About 51 user-facing strings are still hard-coded English.** Examples: `JanitorReviewBottomSheet.kt:180,247,287,638`, `LyricEditorBottomSheet.kt:59,62,80`, `TrackInfoBottomSheet.kt:384`, `EqualizerFragment.kt:424`, `LibrarySettingsFragment.kt:33,39,46,101,105`. This contradicts the "no English left" claim in `CHANGELOG.md:12` and the site card. **Not fixed:** it means touching many screens and writing new Hindi, Tamil and Malayalam text, and it cannot be checked without a device.

## Nice to have (14)

27. **Heading level skipped in the release card.** `docs/index.html:168` used `h4` after an `h2`. Now `h3`. **Fixed with `86eae39`.**
28. **The lightbox close mark was not a control.** `docs/index.html:473` was a `<span>`; keyboard and screen-reader users could not reach it, and `<img src="">` was an empty value. Now a `<button aria-label="Close image">` and no empty `src`. **Fixed with `86eae39`.**
29. **Two controls did not expose their state.** `docs/index.html:91` theme toggle had no `aria-pressed`; `docs/main.js` `initNavMenu()` changed the glyph but kept `aria-label="Open menu"`. Both update now. **Fixed with `86eae39`.**
30. **`apple-touch-icon` was a 1024×1024, 158KB PNG.** Added `docs/images/apple-touch-icon.png` at 180×180 (32KB) and pointed all four pages at it; the manifest uses it as the small icon. **Fixed with `86eae39`.**
31. **Screenshots are 4–5× larger than they are shown.** `docs/images/webp/*.webp` are 1280×2772–1440×3120, 800KB in total, drawn in a 200–280px frame with no `srcset`. **Not fixed:** it needs new image files and a visual check, and this machine has no browser to look at them.
32. **A third-party font stylesheet blocks first paint.** `docs/index.html:47-49` loads Space Grotesk and Syne from `fonts.googleapis.com`. **Not fixed:** self-hosting is a visible change and needs a look in a browser.
33. **9.5MB of store graphics is published with the site.** `docs/store/` (31 files) is served from the site root but linked from no page, and the same images exist in `fastlane/metadata/android/en-US/images/`. **Needs your decision:** deleting or moving them is a content change and may break the store-graphics generator (`scripts/generate_store_graphics.py`).
34. **The legacy launcher images are the default Android robot.** `app/src/main/res/mipmap-{m,h,xh,xxh,xxxh}dpi/ic_launcher*.webp` are the green Android placeholder. Supported devices (minSdk 26) use the adaptive icon in `mipmap-anydpi/`, so they are unused, but they are wrong if any tool picks them up. **Needs your decision:** delete them or replace them with real rasters.
35. **Two dependencies sit outside the version catalog.** `app/build.gradle.kts:191-192` pins `androidx.work:work-runtime-ktx:2.9.0` and `androidx.documentfile:documentfile:1.0.1` as literal versions while everything else uses `gradle/libs.versions.toml`. **Not fixed:** moving them is tidy, but bumping Work needs a full build and test.
36. **Nothing checks that the version code goes up.** `.github/workflows/build.yml` compares `MYUSIQ_VERSION_NAME` with the tag but not `MYUSIQ_VERSION_CODE` (10901 today) with the previous release. A reused code would make Play reject the upload. **Needs your decision:** the check needs a stored last-released code to compare against.
37. **The Wear manifest carries `REQUEST_INSTALL_PACKAGES`.** `wear/src/main/AndroidManifest.xml:8` sits in the shared manifest, so every watch APK has it. Harmless while the watch APK ships only from GitHub; a Play review would question it. **Needs your decision.**
38. **CHANGELOG date and release date differ.** `CHANGELOG.md:5` says 2026-12-11; the release was published 2026-12-12. **Needs your decision:** the published release body was generated from that text.
39. **`internal/status-report.md` and `internal/ui-and-backend-fixes.md` are v1.8.x snapshots.** Kept as history. **Needs your decision:** refresh or archive them.
40. **The update dialog flag can stick and the worker does not retry.** `app/src/sideload/java/com/music/myusiq/utils/SideloadUpdates.kt:31` sets `dialogOpen` before `show()`; if the activity dies while the dialog is up, the dialog never appears again in that process. `UpdateDownloadWorker` returns `failure()` on a transient network error. **Not fixed:** a behaviour change that needs a device or a targeted test.

---

## Checked and correct (no change)

- Release signing: `keystore.properties` and `myusiq-release-keys` are git-ignored and never committed; only `keystore.properties.example` is tracked. Environment variables override the file, and a release task stops at configuration time instead of falling back to the debug key.
- The channel split: `REQUEST_INSTALL_PACKAGES` and the installer receiver live only in `app/src/sideload/`, the Play stub of `SideloadUpdates` is empty, and `isPlayInstall()` routes store installs to Play.
- The updater streams the APK into a `PackageInstaller` session and writes nothing to shared storage; the system installer checks the signature.
- Every internal link and `#anchor` on the site resolves; one `h1` per page; `lang="en"` on all four pages; every `<img>` has `alt`; the skip link, `:focus-visible` rules and `prefers-reduced-motion` blocks exist; unknown paths return the custom 404.
- `sitemap.xml` lists only the three real 200 URLs with today's `lastmod`; `robots.txt` points at that sitemap; Brotli is active (index 37KB → 9KB).
- Both APK download URLs and the Wear URL answer 200, and `/main.js` paints version, banner, card and links from the GitHub API.
- `scripts/update_website.py`, `scripts/extract_release_notes.py` and `scripts/send_telegram_announcement.py` match what the workflow calls, and the workflow's asset check, site sync and Telegram step have the right guards.

## Not verified

- Nothing was looked at in a browser or on a phone. The light-mode contrast fix, the 12px equalizer labels, the new lightbox button and the What's New card are reasoned and compile, but no screen was rendered.
- The new translations in this pass (the three What's New items and `update_view_releases`) are mine; a native speaker should read them.
- Vercel redeployed the site during this review (the live page shows © 2026 and the new cache header), but the deployment itself was not watched.
