# Review: Myusiq release chain

Scope: the release workflow, the GitHub README, the website (repo `docs/` and the live site), and the Telegram announcement. Facts below were checked on 2026-12-12 against the repo, the GitHub API and the live site.

State at review time: tag `v1.9.1` is pushed but the release does not exist (workflow run `48947125175` failed on missing signing secrets), so every `.../download/v1.9.1/...` link returns 404.

---

## Status

Every item below is fixed. Commits: `b9a7f2c` (workflow, scripts, Telegram), `2596286` (README), `0fcb2ef` (website, changelog page, internal reports), `6e0d4a4` (site follows the published release).

**Workflow**

1. Fixed — `b9a7f2c` (the sync step); the site also reads the newest release itself — `6e0d4a4`
2. Fixed — `b9a7f2c`
3. Fixed — `b9a7f2c`
4. Fixed — `b9a7f2c` (`scripts/extract_release_notes.py`)
5. Fixed — `b9a7f2c` (`scripts/send_telegram_announcement.py`)
6. Fixed — `b9a7f2c`
7. Fixed — `b9a7f2c`
8. Fixed — `b9a7f2c`
9. Fixed — `b9a7f2c` (`:app:lintSideloadDebug` plus an artifact upload)
10. Fixed — `b9a7f2c` (`timeout-minutes: 45`, `alpha` builds the beta variant)
11. Fine — no change

Extra fix outside this list: `scripts/release.sh` still pushed to the removed `app-origin` remote and wrote `Myusiq-App` URLs — `b9a7f2c`.

**README**

1. Fixed — `2596286`
2. Fixed — `2596286`
3. Fixed — `2596286`
4. Fixed — `2596286` (the workflow now runs lint and uploads artifacts)
5. Fixed — `2596286`
6. Fixed — `2596286`
7. Fine — no change

**Website**

1. Fixed — `0fcb2ef` (cache headers) and `6e0d4a4` (version and text follow the API)
2. Fixed — `0fcb2ef`
3. Fixed — `0fcb2ef` (card generated from `CHANGELOG.md`), `6e0d4a4` (repainted from the release)
4. Fixed — `0fcb2ef`, `6e0d4a4`
5. Fixed — `0fcb2ef`, `6e0d4a4`
6. Fixed — `0fcb2ef`
7. Fixed — `0fcb2ef` (`CHANGELOG.md` 1.9.1 bullet reworded)
8. Fixed — `0fcb2ef` (`status-report.md`, `ui-and-backend-fixes.md` and `PROMOTION_KIT.md` moved to `internal/`)
9. Fixed — `0fcb2ef` (`docs/changelog.html`)
10. Fixed — `0fcb2ef` (Wear OS button and install step)
11. Fine — no change

**Telegram post**

1. Fixed — `b9a7f2c`
2. Fixed — `b9a7f2c`
3. Fixed — `b9a7f2c`
4. Fixed — `b9a7f2c`
5. Fixed — `b9a7f2c`
6. Fixed — `b9a7f2c`
7. Fixed — `b9a7f2c`
8. Fixed — `b9a7f2c`
9. Fine — no change

Later, found while testing (fixed in `6e0d4a4`): the v1.9.0 GitHub release has an empty note body, so the site now falls back to a release-notes link instead of leaving older highlights on the card.

Not changed on purpose: `app/src/main/java/com/music/myusiq/ui/AboutFragment.kt:62` still opens `github.com/sreejith19931/Myusiq-App/issues`. It works through the redirect. Changing app source was out of scope for this pass.

---

## Workflow (`.github/workflows/build.yml`)

1. **Must fix — the release never updates the website, so the site can show an old version.**
   What is wrong: the workflow builds, creates the GitHub release and posts to Telegram. It never touches `docs/`. The site is edited by hand in a separate commit (`8ec5fd1` "chore(release): point the site at 1.9.1") and deployed separately by Vercel. Right now `docs/main.js` says `1.9.1` but the live site serves `main.js` with `version: '1.9.0'`.
   Why it matters: an announcement can go out while the website still offers the previous APK, or a link that does not exist yet. That is exactly what happens for `v1.9.1` today: `docs/main.js` points at `.../download/v1.9.1/Myusiq-v1.9.1.apk`, which returns 404, and the live site still offers `v1.9.0`.
   Exact fix: add a step after "Create Release on GitHub" that rewrites the `RELEASE` object in `docs/main.js` (`version`, `apkUrl`, `notesUrl`) from `${GITHUB_REF_NAME}` and commits it to `main`, so Vercel redeploys from the same release. Simpler and more robust alternative: stop hard-coding the version — fetch `https://api.github.com/repos/sreejith19931/Myusiq/releases/latest` in `applyRelease()` and fall back to the static values when the request fails. Then add one last step that checks `https://github.com/sreejith19931/Myusiq/releases/download/${GITHUB_REF_NAME}/Myusiq-${GITHUB_REF_NAME}.apk` returns 200 before the Telegram step runs.

2. **Must fix — the release can be created with no APK, and that fails silently.**
   What is wrong: "Prepare APKs for Release" uses `if [ -f ... ] elif [ -f ... ] fi` with no `set -e` and no final check. If neither path matches (a renamed variant, a split APK, an output folder change), the step succeeds with an empty `release-output/`. `softprops/action-gh-release` then publishes the release with only `README.md` and `CHANGELOG.md`.
   Why it matters: `GitHubUpdates.fetchLatestRelease()` returns null when the release has no non-Wear `.apk` asset (`GitHubUpdates.kt`, the `firstOrNull { ... endsWith(".apk") ... }` block), so the in-app updater shows nothing at all — no error, no prompt. The website and Telegram both link to an APK that is not there.
   Exact fix: at the top of the step add `set -euo pipefail`; after the copies, add
   `ls release-output/Myusiq-${VERSION_NAME}.apk release-output/Myusiq-Wear-${VERSION_NAME}.apk` so a missing file fails the job. Add the same check after the release step with `gh release view` or the API and fail if the two assets are absent.

3. **Must fix — the tag and the app version are not checked against each other.**
   What is wrong: nothing compares `MYUSIQ_VERSION_NAME` in `gradle.properties` (currently `1.9.1`) with `github.ref_name` (the tag). A tag pushed without a version bump builds an APK that still reports the old `versionName`.
   Why it matters: `GitHubUpdates.isNewerVersion()` compares version names, not `versionCode`. An APK built from tag `v1.9.2` with `versionName=1.9.1` will never see itself as newer, so sideloaded users get no update prompt for that release, and the app can offer a download that installs the same version again.
   Exact fix: add a step before the build:
   `test "$(grep '^MYUSIQ_VERSION_NAME=' gradle.properties | cut -d= -f2)" = "${GITHUB_REF_NAME#v}" || { echo "Version name does not match the tag"; exit 1; }`

4. **Must fix — missing changelog section is swallowed.**
   What is wrong: "Extract Version Release Notes" writes `Release v{tag}` when the `## [{tag}]` regex does not match, and the job continues.
   Why it matters: a release goes out with a placeholder body while the real notes sit in `CHANGELOG.md` under a different heading, and the Telegram post (see that section) shows the previous version's notes. Neither the run nor the release shows anything wrong.
   Exact fix: replace the `notes = match.group(0).strip() if match else ...` line with `if not match: sys.exit("No CHANGELOG.md section for " + tag)`, and raise instead of writing the fallback.

5. **Must fix — the Telegram step cannot fail the run.**
   What is wrong: `scripts/send_telegram_announcement.py` catches every exception, prints it, and exits 0. Missing `TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID` also returns 0.
   Why it matters: a wrong bot token, a bot removed from the chat, a message over Telegram's 4096-character limit, or broken HTML all produce a green run with no announcement. Nobody notices.
   Exact fix: in the script, `raise SystemExit(1)` in the `except` block, and `raise SystemExit(1)` (or `::warning::` plus exit 1) when a stable tag has no credentials. Keep skipping only for beta/rc/alpha tags.

6. **Must fix — the release event plus the tag push cancel each other.**
   What is wrong: the workflow triggers on `push: tags: v*` **and** on `release: types: [created, published]`, and "Create Release on GitHub" creates the release with `RELEASE_TOKEN`. Creating that release fires the `release` event, and because `concurrency` uses `${{ github.workflow }}-${{ github.ref }}` with `cancel-in-progress: true`, the new run (same tag ref) cancels the run that just created the release — usually right around the Telegram step.
   Why it matters: the run can be killed after the release exists but before the announcement, and then a second full build runs and tries to create the same release again. Flaky, slow, and it makes "did the announcement go out?" impossible to answer from the run list.
   Exact fix: keep the tag trigger and remove the `release` trigger, or change the condition to `if: github.event_name != 'release'`, and change the concurrency group to `${{ github.workflow }}-${{ github.event_name }}-${{ github.ref }}` so a release event cannot cancel a tag-push run.

7. **Should fix — a personal token where the built-in token works.**
   What is wrong: the release step uses `token: ${{ secrets.RELEASE_TOKEN }}`, but the job already has `permissions: contents: write`, so `${{ secrets.GITHUB_TOKEN }}` can create the release and upload assets.
   Why it matters: a PAT expires or is revoked, and from that day every release fails at the last step with an error that says nothing about the real cause. A fine-grained PAT also needs manual access to the new repo after a rename.
   Exact fix: `token: ${{ secrets.GITHUB_TOKEN }}`. Drop `secrets.RELEASE_TOKEN` from the setup notes.

8. **Should fix — the keystore step accepts an empty secret.**
   What is wrong: "Decode Release Keystore" runs `os.environ['RELEASE_KEYSTORE_BASE64']`, which is set but empty when the secret is missing, and writes a 0-byte `release.jks`. The build then fails 30 seconds later inside Gradle with "storePassword is missing" (this is exactly what run `48947125175` did).
   Why it matters: the log points at `app/build.gradle.kts:128`, not at the missing secret, so the next person debugs the wrong file.
   Exact fix: at the start of the step, `test -n "$RELEASE_KEYSTORE_BASE64" || { echo "::error::RELEASE_KEYSTORE_BASE64 is empty"; exit 1; }`, and in the build step check `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS` and `RELEASE_KEY_PASSWORD` the same way.

9. **Should fix — one of the README and the CI is wrong about lint.**
   What is wrong: the README says "CI on this repo runs `assembleDebug` + Android Lint on every push — the lint report is downloadable from the run's artifacts." The workflow runs `assembleDebug test` and has no lint task and no `actions/upload-artifact` step.
   Why it matters: contributing users are told a check exists that does not run, so lint regressions reach `main`.
   Exact fix: either add `:app:lintSideloadDebug` to the debug step and an `actions/upload-artifact@v4` step for `app/build/reports/`, or delete the sentence. Adding the step is the better choice, because `lint` already catches the translation and resource errors this project cares about.

10. **Nice to have — no job timeout, and an alpha tag builds the wrong variant.**
    What is wrong: the job has no `timeout-minutes`; a hung Gradle holds a runner for up to 6 hours. The Beta/Release selection tests only `*beta*` and `*rc*`, while `prerelease:` also treats `*alpha*` as a pre-release, so an `-alpha` tag builds the release variant and is published as a pre-release.
    Why it matters: slow failure, and a variant mismatch that nobody will notice until the APK behaves differently.
    Exact fix: add `timeout-minutes: 45` to the job, and add `|| "${GITHUB_REF_NAME}" == *"alpha"*` to the Beta branch.

11. **Fine:** `permissions: contents: write` is present and correct; the job runs unit tests before releasing; the APK file names (`Myusiq-v1.9.1.apk`, `Myusiq-Wear-v1.9.1.apk`) match the Telegram `APK_URL` and the website `apkUrl`; the release body is taken from `CHANGELOG.md`; beta/rc tags are marked pre-release.

---

## README (`README.md`)

1. **Must fix — the download link is dead.**
   What is wrong: line 162 links `https://github.com/sreejith19931/Myusiq-App/releases/download/v1.8.3/Myusiq-v1.8.3.apk`. Checked: it returns **404**. There is no `v1.8.3` release; the tags around it are `v1.8.2` and `v1.9.0`.
   Why it matters: this is the first link a new user clicks. It fails, so the install path looks broken.
   Exact fix: point it at the releases page (`https://github.com/sreejith19931/Myusiq/releases/latest`) instead of a fixed version, and keep the version-specific link only in the release body where it is generated.

2. **Must fix — the old repository name is still in four places.**
   What is wrong: line 12 (release badge and `releases/latest` link), line 142 (`git clone .../Myusiq-App.git`), line 143 (`cd Myusiq-App`), line 162 (download link).
   Why it matters: GitHub redirects the old name today, so it appears to work. The moment anyone creates a repository called `Myusiq-App` under another account, these links point at a stranger's repo, and the badge and download go with them. The clone command also teaches the wrong name.
   Exact fix: replace `sreejith19931/Myusiq-App` with `sreejith19931/Myusiq` on all four lines, and change `cd Myusiq-App` to `cd Myusiq`.

3. **Must fix — the feature list is a release behind, under a version heading.**
   What is wrong: the section is titled ``## 🚀 Key Capabilities (`v1.8.3`)`` while the current version is `1.9.1`. Nothing in it mentions the two channels or the in-place sideload update that `1.9.1` added.
   Why it matters: the README is the project's front page and it states an old version as current. It is also the file attached to every release.
   Exact fix: drop the version from the heading (`## 🚀 Key Capabilities`) so it stops ageing, and add two bullets that match `CHANGELOG.md` `[1.9.1]`: the GitHub APK updates in place through `PackageInstaller`, and the Play build carries no GitHub updater.

4. **Should fix — the CI sentence is false.**
   What is wrong: "CI on this repo runs `assembleDebug` + Android Lint on every push — the lint report is downloadable from the run's artifacts." No lint task and no artifact upload exist in the workflow.
   Why it matters: it is a checkable claim that does not hold.
   Exact fix: same as Workflow item 9 — add the lint task and the artifact upload, or remove the sentence.

5. **Should fix — a lone "Option 1" with no Option 2.**
   What is wrong: the download section is headed "Option 1: Direct APK Download (Recommended)" and has no second option.
   Why it matters: readers look for the missing second option, and the obvious one (build from source, or the Play build) is not listed here.
   Exact fix: add "Option 2: Build from source" with a link to the "Building from Source" section, or rename the heading to "Download the APK".

6. **Nice to have — the Wear APK is not mentioned.**
   What is wrong: every release ships `Myusiq-Wear-vX.apk`, but the README says only "Android 8.0+ (API 26+)" under download and never says how to install the watch app.
   Why it matters: watch users do not know the second file exists, and the watch needs a different install path.
   Exact fix: add one line under the download section: the Wear APK is the second file on the release, installed through the watch's developer/adb path or the Wear OS app.

7. **Fine:** the screenshots and `docs/images/social_banner.svg` exist; the MIT license text is correct; the Star History chart already uses `sreejith19931/Myusiq`; the "Android 8.0 / API 26+" claim matches `minSdk = 26` in `app/build.gradle.kts`; the release-build paragraph (build stops without a key) matches `app/build.gradle.kts`.

---

## Website (`docs/` and https://myusiq.vercel.app)

1. **Must fix — the live site is a release behind the repo, and the CDN served a much older page during this review.**
   What is wrong: the repo `docs/main.js` says `version: '1.9.1'`; the live `https://myusiq.vercel.app/main.js` says `version: '1.9.0'`. One fetch of the live home page during this review returned a page that said `v1.6.0` and "Studio 5-Band Equalizer"; a second fetch returned the current `v1.8.1` markup with "Studio 10-Band". Vercel answered with `X-Vercel-Cache: HIT` and `Age: 40734` (about 11 hours).
   Why it matters: visitors can be shown a page and an APK that are several releases old, and there is no step or check that notices.
   Exact fix: after a release, confirm the deployment. Better: make the page read the version from the GitHub API (item 5) so a stale cache can only show a stale version number, never a dead APK link. Also send `Cache-Control: no-cache` for `index.html` and `main.js` through `vercel.json` (`{"headers": [{"source": "/(index.html|main.js)", "headers": [{"key": "Cache-Control", "value": "public, max-age=0, must-revalidate"}]}]}`).

2. **Must fix — every GitHub link on the site uses the old repository name.**
   What is wrong: `Myusiq-App` appears in `docs/main.js` (all five `RELEASE` URLs, lines 12–16), `docs/index.html` (lines 86, 97, 111, 114, 177, 180, 445, 448, 487, 488), `docs/404.html` (line 22), `docs/privacy.html` (lines 60, 77) and `docs/PROMOTION_KIT.md` (lines 32, 96).
   Why it matters: the redirect hides it today. If the old name is ever taken, the site's download button, bug link, footer and privacy contact link all go to the wrong project. The privacy page is a legal-ish page and should not depend on a redirect.
   Exact fix: replace `sreejith19931/Myusiq-App` with `sreejith19931/Myusiq` in those five files. Only `releases/download/<tag>` paths keep a version, and the tag comes from `RELEASE.version`.

3. **Must fix — the release card is hard-coded `1.8.x` text under a `1.9.1` badge.**
   What is wrong: `docs/index.html` lines 158–180 hold the featured release block: version text `v1.8.1`, date `Dec 5, 2026`, intro "Myusiq v1.8.x brings scrobbling…", and five highlights about scrobbling, parametric EQ, widget sizes. Only the version span is rewritten by `applyRelease()`; the intro, date and highlights are not.
   Why it matters: with `main.js` at `1.9.1` the page reads "What's New in Myusiq v1.9.1" above 1.8.x features. It states the wrong facts about the release it claims to describe.
   Exact fix: either update the block together with every release (date, intro, highlights) and add it to the release checklist, or have `applyRelease()` build the block from the release body. Minimum fix now: set the version to `1.9.1`, the date to `Dec 11, 2026`, and the highlights to the `1.9.1` items (in-place sideload updates, two build channels, full translations).

4. **Must fix — the announcement banner lists `1.8.x` features under the new version.**
   What is wrong: `docs/index.html` lines 60–61: "Welcome to Myusiq [v1.9.1] — Scrobbling to ListenBrainz & Last.fm, Parametric EQ with AutoEQ Import & Quick-Shape Presets, New Widget Sizes!" The version is swapped by JS; the feature sentence is not.
   Why it matters: the banner is the first thing on the page and it advertises features from two releases ago.
   Exact fix: change the sentence to the `1.9.1` items, and keep it under about 90 characters so `banner-text-full` does not wrap on mobile.

5. **Must fix — the download button depends on a versioned URL that may not exist.**
   What is wrong: `RELEASE.apkUrl` is `.../releases/download/v1.9.1/Myusiq-v1.9.1.apk`. Checked: **404**, because the release step failed. The static HTML also defaults the same button to `.../v1.8.1/...`, so a visitor with JS blocked gets an old APK.
   Why it matters: the main call to action on the site is a dead link whenever the release step fails or is late. Nothing on the page says so.
   Exact fix: resolve the asset from `https://api.github.com/repos/sreejith19931/Myusiq/releases/latest` at page load and set `apkUrl` from the `.apk` asset that is not Wear; keep the static value as a fallback only. Point the "All GitHub Releases" button at `/releases/latest`.

6. **Should fix — structured data and the release date are hand-set.**
   What is wrong: `docs/index.html` line 40 has `"softwareVersion": "1.8.1"` in the `ld+json` block. `applyRelease()` corrects it at runtime, but crawlers and no-JS readers see `1.8.1`. Line 160's `blog-date` is also static.
   Why it matters: search results can show an old version, which contradicts the page.
   Exact fix: keep the JS correction, and also update the static `softwareVersion` and date in the same commit as `RELEASE.version` — or generate both with the release step (Workflow item 1).

7. **Should fix — `privacy.html` is the only page that describes the update behaviour, and the changelog contradicts it.**
   What is wrong: `docs/privacy.html` lines 24 and 39 say the Play build checks updates through Google Play, and the sideload build asks `api.github.com` at most once a day per version. That matches the code (`InAppUpdates.check()` runs for Play installs in both flavours; `GitHubUpdates` is sideload-only). But `CHANGELOG.md` `[1.9.1]` says "the Play build … carries no updater code or update check", which is not what the code does.
   Why it matters: a privacy page and a changelog that say different things about network calls is the kind of mismatch that costs trust, and the changelog is attached to the release.
   Exact fix: reword the `1.9.1` bullet to "carries no GitHub updater code and never contacts GitHub for updates; Play installs keep the Play update flow". Do not change `privacy.html` — it is correct.

8. **Should fix — an internal report is published on the site.**
   What is wrong: `docs/status-report.md` is served publicly (`https://myusiq.vercel.app/status-report.md` returns 200). It is an internal audit full of stale facts ("version 1.0.2 / 10002", old commit IDs, "78 changed files in the working tree").
   Why it matters: it contradicts the current version and the current feature set, and it is indexed by search engines as part of the site.
   Exact fix: move it to `docs/internal/` (not deployed) or to a branch, and delete it from `docs/`. Same for `docs/PROMOTION_KIT.md`, which still says `v1.4.1`.

9. **Should fix — there is no changelog page.**
   What is wrong: `docs/sitemap.xml` lists only `/` and `/privacy`. The site has no page that lists versions; the featured card shows one release only.
   Why it matters: users who want to know what changed in 1.9.1, or whether a bug was fixed in 1.9.0, have no path on the site. The Telegram post links to GitHub for notes, which works, but the site itself cannot answer "what changed".
   Exact fix: add `docs/changelog.html` that loads `https://raw.githubusercontent.com/sreejith19931/Myusiq/main/CHANGELOG.md` (or the GitHub releases API) and renders the sections, plus an entry in `sitemap.xml`. Link it from the navbar and the release card.

10. **Nice to have — the download text promises a Wear APK the button does not give.**
    What is wrong: line ~442 says "Includes phone and Wear OS APKs", but the single button downloads only the phone APK.
    Why it matters: a watch user clicks the phone APK and gets an install error on the watch.
    Exact fix: add a second button for `Myusiq-Wear-<version>.apk`, or say that the Wear file is on the releases page.

11. **Fine:** the meta description, OG tags and `ld+json` description all say 10-band EQ, which matches the app; `sitemap.xml` `lastmod` is current; the install steps ("Install from Unknown Sources", grant audio permissions) are right for this app; `main.js` handles a failed `localStorage` and a failed `ld+json` parse without breaking the page.

---

## Telegram post (`scripts/send_telegram_announcement.py`)

1. **Must fix — a failed announcement looks like a success.**
   What is wrong: `urlopen` sits in a `try`/`except` that prints the error. Missing credentials also just print and return.
   Why it matters: the workflow step passes, the release looks complete, and no message was sent. Telegram's usual failures (bad token, bot removed from the chat, 400 for a message over 4096 characters, rejected HTML) all land here.
   Exact fix: `except Exception as err: print(...); raise SystemExit(1)`, and return a non-zero exit when a stable tag has no `TELEGRAM_BOT_TOKEN` / `TELEGRAM_CHAT_ID`.

2. **Must fix — the post can show the wrong version's notes.**
   What is wrong: the script splits `CHANGELOG.md` and keeps the **first** `## [...]` block, whatever it is. It never checks that the heading matches `TAG_NAME`.
   Why it matters: release `v1.9.2` with no changelog entry yet posts the full `1.9.1` notes under "Myusiq v1.9.2 is now live!" — silently. The GitHub release body for the same run says "Release v1.9.2", so the two disagree.
   Exact fix: build the regex from the tag, `re.search(rf'^## \[{re.escape(tag.lstrip("v"))}\]', content, re.M)`, take the block that starts there, and exit non-zero when there is no match.

3. **Must fix — no length guard.**
   What is wrong: the message is built from every `- ` line in the section. `1.9.1` is 786 characters, but `1.9.0` already has 13 items with long paragraphs, and a bigger release will pass Telegram's 4096-character limit and be rejected with 400 — which item 1 then hides.
   Why it matters: bigger releases are exactly the ones with an announcement, so this fails when it matters most.
   Exact fix: after building `message`, `if len(message) > 4000: trim the item list and add "…and more in the full changelog"`, or split into a second message.

4. **Should fix — the grouping is lost.**
   What is wrong: the parser keeps only lines that start with `- `, so `### Added`, `### Changed`, `### Fixed` disappear and all items become one flat list.
   Why it matters: a reader cannot tell a new feature from a bug fix, which is the main reason to read a changelog.
   Exact fix: iterate the block line by line, remember the last `### Heading`, and emit `<b>Added</b>` style group headers before their items (escape the heading text with `escape_html`).

5. **Should fix — the APK link is never checked before it is posted.**
   What is wrong: `APK_URL` is built in the workflow from the tag, and the script posts it without asking whether the asset exists. The release step can attach no APK (Workflow item 2).
   Why it matters: the "Direct APK Download" button is the point of the post. A dead button on a public channel is worse than no post.
   Exact fix: before sending, `urllib.request.urlopen(urllib.request.Request(apk_url, method='HEAD'))` and require status 200; on failure, post without the APK button (or exit 1).

6. **Should fix — the fallback URLs still use the old repository name.**
   What is wrong: `release_url` and `apk_url` default to `https://github.com/sreejith19931/Myusiq-App/...` when the env vars are absent.
   Why it matters: a local run or a changed workflow would post a link that only works through the rename redirect.
   Exact fix: change both defaults to `sreejith19931/Myusiq`.

7. **Nice to have — the post omits the Wear APK and the changelog page.**
   What is wrong: the release ships `Myusiq-Wear-v1.9.1.apk` and the site has release highlights, but the post only offers the phone APK, the website and GitHub notes.
   Why it matters: watch owners and readers who want detail get one less path.
   Exact fix: add a third button `⌚ Wear OS APK` pointing at `.../Myusiq-Wear-<tag>.apk`, and mention the changelog in the body.

8. **Nice to have — the body is a wall of long paragraphs.**
   What is wrong: each bullet is a full paragraph from the changelog (some are 3 sentences), so the post is hard to scan on a phone.
   Why it matters: announcements are read on a phone, in one glance.
   Exact fix: keep only the first sentence of each item, or cap each item at about 180 characters with an ellipsis.

9. **Fine:** HTML is escaped (`&`, `<`, `>` are `&amp;`, `&lt;`, `&gt;`), `**bold**` becomes `<b>`, the three inline buttons are well formed, beta/rc/alpha tags are never announced, the post is skipped cleanly for those tags, and the message header names the tag.

---

## The five fixes to do first

1. Make the release step fail when the APK is missing, and check the tag matches `MYUSIQ_VERSION_NAME`.
2. Connect the website to the release (or read the latest release from the GitHub API) so it cannot offer a version that is not on GitHub.
3. Fix the README download link — it is 404 today — and replace the old `Myusiq-App` name in the README and the site.
4. Make the Telegram errors and the missing changelog section fail the run instead of passing silently.
5. Remove the `release` trigger or change the concurrency group, so the workflow cannot cancel its own release run.
