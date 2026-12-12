#!/usr/bin/env bash
# Fails when the version code of the release being tagged is not higher than the
# version code of the previous release tag (the highest v* tag below it).
#
# Usage: scripts/check_version_code.sh <tag> [current-code]
#
# The second argument exists for local dry runs: it replaces the code read from
# gradle.properties at <tag>, so the failure path can be tested without a tag.
# The step runs only for tag pushes; a branch push never calls it.
set -euo pipefail

tag=${1:?usage: check_version_code.sh <tag> [current-code]}
tag=${tag#v}

code_at() {
    git show "v$1:gradle.properties" 2>/dev/null \
        | grep -E '^MYUSIQ_VERSION_CODE=' | cut -d= -f2 | tr -d '\r[:space:]'
}

# Sort order helper: prints the lower of two dotted versions.
lower() {
    printf '%s\n%s\n' "$1" "$2" | sort -V | head -n 1
}

current=${2:-$(code_at "$tag")}
if [ -z "$current" ]; then
    echo "::error::Cannot read MYUSIQ_VERSION_CODE from gradle.properties at tag v$tag."
    exit 1
fi

# Every plain vX.Y.Z tag below this one, newest first. v2.x tags from the old
# numbering never become "previous" for a 1.x release.
previous=""
while read -r candidate; do
    [ -z "$candidate" ] && continue
    [ "$candidate" = "$tag" ] && continue
    if [ "$(lower "$candidate" "$tag")" = "$candidate" ]; then
        previous=$candidate
        break
    fi
done < <(git tag --list 'v*' --sort=-v:refname | sed 's/^v//' | grep -E '^[0-9]+(\.[0-9]+)*$')

if [ -z "$previous" ]; then
    echo "No earlier release tag below v$tag; version code $current accepted."
    exit 0
fi

previous_code=$(code_at "$previous")
if [ -z "$previous_code" ]; then
    echo "No version code at v$previous; version code $current accepted."
    exit 0
fi

echo "v$tag version code: $current | v$previous version code: $previous_code"
if [ "$current" -le "$previous_code" ]; then
    echo "::error::Version code $current for v$tag is not higher than $previous_code from v$previous. Bump MYUSIQ_VERSION_CODE in gradle.properties, or Play rejects the upload and this app never offers the update."
    exit 1
fi

echo "Version code $current is higher than $previous_code; the release can go out."
