# Changelog

All notable changes to this project will be documented in this file.

## [1.9.1] - 2026-12-12

### Added
- **Sideload builds update in place**: the GitHub APK now offers the newest release, downloads it in the background with WorkManager and hands it to the Android installer, which checks the signature before installing. Nothing is written to shared storage, and the download keeps going when you leave the app.
- **Two build channels**: the Play build no longer asks for the install-packages permission and carries no GitHub updater, so it never contacts GitHub for updates; Play installs keep the Play update flow. Only the sideload build checks GitHub. Both keep the same package name and signing key, so either installs over the other.

### Changed
- **Every screen is translated**: हिन्दी, தமிழ் and മലയാളം now cover all 573 strings, the four count plurals and the What's New list — no missing keys, correct format placeholders and no English left in the translated screens.

## [1.9.0] - 2026-12-11

### Added
- **In-app language picker**: choose English, हिन्दी, தமிழ், മലയാളം or the system language in Settings → Backup & Maintenance. Android 13+ also exposes the same choice in the system's per-app language settings.
- **In-app updates from Google Play**: Play builds now offer the standard flexible update flow (download in the background, then restart when ready) and a "Check for updates" action in Settings → Backup & Maintenance. Sideloaded builds explain that updates come from Play or GitHub instead of failing silently.

- **Manual mood override**: open any track's info sheet and tap "Set mood" to put it in Energize, Relax, Party, Focus, Romance or Drive. The choice is stored as a USER-sourced profile, ranks above engine evidence, and can be cleared again to restore automatic classification.
- **Mood pages show the whole pool**: mood mixes still open on their curated 40-track page, but a "Show all N tracks" button expands the full ranked pool. Auto-DJ keeps reaching past the cap as before.
- **Mixes rank by your taste too**: favorites (+0.06), top artists (+0.05, decaying by rank) and a small freshness penalty for tracks already played this week (-0.03) now reorder mood mixes. These nudges never change membership; evidence tiers and the energy veto still decide which tracks belong.
- **Localized interface round 2**: sort menus, queue empty state, equalizer console, audio trimmer controls, Library Janitor review sheet, tap-to-sync lyric editor, lyric poster, online metadata search, visualizer studio and home-screen widget placeholders now use string resources instead of hardcoded English, with Hindi, Tamil and Malayalam translations.
- **Background work is battery- and network-aware**: mood classification and acoustic auto-ID only run when the battery is not low, genre enrichment and online matching wait for Wi-Fi, and first-time classification is capped at 250 tracks per run with a delayed follow-up so first-sync storms stay off the main thread.

### Changed
- **Setup folders now start deselected**: every discovered folder toggle is off by default in "Scan All Audio" — you opt folders in instead of unchecking the whole device. The selection is committed as exclusions only when you move past the folder step; simply visiting setup never changes your library. Users with an existing configuration keep their current state.
- **Lyrics lists update incrementally**: loading lyrics and online search results now use diff-based RecyclerView updates; active-line and focus-style refreshes avoid rebinding the entire list.
- **Lyrics save diagnostics**: failures to write local or app-private LRC copies are logged with their file paths instead of being silently discarded.

### Fixed
- **Library database can no longer be wiped on update**: the destructive migration fallback is gone. Every schema step from 1 to 18 now runs in order, a failed open keeps the old file and tells you, and unit tests run the real migrations against SQLite.
- **Backup holds all of your data**: playlist order, tag year and genre, manual artwork flags, custom smart playlists, mood profiles, EQ settings, playback settings and folder selection are in the file now, and so are the settings that used to be dropped.
- **Restore replaces or merges**: pick "Replace current data" or "Merge with current data" and restore counts what it added. A second import no longer duplicates your playlists and history.
- **A wrong backup password is reported**: restore says the password is wrong, or that the file is not a backup, instead of a generic failure. Files written by 1.8.2 and older still restore.
- **Release builds stop without a signing key**: `assembleRelease` fails with a message that names the missing value, instead of signing with the debug key. A matching store and key password shows a warning.
- **Refused permissions are shown**: a denied notification or storage permission now opens a dialog that explains what stops working and offers the app settings page.
- **Metadata history loads off the main thread**: the edit history no longer reads and parses a file on the UI thread.
- **Dead code removed**: the empty Compose settings placeholder and the unused waveform sample setter are gone.

## [1.8.2] - 2026-12-08

### Fixed
- **Privacy**: scrobble credentials (ListenBrainz token, Last.fm API key / secret / session key) are no longer included in Android cloud backups or device transfers — they stay on your device only. Existing users are migrated automatically.
- App shortcuts ("Play/Pause", "Shuffle All") and `myusiq://` deep links now resolve reliably on all launch paths.
- Internal correctness sweep: resolved 37 Android Lint errors and removed dead resources — no behavior changes.

## [1.8.1] - 2026-12-05

### Added
- **Parametric EQ quick shapes**: one-tap Bass Boost, Vocal Clarity, Bright, and Warm presets, each with an automatic headroom preamp so boosts stay clean.
- **Live response curve**: the Parametric EQ card now draws the combined frequency response of your bands (20 Hz-20 kHz), updating as you drag sliders, so you can see the effect before you hear it.
- **Manual preamp slider** (-12 to +12 dB) in the Parametric EQ card.

### Improved
- Band rows are easier to use: labeled Gain and Q sliders with live values, and a frequency dropdown offering the standard octave series (31 Hz-16 kHz) alongside free entry.
- Consistent decimal formatting in the EQ regardless of device language, singular/plural-aware band summary, and a proper "Remove band" label for screen readers.

## [1.8.0] - 2026-12-04

### Added
- **Scrobbling to ListenBrainz & Last.fm**: connect ListenBrainz with a user token (with live validation) or log into Last.fm with your own API key via the in-app browser flow. Now-playing updates fire at track start and the listen is submitted once you've played half the track (or 4 minutes), so skips never scrobble. New Scrobbling section in Playback & Audio settings.
- **Parametric EQ with AutoEQ import**: a true parametric equalizer (up to 16 peaking bands, adjustable frequency/gain/Q, global preamp) processed inside the playback engine, independent of the 10-band hardware EQ. Import AutoEQ CSV profiles from autoeq.app in one tap. Off by default; find it in the Equalizer screen.
- **New widget sizes**: the Material You widget is now available as a compact 2×2 and the glass widget as a 4×2, in addition to the existing 3×1 — all sizes keep the palette tinting and shuffle state.
- **Shuffle on every widget**: both widget families gained a shuffle button that toggles shuffle directly and lights up amber when active.
- **App shortcuts**: long-press the app icon for Play/Pause and Shuffle All.
- **Mini bar follows the blurred background**: when the player page uses the blurred-art background, the collapsed mini bar now shows the same artwork, dimmed, instead of a flat color.

### Fixed
- "Shuffle All" shuffles once instead of engaging persistent shuffle (and no longer double-shuffles)
- The stale "Syncing…" notification is gone — the media notification now carries the real track title and artist from the start
- The queue opens scrolled to the currently playing track
- Track lists stop mid-word marquee scrolling (clean ellipsis instead), the played track in the queue is legible again, folder subtitles no longer truncate the track count, and mood chips show their icons
- Album & playlist pages: working back button, placeholder art on empty headers, no floating shuffle button or index rail on empty lists
- Albums search shows the clear button only when there is a query
- Android Auto: a FAVORITES node in the browse tree, folder content styling, and the EQ preset list refreshes after applying a preset
- Dozens of accessibility fixes: decorative images hidden from screen readers, larger touch targets, and labeled controls

### Added & Fixed (carried from pre-release development)
- **Player Flip Polish**: Tapping the artwork to flip to lyrics no longer breaks if you tap during the animation, the flip dips slightly for depth, the album-art face now matches the lyrics card's rounded corners (both orientations), and TalkBack users get a labeled "Show lyrics / Show album art" action with state announcements.
- **Lyrics Reading Comfort**: Scrolling away from the active line now parks auto-scroll until you scroll back near it (no more yank-back every line change).
- **Karaoke Sweep Rewritten**: The highlight walks wrapped (multi-line) lyric lines in reading order - line 1 fills first, then line 2 - instead of lighting every visual line together; the boundary glides continuously between characters and the glow follows the sweep instead of pre-lighting the rest of the line. Position jitter at line boundaries no longer flashes the sweep back for a frame, and the glow correctly follows the lyric focus-blur setting again.
- **Mood Chips Finally Show Their Icons**: The Energize / Relax / Party / Focus / Romance / Drive chips now display icons (bolt, zen flower, party note, focus target, heart, car). A Material 3 quirk (`chipIconVisible=false` in the Suggestion chip style) had silently hidden every icon; each mood also got a semantically matched icon.
- **Touch Ripples on Playlist Cards**: Playlist cards (list and grid) now show a Material ripple when tapped, matching album cards.
- **Queue Empty State & Album Art Cleanup**: The empty-queue screen uses the app's own queue icon instead of a system drawable; album grid placeholders drop the system gallery icon for the app album icon; playlist and album artwork are marked decorative for screen readers (the options button announces "More options").
- **Volume Slider Grows From the Button**: The volume panel on the player screen now sprouts from the volume icon itself as a wide slider pill (scale-in animation, icon stays visible and tap targets on the transport row are never covered); it shrinks back into the icon when dismissed or after 5 seconds.
- **Custom Smart Playlists with a Rules Editor**: The + menu in Playlists now offers “New Smart Playlist” — build a rule set (genre contains, artist contains, minimum play count, added within N days, max tracks, sort by random/most played/recently added) and it appears with its own entry in Made For You; the rules are stored in the database (Room v18 `custom_smart_playlists`) and evaluated against the live library every time you open it. Long-press a custom smart playlist to delete its rules without touching your library.
- **Playlist Cover Collages**: Playlists with four or more tracks show a 2×2 collage of their first four album covers instead of a single cover.
- **Janitor Scan Progress**: The Auto-Fix card now shows a determinate progress bar that tracks the scan percentage live and disappears when the scan completes.
- **Empty Playlists Get a CTA**: Opening an empty playlist shows “This playlist is empty” with an Add Tracks button that jumps straight to the Tracks tab.
- **First-Run Restore Offer**: On a fresh install, the setup screen offers to restore a previously exported backup (playlists, favorites and settings) before you continue.
- **Widget Follows Cast**: The home-screen widgets (and Wear sync) now read playback state from the active session player, so during a Cast session the widget shows the casted track and its play/skip buttons control the Cast device instead of going stale.
- **Reorderable Playlists**: Tracks in your own playlists can now be rearranged — long-press a track in the playlist page and drag it to a new position; the order is persisted in the database (Room v17 `position` column, backfilled from insertion order) and survives app restarts. New additions append to the end of the list. Smart and mood playlists keep their engine ordering.
- **Volume Panel No Longer Covers the Transport Controls**: The expanded volume slider on the player screen now sits above the waveform seek bar instead of covering the play/skip buttons; it still auto-hides after 5 seconds.
- **Driving Mode, Now Driver-Ready**: New half-screen tap zones on the artwork (left half = previous, right half = next) so you can change tracks with a glance-level tap without hunting for buttons, plus an elapsed/total time readout with a thin progress bar under the artist name.
- **Settings Search**: A search field at the top of Settings filters the section cards by title and subtitle as you type, hiding empty sections; clearing the query restores everything and scrolls back to the top.
- **Smoother Album Grid Scrolling**: The Albums list now uses RecyclerView DiffUtil (ListAdapter), so reshuffles and refreshes animate and rebind only the changed covers instead of every row.
- **Real Audio Waveforms for Mood Classification**: Waveform extraction now decodes true PCM via MediaCodec and stores per-window RMS envelopes (400 windows) instead of reading compressed frames as amplitude data — the old extractor made every track read as maximum energy, so mood playlists matched nothing. Legacy/corrupt waveforms are auto-detected and re-extracted in the background.
- **Mood Mix Quality Hardening**: Mood mixes respect their energy archetype with symmetric hard-veto windows for every mood (chill moods admit only genuinely soft tracks, party moods reject quiet ballads), the fit ranking is preserved (the old code shuffled away the ordering), tracks whose audio contradicts a mood are excluded, and profiles written from corrupt data are re-classified instead of being trusted.
- **Hang-Proof Tempo Estimation**: Fixed an infinite loop in BPM estimation on sparse peak envelopes and a duration-unit bug that collapsed every track's BPM to the 120 fallback; profiles now carry real per-track tempo (70–136 BPM observed).
- **Playback-Driven Mood Learning**: The app now learns from how you actually listen. Finish a track and it rises in the mood mixes; skip it early and it sinks. After repeated skips of the same track the engine goes further and re-categorizes it — the penalized mood is demoted and the next-best mood takes over, so a track can literally move between mood playlists based on your listening. Feedback is stored per track (Room v16 `listenFeedback`/`listenSamples`).
- **Smarter Mood Mix Membership**: Mixes are built in evidence tiers — engine-verified classifications first, then title/lyric keyword confirmations (e.g. "Aakhri Ishq" enters Romance via its title while "Didi (Sher-E-Baloch)" at an identical audio profile does not), then strong multi-signal fits. Weak guesses only pad the list when there is not enough real evidence.
- **Indian-Language Mood Vocabulary**: Keyword evidence now covers Urdu/Hindi (ishq, pyaar, mohabbat, sanam, deewana...), Tamil (kadhal, anbe, kanne...) and Telugu/Malayalam (prema, priya...) romance markers plus kuthu/gaana party titles, and frequent listens get a small affinity boost.
- **Junk-Genre Enrichment**: MediaStore placeholder genres ("music", "other", "unknown") are now treated as unknown so the background worker fetches real genres from iTunes/Deezer/MusicBrainz for them.
- **Progressive Mood Organization**: Mood profiles build up immediately from genre/title/lyrics tags at library load and continuously refresh with audio evidence as waveforms are analyzed (every 10 tracks), instead of waiting for the entire waveform pass to finish.
- **Adaptive Mood Engine (Smart Playlists that Learn)**: New three-signal classification engine analyzes every library track and organizes the mood playlists automatically. Audio assessment (waveform energy + estimated BPM mapped to mood archetypes), genre/title/lyric keyword tagging, and capped online genre lookups via iTunes, Deezer & MusicBrainz for tracks with unknown genre.
- **Mood Playlists Learn From Your Own Playlists**: Aggregates the audio, genre and keyword profile of the tracks you actually place in each playlist (e.g. "Gym Anthems", "Chill Sunday") and folds it back into mood mixes — the more you curate, the better the mood chips match your taste.
- **Mood Chip Playlist Pages**: Tapping a mood chip (Energize, Relax, Party, Focus, Romance, Drive) now opens its mood playlist page with the engine-ranked track list; long-press still instantly plays the mix.
- **Playlist Track Suggestions**: Long-press any playlist → *Suggest Tracks* ranks the rest of your library by similarity to that playlist's learned profile for one-tap additions.
- **Auto-Organize as a Background Process**: The Mood Engine organizes tracks into the mood chips fully automatically — a silent local classification pass runs after every library load, then a WorkManager job (`MoodClassificationWorker`) finishes the job with online genre enrichment and playlist learning. No manual trigger needed; mood profiles are stored in Room (v15: `mood_profiles`, `playlist_profiles` with full migration).
- **Release & Signing Hardening**: Fixed the release keystore path resolution that silently fell back to debug signing, corrected R8 keep rules for Room entities, enabled R8 shrinking for the Wear OS companion app (7.1 MB, down from 15.4 MB), and added 13 new unit tests (49 total) covering the repository, mood classifier and database migrations.
- **Library Janitor Rebuilt for Speed & Accuracy**: Scans now reuse the waveforms the Mood Engine already extracted instead of re-decoding every file (~10x faster), the per-track timeout no longer kills real online matches, the dead AcoustID lookups (invalid fingerprint format and client key) were removed in favour of duration-validated iTunes/Deezer matching, "Artist - Title" splitting no longer mangles hyphenated artists (Jay-Z), background scans persist their results so the review sheet opens instantly, dismissed suggestions are remembered and stop being re-proposed, and background tag healing is high-confidence-only with automatic reversion snapshots.
- **Cast Support**: The player screen now has a Cast button. Selecting a Chromecast, Nest speaker or Cast-enabled TV moves your current queue to the remote device with the position preserved; the app's remote control, queue edits and lyrics follow along, and when the Cast session ends the (possibly changed) queue returns to the phone. Crossfade and volume normalization stay local-only while casting. Uses Media3's CastPlayer with the default receiver application.
- **Localization Begins**: The most visible hardcoded strings (Janitor statuses, playback error messages, equalizer toasts, all-time stats card, M3U flow) moved into string resources, with new Hindi, Tamil and Malayalam translations for them. Note: translations are machine-generated and would benefit from native review.
- **M3U Playlist Export & Import**: Any playlist exports to a standard extended M3U (with artist/title/duration metadata and absolute paths) via its overflow menu; the plus button in Playlists now offers "Import M3U file" — paths are matched against the library (with file-name fallback for relocated files) and unmatched entries are reported. Tested round-trip on device.
- **Mood Auto-DJ**: Play any mood playlist and the queue never ends — as playback approaches the end of the queue, ten more tracks from the same mood mix are added automatically. The endless queue skips what's already queued or recently added and filters out tracks you've repeatedly skipped (feedback learning keeps steering the selection). Toggle it in Settings → Audio (on by default, only engages for mood playlists).
- **Volume Normalization Now Works for Every Track**: The ReplayGain setting previously only helped tracks with ReplayGain tags; tracks without one (converted or downloaded files) played at full volume. Normalization now falls back to the Mood Engine's cached RMS waveform to derive loudness — instant, no decoding — bringing quiet and loud masters to a consistent level. Stale legacy/saturated waveforms are ignored and left at unity.
- **Playback Reliability Fixes**: After 5 consecutive playback errors the service now actually pauses (instead of announcing it and looping), error toasts only appear once per burst instead of one per track, crossfade duration lookups no longer hit disk I/O on the main thread, and the widget update timer idles at 5s instead of spinning at 1Hz while paused.
- **Janitor Remembers Fixed Tracks Across Reinstalls**: A public processed-track record (in the shared .myusiq_backup folder) survives app-data clears, so after reinstalling the app no longer re-scans or re-proposes fixes for tracks it already healed — it shows "All metadata and artwork look clean" right away. Tracks whose tags are later edited are reviewed again automatically.
- **Janitor Quality Round 2**: iTunes now falls back to the Indian storefront when the US catalogue misses regional music, all-caps artists keep their acronyms (DJ, AC/DC, EDM survive Title Case), one artwork download is shared across an album's tracks instead of re-downloading per song, matched-album covers are shared with artwork-less siblings, and duplicate scans are debounced so rapid library refreshes don't re-trigger the full analysis.
- **Mood Profiles Invalidate After Metadata Fixes**: When the Janitor corrects a track's title/artist/genre, its mood profile is dropped and re-classified with the corrected metadata.
- **Website Overhaul**: Fully responsive design for 320px–1440px screens (mobile nav fix, compact announcement banner, fluid typography), SEO structured data, sitemap & robots.txt, WebP-optimized screenshots, keyboard-accessible gallery and a Firefox hero-compositing fix.

## [1.7.0] - 2026-11-20

### Added & Fixed
- **Version & Build Infrastructure Upgrade**: Synchronized version bump (`v1.7.0` / versionCode `10700`) across `:app` and `:wear` modules.
- **Interactive Touch Waveform Audio Trimmer & Export**: Full touch-draggable audio trimmer with multi-scale zoom (`1x`-`16x`), instant ringtone/notification setup, and file sharing via FileProvider.
- **Spacious Library Janitor Sheet & Quick Filters**: Upgraded metadata review dialog into a full-page scrollable bottom sheet with filter chips (*All, Missing Art, Unknown Artist, Messy Titles*).
- **Studio Equalizer Preset Serialization**: 1-tap JSON export and sharing of custom 10-band equalizer, bass boost, and 3D spatializer profiles.
- **Engine Stability & Storage Resilience**: Refined scoped storage fallback resolution on Android 14+ / Xiaomi HyperOS and zero-delay playback initiation.

## [1.6.0] - 2026-11-10

### Added & Fixed
- **Interactive Touch Waveform Audio Trimmer**: Direct touch waveform dragging for precise start/end trim points, zoom-in/out (`1x` to `16x`) controls, real-time selected clip duration counter, and live playback progress line.
- **Audio Trimmer Ringtone, Notification & Quick Share**: Immediate 1-tap options after trimming to set audio as default ringtone, notification sound, or share via FileProvider.
- **Library Janitor Quick Filters & Search**: Horizontal filter chips (*All, Missing Art, Unknown Artist, Messy Titles*) inside the full-page Library Janitor review bottom sheet.
- **Studio Equalizer Preset Export**: 1-tap export of 10-band frequency gains, bass boost, and virtualizer settings to shareable JSON preset files.
- **Full-Page Library Janitor Review**: Upgraded metadata fix workflow from a restricted popup dialog to a spacious, scrollable full-page bottom sheet.

## [1.5.0] - 2026-10-26

### Added & Fixed
- **Smart Library 2.0 & Batch Tag Organization**: Automated acoustic fingerprinting and duplicate detection, bulk metadata batch editing and file storage restructuring based on customizable templates (`{Artist}/{Album}/{Track} - {Title}.ext`).
- **BPM & Harmonic Key Detection**: Automated tempo and musical key calculation in `MusicEnergyAnalyzer` for DJ-style harmonic playlist generation.
- **10-Band Studio Equalizer & AudioFX**: Precision frequency sliders (`31Hz` to `16kHz`), real-time FFT spectrum analyzer, hardware `BassBoost`, `Virtualizer 3D`, `PresetReverb`, and `LoudnessEnhancer`.
- **60fps Visualizer Studio & Tap-to-Sync Lyrics**: 4 audio-reactive render modes and real-time timestamp editor to stamp LRC lyrics line-by-line and embed into ID3 tags.
- **Streamlined Setup & Storage Resilience**: Refined permission cards, default-deselected folder discovery, and HyperOS/Android 14+ scoped storage fallback handling.

### Added & Fixed
- **Streamlined Setup & Permissions Wizard**: Refined Access permissions page with clean green verification cards, bold typography upon grant, badge-free minimal design, and themed header icons.
- **Default-Deselected Folder Setup**: Discovered folders now start deselected (OFF) by default during setup, allowing users to explicitly choose which directories to scan.
- **Zero-Delay Folder Toggling**: Implemented in-memory folder map caching for instant, zero-delay UI responsiveness when toggling folder exclusions and smart noise filter presets.
- **Website & Telegram Update Integration**: Updated web companion and official Telegram announcement channel references.

## [1.4.0] - 2026-10-24

### Added & Fixed
- **Native Setup Folder Discovery & Xiaomi HyperOS Compatibility**: Added native in-app music directory browser during setup, multi-volume MediaStore queries, and direct storage fallback scanning.
- **Interactive Tap-to-Sync Lyric Creator**: Built real-time tap-to-sync lyric creator bottom sheet allowing users to stamp LRC timestamps `[mm:ss.xx]` line-by-line during track playback and embed into audio ID3 tags.
- **Sub-Second Karaoke Line Shading**: Upgraded `LyricLineView` to render smooth horizontal left-to-right text fill gradient shading as audio progresses.
- **60fps Visualizer Studio**: Added standalone 60fps Visualizer Studio with 4 audio-reactive render modes (*Spectrum Analyzer, Circular Pulse Ring, Liquid Waveform, Particle Field*).
- **Persistent Metadata Fix History**: Mirror track edit history to public shared storage (`.myusiq_backup`) and MediaStore, guaranteeing survival across app updates and reinstalls.

## [1.3.0] - 2026-10-18

### Added & Fixed
- **10-Band Equalizer & Spectrum Visualizer**: Expanded equalizer to 10 frequency bands (`31Hz`, `62Hz`, `125Hz`, `250Hz`, `500Hz`, `1kHz`, `2kHz`, `4kHz`, `8kHz`, `16kHz`) with a real-time FFT frequency spectrum analyzer.
- **Hardware AudioFX Suite**: Integrated native `BassBoost`, `Virtualizer` (3D Spatial surround), `PresetReverb`, and `LoudnessEnhancer` audio effects with live UI sliders & toggle chips.
- **Variable Playback Speed & Pitch Control**: Variable speed controls (`0.75x`, `1.0x`, `1.25x`, `1.5x`, `2.0x`) with pitch locking via ExoPlayer `PlaybackParameters`.
- **EBU R128 ReplayGain Normalization**: Automatic ReplayGain parsing with +6dB preamp volume compensation for dynamic, consistent volume across all tracks.
- **Audio Output Target Routing**: Profile memory auto-switching across Device Speaker, Wired Headphones, and Bluetooth Audio outputs.
- **Dynamic Hi-Res Quality Badges**: Real-time sample rate (`96.0 kHz`), format (`FLAC`), and bitrate badges rendered on the Now Playing player screen.
- **Playback Engine Stability & Error Safeguards**: Error recovery, HAL resource leak prevention, and visualizer bounds safeguards across custom ROMs.

## [1.3.0-beta3] - 2026-10-16

### Added & Fixed
- **Parallel Auto-Fix & Bounded Processing**: Accelerated Library Janitor cloud scans with 4x parallel speedup via Kotlin Coroutines `Semaphore(4)` permit locks.
- **Shared Album Artwork Auto-Assignment**: Tracks belonging to the same album automatically share and reuse official album artwork, instantly filling missing covers across multi-track albums.
- **In-Memory LRU Search Query Caching**: Cached online metadata search results with an LRU cache (100-entry capacity) to prevent duplicate API queries and speed up manual searches.
- **Dialog Overflow & Fixed Button Placement**: Optimized review pop-up dialog height and button anchoring so "Apply Selected" is always visible across all device screen sizes.
- **Smart First-Time Scan Lifecycle**: Runs a comprehensive artwork & metadata scan once on initial launch, then smartly filters subsequent scans strictly for tracks with missing art or messy metadata.
- **Metadata Verification Accuracy**: Enhanced clutter detection andpath synchronization to eliminate false positives for clean or previously updated tracks.

## [1.3.0-beta2] - 2026-10-15

### Added & Fixed
- **Smart Janitor Candidate Verification & Similarity Scoring**: Added token Jaccard similarity and duration match bonus to candidate evaluation, eliminating false positives and wrong suggestions.
- **Interactive Manual Online Search**: Added a "Search Online" button in the Janitor review pop-up with a search picker (`dialog_manual_cloud_search.xml`) displaying iTunes & Deezer candidate results with high-res artwork, album info, and match confidence scores.
- **One-Token Metadata Revert / Undo**: Implemented pre-edit JSON snapshots before applying bulk/single metadata updates, with a 1-tap "Undo Last Fix" card in Library Janitor.
- **Offline Title Case Sanitizer**: Converts ALL-CAPS or all-lowercase titles to Title Case and strips website domains (`www.site.com`), stray underscores, and web converter tags offline.
- **Auto Metadata Fix Optimization**: Prevented infinite re-scanning of clean or already-fixed tracks when toggling the Auto-Improve switch ON/OFF.

## [1.3.0-beta1] - 2026-10-15

### Added & Fixed
- **10-Band Equalizer Core Engine**: Expanded equalizer from 5 bands to 10 bands (`31Hz`, `62Hz`, `125Hz`, `250Hz`, `500Hz`, `1kHz`, `2kHz`, `4kHz`, `8kHz`, `16kHz`) with profile auto-switching.
- **Hardware AudioFX Extensions**: Integrated native Android `BassBoost`, `Virtualizer` (3D Spatial surround), `PresetReverb`, and `LoudnessEnhancer` instances tied to ExoPlayer audio session IDs.
- **Dual-Player AudioFX Crossfade Sync**: Preserved primary and secondary AudioFX session switching for smooth dual-ExoPlayer crossfading without popping.
- **Equalizer UI Redesign**: Added 10-band slider interface with horizontal scrolling and live interactive controls for Bass Boost & 3D Virtualizer strength.

## [1.2.0] - 2026-10-12

### Added & Fixed
- **A-Z FastScroller Enhancements**: Positioned '#' symbol on top and implemented smooth 3D fisheye wave zoom animation with smoothstep curve.
- **Settings Page Reorganization**: Grouped all Settings categories and sub-screens into clean Material 3 card sections with section headers.
- **Whole-Track Energy Analysis & Smart Mixes**: Updated waveform extractor to sample 100 points across the entire track duration and guaranteed full 20-50 track smart playlist generation.
- **App Launch Responsiveness**: Optimized PlaybackViewModel to start playback instantly when tapping a track on app launch with zero latency.
- **In-App GitHub Update Engine**: Automated release checks, direct APK downloading with progress status, rate limit handling, and Android 8.0+ installer permissions.

## [1.1.1] - 2026-10-10

### Fixed


- **In-App Update Checker Fixes**: Fixed issue where "Check for Updates" reported "Unable to check. Check internet connection" by adding Proguard/R8 `@Keep` rules for Gson models.
- **Specific Error Feedback**: Enhanced update check status reporting to distinguish network disconnections from GitHub API rate limits (HTTP 403/429), HTTP 404, or parse errors.
- **Multi-Repository Fallback & Asset Filtering**: Added fallback endpoint support and improved APK asset matching to reliably download phone installer binaries.
- **Package Install Permission Handling**: Handled Android 8.0+ unknown app installation permissions gracefully.

## [1.1.0] - 2026-10-09

### Added & Fixed
- **In-App GitHub Update Tracker**: Automated update check on app launch and manual check in Settings -> About with direct APK download & installation.
- **Telegram Announcement Automation**: Integrated automated release publishing & Telegram channel notifications.
- **UI & Performance Enhancements**: General polish, bug fixes, and stability improvements.

## [1.0.2] - 2026-10-08

### Added & Fixed
- **Physical ID3 Tag & Artwork Persistence**: Embedded ID3v2 tags and cover art directly into audio files on disk and added persistent public backups.
- **Permission Optimization**: Removed unnecessary `RECORD_AUDIO` prompt on startup, asking for audio recording permission strictly on-demand when enabling the FFT visualizer.
- **Performance & Playback Responsiveness**: Accelerated library scan speed to <50ms and eliminated Binder IPC queue latency for instant track playback.
- **CI/CD Build Speed**: Optimized GitHub Actions workflow with Gradle build cache and parallel task execution.

## [1.0.1] - 2026-10-08

### Added
- **Release Key Integration**: Configured release keystore and signing configs for automated GitHub releases and seamless in-place app updates.
- **CI/CD Build Pipeline**: Updated GitHub Actions build workflow to generate production release APKs automatically.

## [1.0.0] - 2026-10-06

### Added
- **Official Rebranding to Myusiq**: Complete project and app rebrand from Rhythm to Myusiq across code, themes, widgets, navigation, build configurations, and website.
- **Album Grouping & Normalization**: Resolved duplicate album cards for multi-artist albums by grouping tracks strictly by normalized album key.
- **Persistent Library Sorting**: Added album sorting options (Alphabetical, Artist, Track Count, Recently Added) and track sorting options (Alphabetical, Recently Added, File Size, Popularity, Artist, Album, Recently Played) with Ascending/Descending toggles.
- **Interactive Janitor Review Pop-up**: Added side-by-side comparison pop-ups for Auto-Fix Missing Artwork and Repair Missing Info displaying CURRENT vs PROPOSED info with checkboxes.
- **Lyrics Management & Transliteration**: Added lyrics management with transliteration loaded on-demand.

## [0.9.5] - 2026-09-20

### Added
- **Core Playback Engine**: Lookup code/version check in `ChangelogManager.kt`.
