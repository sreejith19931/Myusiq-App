> Archived report from before 1.9.1. Kept for history; it is not current.

# Myusiq — status report

Date: 2026-12-10
Scope: full read of the repository at branch `main` (working tree with local changes).
This report is read-only analysis. No code, build or git state was changed.

---

## Where the app stands

### What the app is

Myusiq is an offline music player for Android 8.0+ (API 26+). It plays audio files stored on the phone. It has no account, no ads and no tracking. The internet is used only for optional lookups (lyrics, artwork, metadata) and update checks.

It is bigger than a simple player. It also cleans up the user's music library ("Library Janitor"), it sorts songs into mood mixes from audio analysis ("Mood Engine"), it edits tags and trims audio, and it runs on a Wear OS watch.

### Main screens

| Screen | What it does |
| :--- | :--- |
| Setup wizard | First run: welcome, permissions, folder choice, theme (`SetupActivity.kt`, `SetupWelcomeFragment.kt`, `SetupPermissionFragment.kt`, `SetupFoldersFragment.kt`, `SetupPersonalizeFragment.kt`) |
| Tracks | Library list with search, sort and multi-select (`TracksFragment.kt`) |
| Albums / Album details | Album grid with artwork, then the album's tracks (`AlbumsFragment.kt`, `AlbumDetailsFragment.kt`) |
| Playlists | Own playlists, smart playlists and six mood mixes (`PlaylistsFragment.kt`, `PlaylistDetailsFragment.kt`) |
| Folders | Folder tree with include/exclude toggles (`FoldersFragment.kt`) |
| Queue | Current play queue, drag to reorder (`QueueFragment.kt`) |
| Now Playing | Artwork/lyrics flip card, waveform seek bar, speed, volume, Cast, EQ quick access (`PlayerFragment.kt`) |
| Equalizer | 10-band EQ, bass/3D/reverb effects, 16-band parametric EQ with response curve (`EqualizerFragment.kt`, `audio/ParametricEqProcessor.kt`) |
| Library Janitor | Finds missing artwork and messy tags, proposes fixes, undo (`LibraryJanitorFragment.kt`) |
| Metadata history | List of past tag edits (`MetadataHistoryFragment.kt`) |
| Audio trimmer | Waveform trim with zoom, ringtone/notification/share output (`AudioTrimmerFragment.kt`) |
| Driving mode | Large controls for use in a car (`DrivingModeFragment.kt`) |
| Settings | Six hub screens: Playback & Audio, Look & Feel, Lyrics, Library & Storage, Backup & Maintenance, About (`SettingsFragment.kt`) |
| Watch app | Now playing and queue on Wear OS (`wear/…/WearActivity.kt`) |

### Area by area

| Area | State | Proof | Note |
| :--- | :--- | :--- | :--- |
| Playback | Working | `service/PlaybackService.kt` (2394 lines, Media3 `MediaLibraryService`), `service/PlaybackPersistence.kt` | Media session, queue, crossfade, ReplayGain, speed, Cast and Android Auto browse tree are all implemented |
| Library and scanning | Working | `data/platform/AndroidMusicScanner.kt`, `shared/…/data/MusicRepository.kt` | MediaStore scan, folder allow/block lists, override (edited tag) layer |
| Playlists | Working | `PlaylistDetailsFragment.kt`, `shared/…/dao/PlaylistDao.kt` | Manual order (`position`), smart playlists (`custom_smart_playlists`), M3U import/export |
| Search | Working | `ui/viewmodels/SearchUseCase.kt`, `res/menu/menu_search_bar.xml` | Filters title/artist/album, with optional transliteration; saves recent queries |
| Backup and restore | Partly done | `utils/BackupManager.kt`, `MaintenanceSettingsFragment.kt` | Writes/reads JSON via the system file picker. Covers playlists, favorites, history, edits and lyrics only. See unfinished items 2–5 |
| Settings | Working | `SettingsFragment.kt` + 6 hub fragments, `utils/MyusiqPrefs.kt` | Settings search, language picker, update check, factory reset all wired |
| Background playback and notifications | Working | Manifest `PlaybackService` with `foregroundServiceType="mediaPlayback"`, `POST_NOTIFICATIONS`; `service/MoodClassificationWorker.kt`, `JanitorBackgroundWorker.kt` | WorkManager jobs run with battery and Wi-Fi constraints |
| Permissions | Partly done | `ui/PermissionManager.kt`, `ui/SetupPermissionFragment.kt` | Main flow works, but two launchers throw away the result (item 9) |
| Audio permissions on newer Android | Working | Manifest `READ_MEDIA_AUDIO`, `READ_EXTERNAL_STORAGE` limited to `maxSdkVersion="32"`; `PermissionManager.checkAndRequestStoragePermission()` | Correct split at API 33 (Tiramisu) |
| UI and theme | Working | `ui/ThemeManager.kt`, `ui/ThemeSettingsManager.kt`, `utils/ThemeUtils.kt` | Material 3, dynamic color from artwork, light/dark/system, palette picker |
| Data storage | Working, but at risk | `data/AppDatabase.kt` (Room v18), `DatabaseProvider.kt`, `app/schemas/…/11..18.json` | Schema is fine; the migration fallback is not (item 1) |
| Tests | Partly done | `app/src/test/…` (76 `@Test` methods), `app/src/androidTest/…/ExampleInstrumentedTest.kt` | Unit tests only. Backup has none. The Android test is the default template |
| Docs | Partly done | `README.md`, `CHANGELOG.md`, `CONTRIBUTING.md`, `SECURITY.md`, `roadmap_*.html` | `docs/` holds the website, not developer docs. No architecture doc. README is stale (item 17) |
| Release and signing | Working | `app/build.gradle.kts` signing block, `keystore.properties`, `myusiq-release-keys`, `.github/workflows/build.yml` | Key file present, CI decodes a key from secrets. Silent debug fallback (item 7) |

### Version and build state

- **Version name / code:** `1.8.2` / `10802`, set once in `gradle.properties` (`MYUSIQ_VERSION_NAME`, `MYUSIQ_VERSION_CODE`) and shared by the phone and watch modules.
- **Debug build:** not built in this pass (the task was read-only). The last recorded Gradle run, `build/release-v19.log` (today, 10:43), ends with `BUILD SUCCESSFUL` and ran release assemble only.
- **Release build:** the same log shows `:app:assembleRelease` and `:wear:assembleRelease` succeeded with R8 on. Unit tests were **not** part of that run (no `:app:test` task in the log).
- **Release signing:** set up. `keystore.properties` points to `myusiq-release-keys` (present, 14 Oct), and CI reads `RELEASE_KEYSTORE_BASE64` plus the four password secrets.
- **Is the last build older than the source?** Yes for the stored artifacts. The committed APKs are `app/release/app-release.apk` (9 Oct) and `wear/release/wear-release.apk` (7 Oct); `app/release/output-metadata.json` still says version 1.0.2 / 10002. The source has changed since (last commit today, 78 changed files in the working tree). A successful release build ran today, but its APK output directory is now empty.
- **Target:** `compileSdk`/`targetSdk` 37, `minSdk` 26, JVM 17, R8 plus resource shrinking on release.

### What is unsafe or fragile

- **Library database can be wiped.** `DatabaseProvider.getDatabase()` adds `.fallbackToDestructiveMigration(dropAllTables = true)` and the same for downgrade. Any migration that throws, or any schema mismatch, drops every table: playlists, favorites, tag edits and play history. The hand-written migrations make this more likely, not less.
- **Backups do not hold what the app holds.** Restore loses playlist order, tags' year/genre, smart playlists, mood profiles, EQ settings and preferences.
- **Restore only adds.** `importBackup()` inserts rows without clearing. Running it twice gives duplicate playlists and doubled history.
- **A wrong password is silent.** On decrypt failure the code falls back to parsing the raw bytes as text, so the user gets a generic "restore failed" instead of "wrong password", and the real error is only in logcat.
- **Release can ship with the debug key.** If the keystore is missing or a password is unset, `signingConfigs.release` runs `initWith(getByName("debug"))` with no error and no warning.
- **Secret in plain text.** `keystore.properties` keeps the store and key password in clear text, and both use the same value. The file is git-ignored, so this is a local risk only.
- **Permission results dropped.** `PermissionManager` registers launchers for notifications and for record audio/Bluetooth, and both callbacks are empty comments, so the UI cannot react to a refusal or to "don't ask again".
- **Main-thread disk reads.** `MetadataHistoryFragment` calls `MetadataBackupUtils.loadTrackEditHistory()` (file read plus JSON parse) directly on the UI thread at lines 67 and 96. That function is not a suspend function.
- **Null assertions in the watch UI.** `WearNowPlayingScreen.kt` and `WearQueueScreen.kt` use `accentColor!!` and `artwork!!`. A null palette or a missing image is a crash on the watch.
- **Very large classes.** `PlaybackService.kt` (2394 lines), `PlayerFragment.kt` (2023), `PlaybackViewModel.kt` (2110) and `MainActivity.kt` (946) make every change risky. Navigation is split too: the bottom bar has six tabs, `nav_graph.xml` has no `dest_albums`, and `MainActivity` builds the album and settings screens with manual fragment transactions.

### Git state

- **Branch:** `main`, up to date with the last commit dated 2026-12-10 09:04 (+01:00).
- **Uncommitted changes:** 78 entries — 76 modified files, 2 untracked (`utils/InAppUpdates.kt`, `res/xml/locales_config.xml`). Diff size: 1179 insertions, 265 deletions.
- **Last commits:**
  - `7585cff` Fix folder path matching and scanner cache race
  - `7df9e72` Setup: start folder selection deselected by default
  - `9562cda` CI red-baseline fix: case-insensitive folder blacklist in getFolderItems
  - `f6efab4` release.sh: release title from optional 'Title:' line in notes
  - `11d81db` Release v1.8.2 (10802)
- The working tree is a large, uncommitted change set: a localization round plus mood, folder and lyrics changes. Nothing of it is committed yet.

---

## Unfinished work

1. **Database migration fallback destroys user data** — **Fixed** in `1448944` (ordered 1..18 migrations in `data/LibrarySchema.kt`, no destructive fallback, old file quarantined and reported, `LibraryMigrationTest` runs the real SQL).
   File: `app/src/main/java/com/music/myusiq/DatabaseProvider.kt`
   Missing: `.fallbackToDestructiveMigration(dropAllTables = true)` and the on-downgrade variant must go, or be replaced by a logged, user-visible recovery path. A migration test that actually runs migrations is needed before that is safe.
   Severity: **high**

2. **Backup leaves out most user data** — **Fixed** in `e9e4dea` (playlist order, year/genre/artwork, smart playlists, mood profiles, all `app_prefs` and folder preferences).
   File: `app/src/main/java/com/music/myusiq/utils/BackupManager.kt` (`exportBackup`)
   Missing: custom smart playlists, mood profiles and playlist profiles, playlist track order (`position`), `year` and `genre` on overrides, parametric EQ and 10-band EQ settings, playback speed/ReplayGain preferences, folder selection, and the last queue/position.
   Severity: **high**

3. **Restore appends instead of replacing** — **Fixed** in `e9e4dea` (`RestoreMode.REPLACE`/`MERGE`, chosen in a dialog before the file picker).
   File: `app/src/main/java/com/music/myusiq/utils/BackupManager.kt` (`importBackup`)
   Missing: a merge strategy or a clear confirmation plus clearing step. Today a second import duplicates every playlist and every history row.
   Severity: **high**

4. **Restore loses data that export never wrote** — **Fixed** in `e9e4dea` (position, year, genre, hasManualArtwork keep their values; old files are upgraded on read).
   File: `app/src/main/java/com/music/myusiq/utils/BackupManager.kt`
   Missing: `PlaylistTrackCrossRef` is rebuilt without `position`, so order is lost; overrides are written without `year`, `genre` or `hasManualArtwork`; `track_edit_history.json` and the Janitor's processed-track record are never exported.
   Severity: **medium**

5. **Decrypt failure is hidden** — **Fixed** in `e9e4dea` (`RestoreResult` with WrongPassword, PasswordRequired, NotABackup, Failed; no silent text fallback).
   File: `app/src/main/java/com/music/myusiq/utils/BackupManager.kt` (`importBackup`, inner `catch`)
   Missing: a real result type (for example `Result<RestoreOutcome>` with `WrongPassword`), and a message that tells the user the password was wrong. Today any failure returns `false` and only prints a stack trace.
   Severity: **medium**

6. **No tests for backup, restore or real migrations** — **Fixed** in `1448944` and `e9e4dea` (`LibraryMigrationTest` runs every step against real SQLite; `BackupFormatTest` covers the file shape, old files, encryption and the mapper).
   File: `app/src/test/java/com/music/myusiq/data/AppDatabaseMigrationTest.kt`
   Missing: the test only asserts that migration objects report 13→14, 14→15, 15→16. It never opens a database, and `MIGRATION_16_17`, `MIGRATION_17_18` and every 1..12 path are untested. `BackupManager` has no test at all.
   Severity: **medium**

7. **Release signing can silently fall back to the debug key** — **Fixed** in `127d0c0` (`app/build.gradle.kts`, `wear/build.gradle.kts`; a release or beta build stops with the missing item named, checked with a bogus `RELEASE_STORE_FILE`).
   File: `app/build.gradle.kts`, `signingConfigs { create("release") { … initWith(getByName("debug")) } }` (same code in `wear/build.gradle.kts`)
   Missing: fail the release build when the keystore or a password is missing, or print a loud warning. A Play upload signed with the debug key is rejected, and a sideload update breaks its signature.
   Severity: **medium**

8. **Keystore password stored in plain text, reused** — **Partly fixed** in `127d0c0`: the build warns when the two passwords match, `keystore.properties.example` documents the `RELEASE_*` variables, and the key can be kept out of the file. The key still needs a re-key with two different passwords; that cannot be done without the keystore tool and a new upload key.
   File: `keystore.properties` (store and key password are identical)
   Missing: different store and key passwords, and a path that keeps the password out of a plain file (environment variables are already supported).
   Severity: **medium**

9. **Permission results are thrown away** — **Fixed** in `127d0c0` (`PermissionManager` reports grant and refusal, `MainActivity` shows a dialog that offers the app settings page when Android will not ask again).
   File: `app/src/main/java/com/music/myusiq/ui/PermissionManager.kt`
   Missing: `notificationPermissionLauncher` and `audioPermissionLauncher` have empty callbacks (`// No-op or log`). There is no `onDenied` path, no "open settings" fallback and no way for `MainActivity` to know the user said no.
   Severity: **medium**

10. **113 hardcoded strings, and translation errors are suppressed** — **Partly fixed** in `787a01e`: the lyrics and folder dialogs named below now use `strings.xml`. The rest of the ~100 literals and the `MissingTranslation` switch are still open; re-enabling lint now would fail the build.
    Files: `app/build.gradle.kts` (`lint { disable += "MissingTranslation" }`), `MainActivity.kt`, `MaintenanceSettingsFragment.kt` ("Clear Lyrics Files", "Clear All Lyrics?", "Select Lyrics to Remove", "Remove Selected" and the related toasts)
    Missing: the remaining hardcoded English moved into `strings.xml`, then `MissingTranslation` re-enabled. The repo's own scan (`build/hardcoded.json`) lists 113 entries.
    Severity: **medium**

11. **Translations never reviewed by native speakers** — **Open**: needs native Hindi, Tamil and Malayalam speakers. No code change can close it.
    Files: `app/src/main/res/values-hi/strings.xml`, `values-ta`, `values-ml`
    Missing: review of the Hindi, Tamil and Malayalam strings. `CHANGELOG.md` says the translations are machine-generated and "would benefit from native review".
    Severity: **medium**

12. **Android Auto experience never verified on a device** — **Open**: needs a car head unit or the Desktop Head Unit. Not testable here.
    Files: `app/src/main/java/com/music/myusiq/service/PlaybackService.kt` (`onGetLibraryRoot`, `onGetChildren`, `onSearch`), `app/src/main/res/xml/automotive_app_desc.xml`
    Missing: the browse tree and content styles exist in code but no on-device verification is recorded. `roadmap_v19_v20.html` lists this as v1.9 work.
    Severity: **medium**

13. **`SECURITY.md` has a placeholder contact** — **Fixed** in `787a01e` (real address, rest of the policy unchanged).
    File: `SECURITY.md`
    Missing: a real address. It says `your-email@example.com`, so the published policy gives no way to report a vulnerability.
    Severity: **medium**

14. **Metadata history reads the disk on the main thread** — **Fixed** in `787a01e` (read, rollback and clear now run on `Dispatchers.IO`).
    File: `app/src/main/java/com/music/myusiq/ui/MetadataHistoryFragment.kt` (lines 67 and 96)
    Missing: move `MetadataBackupUtils.loadTrackEditHistory()` to a coroutine on `Dispatchers.IO`, or make it a suspend function. This is also an open item behind the UI-jank complaint class in the changelog.
    Severity: **low**

15. **Dead Compose placeholder file** — **Fixed** in `787a01e` (file and empty package deleted; no reference remained).
    File: `app/src/main/java/com/music/myusiq/ui/compose/SettingsScreen.kt`
    Missing: anything at all — the file contains one comment, `// Placeholder for future compose migration`, and an unused `ui/compose` package. Delete it or start the migration.
    Severity: **low**

16. **Dead public API kept "for compatibility"** — **Fixed** in `787a01e` (function and its one call site removed; the parameter was never used).
    File: `app/src/main/java/com/music/myusiq/ui/components/AnimatedWaveSeekBar.kt` (`setSampleAmplitudes`, `@Suppress("UNUSED_PARAMETER")`)
    Missing: removal, together with its call sites. The function ignores its argument and only calls `invalidate()`.
    Severity: **low**

17. **README describes the previous version** — **Fixed** in `787a01e` (README at 1.8.3 with the new features; `CONTRIBUTING.md` now has build and test steps).
    File: `README.md`
    Missing: "Key Capabilities (`v1.8.1`)" heading and the "Download Myusiq-v1.8.1.apk" link need to track 1.8.2, plus the new in-app update flow and language picker. `CONTRIBUTING.md` is also thin: no test, lint or release instructions beyond "ensure all tests pass".
    Severity: **low**

18. **Stale release artifacts in the tree** — **Fixed**: replaced with the 1.8.3 / 10803 `assembleRelease` output (see the build note at the end).
    Files: `app/release/app-release.apk` (9 Oct), `app/release/output-metadata.json` (versionCode 10002, versionName 1.0.2), `wear/release/wear-release.apk` (7 Oct), `app/release/mapping.txt`
    Missing: regenerate or remove. A 1.0.2 APK sitting next to 1.8.2 source invites a wrong upload.
    Severity: **low**

19. **`[Unreleased]` changelog section is not shipped** — **Fixed** in `787a01e` (`## [1.8.3] - 2026-12-10` holds those entries and the fixes below; version bumped to 1.8.3 / 10803).
    File: `CHANGELOG.md`
    Missing: the in-app language picker, Play in-app updates, manual mood override, mood ranking changes and the localization round 2 are written but sit under `[Unreleased]` with no version or date.
    Severity: **low**

20. **`InAppUpdates.kt` is untracked** — **Fixed** in baseline commit `d765f61` (both files are tracked, so a fresh clone builds).
    File: `app/src/main/java/com/music/myusiq/utils/InAppUpdates.kt` (`??` in `git status`), plus `app/src/main/res/xml/locales_config.xml`
    Missing: a commit. Both files are referenced by shipped code (`MainActivity.inAppUpdates`, the manifest `localeConfig`), so a fresh clone of `main` cannot build this change set cleanly.
    Severity: **low**

21. **Wear OS ambient mode and Tiles not written** — **Open**: both are new features on the v2.0 roadmap, not defects in this change set.
    File: `wear/src/main/java/com/music/myusiq/wear/WearActivity.kt` (comment at line 25), `roadmap_v19_v20.html` (v2.0)
    Missing: an ambient render pass, a Tiles service, and a separate Play listing for the watch app. The comment says these are "tracked as future work".
    Severity: **low**

22. **Roadmap v2.0 features are absent** — **Open**: streaming, Drive backup and the store assets are v2.0 work. This report only records that they do not exist yet.
    File: `roadmap_v19_v20.html`
    Missing: home-server streaming (Subsonic / Navidrome / Jellyfin), Google Drive AppData backup, constant-store device transfer, Material 3 Expressive refresh. None has code in the repo. The Play roadmap (`roadmap_play.html`) also still needs the store listing assets, a hosted privacy policy and the Data Safety form; `fastlane/metadata/android/en-US` holds only three text files.
    Severity: **low**

---

## Fix log

Commits on `main` (not pushed):

| Commit | Items |
| :--- | :--- |
| `d765f61` | Baseline: the 78 uncommitted changes |
| `1448944` | 1, 6 (migrations) |
| `e9e4dea` | 2, 3, 4, 5, 6 (backup tests) |
| `127d0c0` | 7, 8 (partial), 9 |
| `787a01e` | 10 (partial), 13–17, 19 |

After every commit: `./gradlew :app:assembleDebug :app:testDebugUnitTest` with exit code 0.

### Release build

- Command: `./gradlew :app:assembleRelease :wear:assembleRelease` — `BUILD SUCCESSFUL in 2m 56s`, exit code 0.
- Version: `1.8.3` (code `10803`), from `gradle.properties`.
- Phone APK: `app/release/app-release.apk`, 12,443,884 bytes, built 2026-12-10 18:24.
- Watch APK: `wear/release/wear-release.apk`, 7,120,151 bytes, built 2026-12-10 18:22.
- Signature: `apksigner verify --print-certs` shows one V2 signer, `CN=Sreejith Rajagopalan`, SHA-256 `a48db6c0…a98e`. That is the release key, not the debug key.
- The build also refreshed `app/release/output-metadata.json`, `app/release/mapping.txt` and the watch metadata.
