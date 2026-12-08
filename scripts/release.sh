#!/usr/bin/env bash
# =============================================================================
# Myusiq release pipeline
#
# One command does the whole release:
#   ./scripts/release.sh 1.8.2
#
# Steps:
#   1. Pre-flight checks (clean git tree, keystore present, no unpushed work)
#   2. Bump versionName/versionCode in gradle.properties
#   3. Date the [Unreleased] CHANGELOG section (or accept --notes-file)
#   4. Bump the website release data (docs/main.js RELEASE object)
#   5. Build signed phone + Wear APKs (release variants)
#   6. Verify badging + signature
#   7. Commit, tag vX, push main + tag to BOTH remotes
#   8. Create the GitHub Release and upload assets via the API
#   9. Announce in the Telegram updates channel (if configured)
#  10. Verify the APK download URL is live
#
# Telegram configuration (optional):
#   export MYUSIQ_TG_TOKEN="123456:ABC..."   (BotFather token)
#   export MYUSIQ_TG_CHAT="@myusiq_updates"  (channel username or -100... id)
#   Or store them in ~/.myusiq_release_env (sourced automatically).
#
# Flags:
#   --dry-run       Do everything except commit/push/tag/upload/announce
#   --notes-file F  Use the given markdown file as the release notes body
#                   instead of the CHANGELOG's [Unreleased] section
# =============================================================================
set -euo pipefail

DRY_RUN=0
NOTES_FILE=""
VERSION=""
for arg in "$@"; do
  case "$arg" in
    --dry-run) DRY_RUN=1 ;;
    --notes-file) NOTES_FILE="__next_arg__" ;;
    --notes-file=*) NOTES_FILE="${arg#*=}" ;;
    *) if [ "$NOTES_FILE" = "__next_arg__" ]; then NOTES_FILE="$arg"; else VERSION="$arg"; fi ;;
  esac
done
if [ -z "$VERSION" ]; then
  echo "Usage: ./scripts/release.sh <version> [--dry-run] [--notes-file file.md]" >&2
  exit 1
fi
if [[ ! "$VERSION" =~ ^[0-9]+\.[0-9]+\.[0-9]+$ ]]; then
  echo "Version must look like 1.8.2" >&2; exit 1
fi

cd "$(dirname "$0")/.."
ROOT="$(pwd)"
TAG="v$VERSION"
CODE="${VERSION//./}"          # 1.8.2 -> 182 (placeholder; real scheme below)
# Version code scheme: MMMmmpp  (major*10000 + minor*100 + patch)
MAJOR=$(echo "$VERSION" | cut -d. -f1)
MINOR=$(echo "$VERSION" | cut -d. -f2)
PATCH=$(echo "$VERSION" | cut -d. -f3)
VERSION_CODE=$((MAJOR * 10000 + MINOR * 100 + PATCH))
BUILD_TOOLS="${ANDROID_HOME:-}/build-tools/37.0.0"
[ -d "$BUILD_TOOLS" ] || BUILD_TOOLS="/c/Users/Sreejith/AppData/Local/Android/Sdk/build-tools/37.0.0"

say() { printf '\n\033[1;36m==>\033[0m %s\n' "$*"; }
run() { if [ "$DRY_RUN" = 1 ]; then say "DRY-RUN skip: $*"; else "$@"; fi; }

# ---- optional env file ------------------------------------------------------
[ -f "$HOME/.myusiq_release_env" ] && . "$HOME/.myusiq_release_env"

# ---- 1. pre-flight ----------------------------------------------------------
say "Pre-flight checks"
git diff --quiet || { echo "Uncommitted changes present — commit or stash first." >&2; exit 1; }
git diff --cached --quiet || { echo "Staged changes present — commit first." >&2; exit 1; }
[ -f keystore.properties ] || { echo "keystore.properties missing — cannot sign." >&2; exit 1; }
git fetch origin --tags --quiet 2>/dev/null || true
if git rev-parse -q --verify "refs/tags/$TAG" >/dev/null; then
  echo "Tag $TAG already exists locally — refusing to double-release." >&2; exit 1
fi
BRANCH=$(git rev-parse --abbrev-ref HEAD)
[ "$BRANCH" = "main" ] || { echo "Must release from main (on: $BRANCH)" >&2; exit 1; }

# ---- 2. version bump --------------------------------------------------------
say "Bumping version to $VERSION (code $VERSION_CODE)"
python - "$VERSION" "$VERSION_CODE" <<'EOF'
import io, re, sys
version, code = sys.argv[1], sys.argv[2]
p = 'gradle.properties'
s = io.open(p, encoding='utf-8').read()
s = re.sub(r'MYUSIQ_VERSION_NAME=.*', 'MYUSIQ_VERSION_NAME=' + version, s)
s = re.sub(r'MYUSIQ_VERSION_CODE=.*', 'MYUSIQ_VERSION_CODE=' + code, s)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
EOF

# ---- 3. changelog -----------------------------------------------------------
say "Dating the changelog entry"
TODAY=$(date +%Y-%m-%d)
python - "$VERSION" "$TODAY" "$NOTES_FILE" <<'EOF'
import io, re, sys
version, today, notes_file = sys.argv[1], sys.argv[2], sys.argv[3]
p = 'CHANGELOG.md'
s = io.open(p, encoding='utf-8').read()
if notes_file != '':
    body = io.open(notes_file, encoding='utf-8').read().rstrip() + '\n'
    entry = '\n## [%s] - %s\n\n%s' % (version, today, body)
    # insert right after the intro paragraph, before the first release section
    m = re.search(r'^(All notable[^\n]*\n)', s, re.M)
    idx = m.end() if m else 0
    first_release = s.find('\n## [', idx)
    if first_release == -1:
        first_release = len(s)
    s = s[:first_release] + entry + s[first_release:]
elif '## [Unreleased]' in s:
    s = s.replace('## [Unreleased]', '## [%s] - %s' % (version, today), 1)
else:
    sys.exit('ERROR: no [Unreleased] section in CHANGELOG.md — pass --notes-file instead')
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
EOF

# ---- 4. website release data ------------------------------------------------
say "Bumping website (docs/main.js) to $TAG"
python - "$TAG" "$VERSION" <<'EOF'
import io, re, sys
tag, version = sys.argv[1], sys.argv[2]
p = 'docs/main.js'
s = io.open(p, encoding='utf-8').read()
s = s.replace("version: '1.7.0',", "version: '%s'," % version)  # legacy fallback
s = re.sub(r"version: '[\d.]+',", "version: '%s'," % version, s, count=1)
s = re.sub(r"apkUrl: '[^']*'", "apkUrl: 'https://github.com/sreejith19931/Myusiq-App/releases/download/%s/Myusiq-%s.apk'" % (tag, tag), s, count=1)
s = re.sub(r"notesUrl: '[^']*'", "notesUrl: 'https://github.com/sreejith19931/Myusiq-App/releases/tag/%s'" % tag, s, count=1)
io.open(p, 'w', encoding='utf-8', newline='\n').write(s)
EOF

# ---- 5. build ---------------------------------------------------------------
say "Building signed APKs (this takes a couple of minutes)"
[ "$DRY_RUN" = 1 ] || ./gradlew :app:assembleRelease :wear:assembleRelease -q
APP_APK="app/build/outputs/apk/release/app-release.apk"
WEAR_APK="wear/build/outputs/apk/release/wear-release.apk"

# ---- 6. verify --------------------------------------------------------------
say "Verifying APKs"
if [ "$DRY_RUN" = 0 ]; then
  for apk in "$APP_APK" "$WEAR_APK"; do
    BADGE=$("$BUILD_TOOLS/aapt.exe" dump badging "$apk" 2>/dev/null | grep -m1 '^package')
    echo "  $apk -> ${BADGE:0:100}"
    echo "$BADGE" | grep -q "versionName='$VERSION'" || { echo "  ✗ wrong versionName!" >&2; exit 1; }
    echo "$BADGE" | grep -q "versionCode='$VERSION_CODE'" || { echo "  ✗ wrong versionCode!" >&2; exit 1; }
    "$BUILD_TOOLS/apksigner.bat" verify "$apk" || { echo "  ✗ signature invalid!" >&2; exit 1; }
  done
fi

if [ "$DRY_RUN" = 1 ]; then
  say "DRY-RUN complete — nothing was committed, pushed, tagged or uploaded"
  git checkout -- gradle.properties CHANGELOG.md docs/main.js 2>/dev/null || true
  exit 0
fi

# ---- 7. commit, tag, push ---------------------------------------------------
say "Committing + tagging $TAG"
git add gradle.properties CHANGELOG.md docs/main.js
git commit -m "Release v$VERSION ($VERSION_CODE)"
git tag -a "$TAG" -m "Myusiq v$VERSION"
say "Pushing main + $TAG to both remotes"
git push origin main "$TAG"
git push app-origin main "$TAG"

# ---- 8. GitHub release ------------------------------------------------------
say "Creating the GitHub Release + uploading assets"
TOKEN=$(printf "protocol=https\nhost=github.com\n" | git credential fill 2>/dev/null | grep "^password=" | cut -d= -f2-)
REPO="sreejith19931/Myusiq-App"

# Extract this version's notes from CHANGELOG (or use --notes-file)
NOTES_MD=$(mktemp)
python - "$VERSION" "$NOTES_FILE" "$NOTES_MD" <<'EOF'
import io, re, sys
version, notes_file, out = sys.argv[1], sys.argv[2], sys.argv[3]
if notes_file != '':
    body = io.open(notes_file, encoding='utf-8').read()
else:
    s = io.open('CHANGELOG.md', encoding='utf-8').read()
    m = re.search(r'## \[%s\][^\n]*\n(.*?)(?=\n## \[)' % re.escape(version), s, re.S)
    body = m.group(1).strip() if m else 'See CHANGELOG.md for details.'
io.open(out, 'w', encoding='utf-8').write(body)
EOF

TITLE=$(python - "$VERSION" "$NOTES_MD" <<'EOF'
import io, sys, re
version = sys.argv[1]
body = io.open(sys.argv[2], encoding='utf-8').read()
title = 'Myusiq v%s' % version
# Prefer an optional first line of the notes: "Title: ..."
m = re.match(r'^Title:\s*(.+)$', body.strip(), re.M)
if m:
    title = 'Myusiq v%s — %s' % (version, m.group(1).strip())
print(title[:100])
EOF
)

CREATE_RESP=$(python - "$TOKEN" "$REPO" "$TAG" "$TITLE" "$NOTES_MD" <<'EOF'
import json, io, sys, urllib.request
token, repo, tag, title, notes_path = sys.argv[1:6]
body = {
    'tag_name': tag, 'name': title,
    'body': io.open(notes_path, encoding='utf-8').read(),
    'draft': False, 'prerelease': False,
}
req = urllib.request.Request(
    'https://api.github.com/repos/%s/releases' % repo,
    data=json.dumps(body).encode(),
    headers={'Authorization': 'token ' + token, 'Content-Type': 'application/json'})
r = json.load(urllib.request.urlopen(req))
print(r['id'])
EOF
)
RELEASE_ID="$CREATE_RESP"
echo "  release id: $RELEASE_ID"

upload() { # upload <local> <name> <content-type>
  local CODE
  CODE=$(curl -s -o /dev/null -w "%{http_code}" -X POST \
    -H "Authorization: token $TOKEN" -H "Content-Type: $3" \
    --data-binary @"$1" \
    "https://uploads.github.com/repos/$REPO/releases/$RELEASE_ID/assets?name=$2")
  echo "  $2 -> HTTP $CODE"
  [ "$CODE" = "201" ] || { echo "  ✗ upload failed" >&2; exit 1; }
  sleep 1
}
upload "$APP_APK" "Myusiq-$TAG.apk" "application/vnd.android.package-archive"
upload "$WEAR_APK" "Myusiq-Wear-$TAG.apk" "application/vnd.android.package-archive"
upload "CHANGELOG.md" "CHANGELOG.md" "text/plain"
upload "README.md" "README.md" "text/plain"

# ---- 9. Telegram announcement ----------------------------------------------
say "Telegram announcement"
if [ -n "${MYUSIQ_TG_TOKEN:-}" ] && [ -n "${MYUSIQ_TG_CHAT:-}" ]; then
  python - "$TAG" "$NOTES_MD" <<'EOF'
import io, os, sys, urllib.request, urllib.parse
tag, notes_path = sys.argv[1], sys.argv[2]
token = os.environ['MYUSIQ_TG_TOKEN']; chat = os.environ['MYUSIQ_TG_CHAT']
body = io.open(notes_path, encoding='utf-8').read()
text = ('🎵 <b>Myusiq %s is out!</b>\n\n%s\n\n⬇️ Download: '
        'https://github.com/sreejith19931/Myusiq-App/releases/tag/%s'
        % (tag, body[:3500], tag))
data = urllib.parse.urlencode({
    'chat_id': chat, 'text': text, 'parse_mode': 'HTML',
    'disable_web_page_preview': 'false'}).encode()
req = urllib.request.Request('https://api.telegram.org/bot%s/sendMessage' % token, data=data)
r = json.load(urllib.request.urlopen(req))
print('  posted:', r.get('ok'))
EOF
else
  echo "  skipped: MYUSIQ_TG_TOKEN / MYUSIQ_TG_CHAT not configured"
fi

# ---- 10. verify -------------------------------------------------------------
say "Verifying the download URL"
sleep 3
HTTP=$(curl -s -o /dev/null -w "%{http_code}" -L --max-time 60 -r 0-999 \
  "https://github.com/$REPO/releases/download/$TAG/Myusiq-$TAG.apk")
[ "$HTTP" = "200" ] || [ "$HTTP" = "206" ] || echo "  ⚠ download URL returned $HTTP (may need a minute to propagate)"
echo "  download URL -> HTTP $HTTP"

say "✅ Release $TAG complete"
echo "   Release: https://github.com/$REPO/releases/tag/$TAG"
