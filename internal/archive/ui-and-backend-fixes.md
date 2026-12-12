> Archived report from before 1.9.1. Kept for history; it is not current.

# Myusiq — UI and backend fixes

Date: 2026-12-10
Scope: a new full read of `main` at 1.8.3 (10803), after the fixes in `internal/archive/status-report.md`.
This list replaces nothing; it is a fresh pass. No code was changed for it.

How to read each item: **where** (screen or file), **now** (what the code does), **should be**, **severity**.

Severity meaning:
- **High** — a user loses data, cannot finish a task, or the app feels broken.
- **Medium** — the user notices it and has to work around it.
- **Low** — polish, or a cost that grows over time.

---

## UI

### 1. Queue: the empty state never appears (high)
- **Where:** `res/layout/fragment_queue.xml:47-58`, `ui/QueueFragment.kt:111-119`
- **Now:** the container `llEmptyQueueContainer` starts `gone` and nothing makes it visible. The code toggles `tvEmptyQueue`, which sits inside that hidden container. An empty queue shows a blank page.
- **Should be:** toggle the container (or drop it and toggle the text). Show "Nothing in the queue yet" plus a button that opens Tracks.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 2. Main screen: the bulk-edit progress dialog cannot be closed (high)
- **Where:** `ui/MainActivity.kt:979-983`
- **Now:** `setCancelable(false)` and no cancel button. If a tag write stalls on a slow card, the dialog stays and back does nothing.
- **Should be:** a Cancel action, or `setCancelable(true)`, and a message when the work is stopped.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 3. Mix and smart playlist pages break in Hindi, Tamil and Malayalam (high)
- **Where:** `ui/PlaylistDetailsFragment.kt`, `setupObservers()` around line 250
- **Now:** the page compares the playlist name with English literals ("Recently Added", "Morning Mix", "Top Artists Mix"…). The names are built with `getString(...)` in `PlaylistsFragment`, so the comparison fails in a translated language and the page opens empty.
- **Should be:** pass a stable key (an enum or id) in the fragment arguments and compare that.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 4. Setup wizard: a refused permission has no way out (high)
- **Where:** `ui/SetupPermissionFragment.kt`, `refreshAndNotify()`
- **Now:** every launcher only redraws the cards. After two refusals Android stops showing the dialog, and Next stays disabled.
- **Should be:** detect the permanent refusal and offer "Open settings", as `MainActivity` now does. Show the reason the permission is needed next to each card.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 5. Setup wizard: permission cards are hard to read (high)
- **Where:** `ui/SetupPermissionFragment.kt` around lines 150-190
- **Now:** literal colours (`#1A1A1A`, `#F5F5F5`, `#444444`, `#CCCCCC`) and `alpha = 0.55f` on a card the user has not granted. Text at 55 % over grey fails contrast in light and dark.
- **Should be:** theme colours (`colorSurfaceVariant`, `colorOutline`), full-opacity text, and a "Not allowed" label or icon as the denied cue.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 6. Folders tab: the first scan looks like an empty library (high)
- **Where:** `ui/FoldersFragment.kt:164-170`, `layoutEmptyState`
- **Now:** the empty state shows whenever the list is empty, even while `isLibraryLoading` is true. Only the pull-to-refresh spinner reacts. A first scan shows "no folders".
- **Should be:** hide the empty state while loading and show "Scanning your music…" with a count.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 7. Tracks: "no search results" offers a full rescan (high)
- **Where:** `res/layout/fragment_tracks.xml:196`, `ui/TracksFragment.kt:104` and around 381
- **Now:** one empty view serves both an empty library and an empty search, and its button runs `forceScanMediaLibrary()`. A user who mistypes gets a scan button.
- **Should be:** a second state, "No tracks match <query>", with a clear-search action.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 8. About 58 dialog strings are hardcoded English (high)
- **Where:** `ui/TracksFragment.kt:179,202,234,239,250`; `ui/PlaylistDetailsFragment.kt:179,188,201,203,216`; `ui/AlbumDetailsFragment.kt:198-235`; `ui/MetadataHistoryFragment.kt:55-58,94-97,108,113`; `ui/AudioTrimmerFragment.kt:237-244,328-346`; `ui/LibraryJanitorFragment.kt:366-394`; `ui/PlayerFragment.kt:516-519,1361-1373`; `ui/MainActivity.kt:945-983`
- **Now:** dialogs, toasts and titles are literals, so the three translated languages show English. Lint `MissingTranslation` is off, which hides the size of this.
- **Should be:** move them to `strings.xml`, then turn `MissingTranslation` back on with a fixed set of strings.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 9. Library Janitor: the scan progress bar stays at 0 (medium)
- **Where:** `ui/LibraryJanitorFragment.kt:147`
- **Now:** `progressScan.progress = 0` when the scan starts, and nothing updates it, while both buttons are disabled.
- **Should be:** an indeterminate bar, or real scanned/total numbers from the scan.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 10. Audio Trimmer: errors print system text (medium)
- **Where:** `ui/AudioTrimmerFragment.kt` around line 330
- **Now:** `"Error: ${e.message}"` and `"Trimming failed!"`. A full disk or a locked file gives text a user cannot act on.
- **Should be:** map common causes (no space, no permission, file in use) to one plain sentence each, plus "Try again" and "Choose another folder".
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 11. Tracks: the counter is English only and not a plural (medium)
- **Where:** `ui/TracksFragment.kt:538`
- **Now:** `"${uiModels.size} Tracks"`, `"${selectedSongs.value.size} Selected"`, with `@SuppressLint("SetTextI18n")`.
- **Should be:** `<plurals>` with a format placeholder, so "1 track" reads right in every language.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 12. Tracks: creating a playlist then adding guesses the new playlist (medium)
- **Where:** `ui/TracksFragment.kt` `showCreatePlaylistDialog` (~470-480), `ui/PlaylistDetailsFragment.kt:205-215`
- **Now:** after creating a playlist the code waits 500 ms and finds it by name. A playlist with that name already exists silently receives the track.
- **Should be:** use the id the insert returns and add to that id.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 13. Playlists: a custom smart playlist can only be deleted by a long press (medium)
- **Where:** `ui/PlaylistsFragment.kt` `onBindViewHolder`, `res/layout/item_playlist_grid.xml`
- **Now:** `btnPlaylistOptions` is a 0dp stub and the only route is `setOnLongClickListener`. Nothing on screen says a long press exists, and TalkBack users have no route.
- **Should be:** a visible overflow menu on the card, or a Delete action on the playlist page.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 14. Metadata history: a failed rollback looks like a success (medium)
- **Where:** `ui/MetadataHistoryFragment.kt:108-125`
- **Now:** a toast says "Rolling back metadata for X…", the list reloads, and a failed tag write just leaves the row in place.
- **Should be:** report the result after the write, keep the row on failure, and say why it failed.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 15. Folders: the row menu is 40dp next to the toggle (medium)
- **Where:** `res/layout/item_folder.xml`, `btnFolderOptions`
- **Now:** 40 dp × 40 dp, under the 48 dp minimum, and next to the include switch, so a near miss toggles the folder.
- **Should be:** 48 dp, with the extra size as padding so the icon does not grow.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 16. Driving mode: a blank screen when nothing plays (medium)
- **Where:** `ui/DrivingModeFragment.kt`, `res/layout/fragment_driving_mode.xml`
- **Now:** labels update only when `song != null`; the layout starts with empty texts. With nothing playing the screen is a large empty card.
- **Should be:** "Nothing playing" with a large button to open the library.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 17. Albums: the empty state shows during the first scan (medium)
- **Where:** `ui/AlbumsFragment.kt:193-203`, `res/layout/fragment_albums.xml`
- **Now:** the empty view shows whenever the list is empty, with no loading guard, and it has no button.
- **Should be:** a loading state during the scan, and an "Open folders" action when the library is really empty.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 18. Playlists: side sections and insights are hardcoded (medium)
- **Where:** `ui/PlaylistsFragment.kt` ("Weekly Recaps", "Made For You", "Your Playlists", "Evening Chill"), insights fallbacks "None yet", "0h", "0"
- **Now:** literals, while neighbours use `getString`. Screenshot-level text in the wrong language.
- **Should be:** string resources, including the empty insight labels.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 19. Player: four tap targets are under 48dp (medium)
- **Where:** `res/layout/fragment_player.xml:81-82` (help), `229-230`, `250-251`, `269-270` (lyrics tools) at 40dp; `42-43` (drag handle) at 32dp
- **Now:** smaller than the app's own minimum elsewhere, which is easy to miss with one hand.
- **Should be:** 48 dp touch areas; the drag handle needs a clear "drag" description.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 20. Albums: the grid/list toggle is 40dp (medium)
- **Where:** `res/layout/fragment_albums.xml:121-133`, `btnToggleView`
- **Now:** 40 dp, and the choice is not saved (see item 22).
- **Should be:** 48 dp.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 21. Queue: a swipe deletes an item with no undo (medium)
- **Where:** `ui/QueueFragment.kt:177-190`
- **Now:** both LEFT and RIGHT remove the entry at once. One accidental swipe loses the place.
- **Should be:** one direction only, an Undo action, and the item restored at its old position.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 22. Albums: the grid/list choice is forgotten (medium)
- **Where:** `ui/AlbumsFragment.kt:72,98`
- **Now:** kept in a field only, so a rotation or a tab switch returns to the grid.
- **Should be:** `onSaveInstanceState`, or a stored preference.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 23. Album and folder headers can wrap forever (medium)
- **Where:** `res/layout/layout_page_header.xml`, `tvHeaderTitle`
- **Now:** `wrap_content` with no `maxLines` and no `ellipsize`, and `AlbumDetailsFragment` writes the raw album name into it.
- **Should be:** `maxLines="2"` and `ellipsize="end"`, with the full name in the details row.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 24. Player: the remaining time shows a bare minus (medium)
- **Where:** `ui/PlayerFragment.kt:195`
- **Now:** `"-${formatTime(remaining)}"`, so the label reads "-2:31" with no explanation.
- **Should be:** "2:31 left", or show total and remaining.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 25. Two copies of the same "Add to playlist" dialog (low)
- **Where:** `ui/TracksFragment.kt:432-458`, `ui/AlbumDetailsFragment.kt:198-222`
- **Now:** the same dialog, the same strings and the same create-then-guess logic twice.
- **Should be:** one shared dialog function with string resources.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 26. Album details can stay blank (low)
- **Where:** `ui/AlbumDetailsFragment.kt:43-46`
- **Now:** the function returns before `startPostponedEnterTransition()` when the album argument is missing, and there is no empty state when a rescan leaves no tracks.
- **Should be:** always end the transition, and show "No tracks in this album".
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 27. Driving mode: the back arrow is labelled "Cancel" (low)
- **Where:** `res/layout/fragment_driving_mode.xml:31`
- **Now:** `contentDescription="@string/cancel"` on a back arrow. A screen reader says the wrong thing.
- **Should be:** "Exit driving mode".
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 28. Search: no recent list and no result count (low)
- **Where:** `ui/TracksFragment.kt:575-578`, `etSearch`
- **Now:** the recent-searches collector is an empty block, and the search field never says how many matches there are.
- **Should be:** either show recent searches while the field is empty, or delete the dead collector; add a match count.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 29. Folders: the empty state offers no action (low)
- **Where:** `ui/FoldersFragment.kt`, `layoutEmptyState`
- **Now:** text only. When every folder is excluded the user cannot reach the folder picker from there.
- **Should be:** a button that opens the folder selection, or runs a rescan.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 30. Page guides are hardcoded and long (low)
- **Where:** `ui/PlaylistsFragment.kt` (Playlists & Smart Mixes Guide), `ui/FoldersFragment.kt` (Folders Browser Guide)
- **Now:** multi-sentence English paragraphs, never translated.
- **Should be:** resources, one short line per feature.

---

## Backend
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 1. Audio focus is requested on every command and never released (high)
- **Where:** `service/PlaybackService.kt:261-277`
- **Now:** a new `AudioFocusRequest` is made on play, next, previous and Bluetooth resume, and `abandonAudioFocusRequest` appears nowhere. When Myusiq stops, other apps stay paused or ducked.
- **Should be:** one request for the lifetime of the service, abandoned in `onIsPlayingChanged(false)`, `onDestroy()` and on release.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 2. A restore is not a transaction (high)
- **Where:** `utils/BackupManager.kt`, `apply()` (~170-260)
- **Now:** REPLACE deletes nine tables and then inserts row by row with no `withTransaction`. A crash, a full disk or a kill in the middle leaves an empty or half-restored library.
- **Should be:** one Room transaction for the whole restore, so a failure rolls back to the old data.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 3. Adding a track to a playlist races on its position (high)
- **Where:** `ui/viewmodels/PlaybackViewModel.kt:690-691`, `shared/…/dao/PlaylistDao.kt:30-38`, callers `ui/TracksFragment.kt:236`, `ui/PlaylistsFragment.kt:546`
- **Now:** `MAX(position)+1` and the insert are two calls with no transaction, and bulk adds run one coroutine per track. Positions repeat and the manual order becomes unstable.
- **Should be:** one `@Transaction` method that computes the position and inserts, called once per bulk add.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 4. Play history grows without limit and cannot use its index (high)
- **Where:** `shared/…/dao/SongHistoryDao.kt:52`, `ui/viewmodels/PlaybackViewModel.kt:2081-2088`
- **Now:** one row per play after 10 s, kept forever, and `getSongIdsByTimeRange` uses `strftime('%H', timestamp/1000, …)` over every row, so the `timestamp` index is not used.
- **Should be:** prune old rows (for example 12 months), and filter with a timestamp range or a stored hour column.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 5. The scanner walks the disk a second time and stops at depth 3 (high)
- **Where:** `data/platform/AndroidMusicScanner.kt:150-205`
- **Now:** after the MediaStore query, every uncached scan also walks `Music`, `Download`, `Podcasts` and `Ringtones` with `walkTopDown().maxDepth(3)`, calling `length()` and `lastModified()` per file. Depth 3 misses `Music/Artist/Album/Disc/track.mp3`.
- **Should be:** walk only when MediaStore returned nothing for that folder, with no depth cap, or query `MediaStore.Files`.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 6. Playback position is not saved while a song plays (high)
- **Where:** `service/PlaybackService.kt:2197-2226`, `onDestroy()` ~2248
- **Now:** `savePlaybackState()` runs only on a track change, a seek, a timeline change and a pause. If the process dies at 3:20, the app resumes at the start of the track or the last seek.
- **Should be:** save every 15-30 s while playing, and again in `onDestroy()` and `onTaskRemoved()`.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 7. Two workers can retry or reschedule forever (high)
- **Where:** `service/MoodClassificationWorker.kt:52-54,60-95`
- **Now:** every exception returns `Result.retry()` with no log and no cap, and a 15-minute follow-up is queued whenever any track has no profile.
- **Should be:** log the failure, stop after a fixed number of attempts, and end the follow-up chain after a set number of passes.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 8. Focus loss does not reach a Cast session (medium)
- **Where:** `service/PlaybackService.kt:225-249`
- **Now:** the listener pauses `exoPlayer` and `inactivePlayer` directly; during a cast the session player is the `CastPlayer`, so a phone call pauses nothing.
- **Should be:** act on `mediaSession?.player ?: exoPlayer`, as `togglePlayPause()` already does.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 9. Equalizer effects are built on the main thread and released in the wrong place (medium)
- **Where:** `service/PlaybackService.kt:1610`, `audio/EqualizerManager.kt:113-200`, `ui/viewmodels/PlaybackViewModel.kt:2108`
- **Now:** a new effects chain is built for each audio session, the old chain stays alive as a second set, and `release()` is only called from `onCleared()`, which does not run when playback is headless.
- **Should be:** release in `PlaybackService.onDestroy()`, build the chain off the main thread, and keep one chain per session.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 10. The Janitor worker leaves image files behind (medium)
- **Where:** `service/JanitorBackgroundWorker.kt:91-94`
- **Now:** `temp_art_<timestamp>.jpg` is written to `cacheDir` for every artwork and never deleted. A weekly scan grows the cache without limit.
- **Should be:** delete after use, or reuse one fixed file.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 11. A failed background scan says nothing (medium)
- **Where:** `service/JanitorBackgroundWorker.kt:71-73,110-135`
- **Now:** every exception returns `Result.failure()` with no log, and the notification is posted without checking `POST_NOTIFICATIONS`, so on Android 13+ the result is lost without a trace.
- **Should be:** log the error, check the permission, and show the result in the app when notifications are off.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 12. A permission granted in Settings does not reload the library (medium)
- **Where:** `ui/MainActivity.kt:255-268`
- **Now:** the callbacks are wired once in `onCreate`. After the user allows audio access in Settings, nothing re-checks and the list stays empty until the next cold start.
- **Should be:** re-check in `onResume()` and call `viewModel.loadSongs()` when the grant arrives.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 13. A restored library can be empty with no explanation (medium)
- **Where:** `utils/BackupManager.kt`, `apply()` (~220)
- **Now:** REPLACE writes the backed-up folder URIs. If they do not resolve on the new device, the scan finds nothing and the user sees an empty library and no message.
- **Should be:** check that restored folders are readable and say so when they are not, with a way to pick folders again.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 14. The saved queue breaks on a pipe character (medium)
- **Where:** `service/PlaybackPersistence.kt:31-44`
- **Now:** paths are joined and split with `"|"`. A file name with a pipe splits into two wrong paths.
- **Should be:** store the queue as a JSON list, or escape the separator.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 15. One bad track skips five songs before the app stops (medium)
- **Where:** `service/PlaybackService.kt:1692-1725`
- **Now:** a toast appears and the player auto-skips; it only stops after five errors in a row, and nothing stays on screen.
- **Should be:** pause on the first error and offer "Skip" and "Remove from library" in the player.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 16. The `songs` table is dead but still in every schema (medium)
- **Where:** `shared/…/domain/models/Song.kt`, `data/AppDatabase.kt:10`, `app/schemas/…/18.json`
- **Now:** declared and exported, no DAO reads or writes it.
- **Should be:** drop it in an 18→19 migration, or use it as the scan cache.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 17. A play is counted after 10 s even when the user skips (medium)
- **Where:** `ui/viewmodels/PlaybackViewModel.kt:2081-2088`
- **Now:** every track played for 10 s counts, so `getTopArtists`, `getAllPlayCounts` and the mixes count skips as plays.
- **Should be:** record at 50 % of the duration or 30 s, whichever comes first, and store a skip as its own event.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 18. Search opens the database on the main thread (medium)
- **Where:** `ui/viewmodels/SearchUseCase.kt:12`
- **Now:** `DatabaseProvider.getDatabase(context)` runs in a field initialiser, so the open and any pending migration happen on the UI thread.
- **Should be:** resolve the database inside the existing `Dispatchers.IO` blocks.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 19. Deleting a playlist leaves its rows behind (medium)
- **Where:** `shared/…/dao/PlaylistDao.kt:28`
- **Now:** only the `playlists` row is deleted. Cross-reference rows and the `playlist:<id>` mood profile stay for good.
- **Should be:** delete the cross-references and the profile in the same `@Transaction`.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 20. The mood engine does thousands of single-row writes (medium)
- **Where:** `domain/usecase/MoodEngine.kt:332,374,138,252,447`
- **Now:** one `upsertMoodProfile` per track inside a loop, and three separate full loads of `mood_profiles` per run.
- **Should be:** collect the profiles, call `upsertMoodProfiles` once, and keep one in-memory map.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 21. "Added to playlist" shows before the write, and failure is silent (medium)
- **Where:** `ui/TracksFragment.kt:239`, `ui/PlaylistDetailsFragment.kt:180+`, `PlaybackViewModel.addTrackToPlaylist`
- **Now:** the toast fires without waiting, and a failed insert (full disk, closed database) still reports success.
- **Should be:** return a result from the write and show an error when it fails.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 22. One unreadable folder ends the whole scan (medium)
- **Where:** `data/platform/AndroidMusicScanner.kt:246`
- **Now:** `scanDocFileRecursive` wraps the tree in `catch (_: Exception) {}`, so the first unreadable folder stops the walk and later files are lost with no log.
- **Should be:** catch per entry, keep going, and report "some folders could not be read".
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 23. No tests for playback state, restore, effects or the workers (medium)
- **Where:** `app/src/test` (87 tests today)
- **Now:** there is no test for `PlaybackPersistence`, `BackupManager` restore, `EqualizerManager`, `JanitorBackgroundWorker` or `MoodClassificationWorker`.
- **Should be:** `PlaybackPersistenceTest` (queue round trip with a pipe in a path), `BackupRestoreTest` (replace vs merge, and a forced failure to prove the rollback), `MoodClassificationWorkerTest` with `TestListenableWorkerBuilder`, and an extracted band-mapping test for the equalizer.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 24. Search history is never capped (low)
- **Where:** `shared/…/dao/SearchHistoryDao.kt`, `ui/viewmodels/SearchUseCase.kt:22`
- **Now:** every query of three or more characters is stored for ever.
- **Should be:** keep the newest 100 rows.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 25. A MediaStore query is written twice and the second never runs (low)
- **Where:** `data/platform/AndroidMusicScanner.kt:37-48`
- **Now:** `MediaStore.Audio.Media.getContentUri("external")` is the same URI as `EXTERNAL_CONTENT_URI`, so `distinct()` drops it.
- **Should be:** remove it, or replace it with a real per-volume query.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 26. The scanner cache is not cleared after setup (low)
- **Where:** `data/platform/AndroidMusicScanner.kt:20-28`, `ui/SetupActivity.kt` `finishSetup`
- **Now:** the 10 s static cache is only cleared by `invalidateCache()`, which setup does not call, so a new folder can be invisible for 10 s.
- **Should be:** invalidate from the `FolderPreferences` write path.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 27. Song lookup rebuilds the same path four times (low)
- **Where:** `shared/…/data/MusicRepository.kt:18,29`
- **Now:** every override is loaded and the normalised lowercase path is rebuilt up to four times per song, and the full list is returned with no paging.
- **Should be:** normalise once per song and page the list above a set size.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 28. Janitor notification text is English only (low)
- **Where:** `service/JanitorBackgroundWorker.kt:110-135`
- **Now:** the channel name, description, title and body are literals.
- **Should be:** string resources.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### 29. The audio-permission path has no caller (low)
- **Where:** `ui/PermissionManager.kt` `checkAndRequestAudioPermission`, `audioPermissionLauncher`
- **Now:** no screen calls it, so the `RECORD_AUDIO` and `BLUETOOTH_CONNECT` prompts cannot be reached.
- **Should be:** call it from the waveform feature that needs it, or delete it.

---

## The 10 to do first

1. Backend 2 — put the restore in one transaction (data loss).
2. Backend 1 — hold and release audio focus once (other apps stay paused).
3. Backend 3 — transactional playlist insert (order corruption).
4. Backend 6 — save the position while playing (lost place).
5. Backend 4 — prune and index play history (mixes slow down over time).
6. Backend 5 — one scanner walk without the depth cap (scan time, missing tracks).
7. UI 1 and UI 6 — the queue and folder empty states (the first screens a new user sees).
8. UI 3 — stable playlist keys, so mixes work in all four languages.
9. UI 4 — "Open settings" in the setup wizard after a refusal.
10. Backend 7 — cap the worker retries (battery, and a job that never ends).

Next after those: UI 8 (hardcoded strings), Backend 12 (reload after a Settings grant), Backend 10 and 11 (Janitor cache and silent failure).

---

## Found in the 1.8.3 device test (POCO 25053PC47G, 2026-12-10)

These three came from using the app on the phone, not from reading the code. The numbers above do not change.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### T1. The last song comes back at 0:00, not at the saved place (high)
- **Where:** `service/PlaybackService.kt:2118` (`loadSavedQueueData`), `ui/viewmodels/PlaybackViewModel.kt:1478-1515` (restore and `seekTo`)
- **Now:** after a kill and reopen the song and queue come back, but the position is 0. Seen twice: killed while playing at 3:19, and killed while paused at 0:19. Both times the app reopened at 0:00.
- **Should be:** reopen at the saved position, or say clearly that this is the start. Check that `seekTo` runs after the player is ready and that `lastPos` reaches DataStore on pause.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### T2. Some tracks show no title in every list (medium)
- **Where:** `data/platform/AndroidMusicScanner.kt:84-107` (file-name fallback), `ui/adapters/TrackAdapter.kt:248`
- **Now:** on this phone 6 of 130 rows in Tracks, Queue and Search show the artist and the art but an empty title. The row is drawn, only the title text is missing.
- **Should be:** every row has a title. The fallback needs `File(path).exists()`, which can be false for a MediaStore row. Use `MediaStore` `DISPLAY_NAME`, or fall back to the last part of the path, when `exists()` is false.
- **Status:** fixed in the 1.9.0 work (code, tests and build are green).

### T3. No media card in the notification shade (medium, cause not proven)
- **Where:** `service/PlaybackService.kt:261-277` and the media3 notification setup
- **Now:** playback continues in the background and the notification is correct (`MediaStyle`, 7 actions, `android.mediaSession` token, `category=transport`), but the shade of this phone shows no media player card, and SystemUI logs `MediaPlayerWrapper: ... tried to update with no new data`. Transport commands on the session (pause, next, play) work.
- **Should be:** a media card in the shade and on the lock screen; the buttons work. First rule out the phone's Control Center media setting on a second phone.
- **Status:** fixed in 1.9.1. `MediaCardNotificationProvider` is a custom `MediaNotification.Provider`: its own channel `myusiq_playback` with DEFAULT importance, category transport, public lock-screen visibility, artwork, and previous/play-pause/next. The old channel workaround is removed. Phone check on the POCO: the card shows with artwork, title, artist, seek bar and three controls in the Control Center panel and on the lock screen. The notification shade (left pull) still shows no card on this phone; HyperOS keeps media cards in the Control Center.

