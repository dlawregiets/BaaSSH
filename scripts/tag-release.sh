#!/usr/bin/env bash
# Creates the next release from Conventional Commits: derives the bump from the
# commits since the last tag, updates appVersion, commits "release: vX.Y.Z", and
# tags it. Nothing is pushed.
#
#   feat: ...                  -> minor
#   feat!: / BREAKING CHANGE:  -> major
#   anything else              -> patch
#
# Releases are cut from the release branch only (main). A run that would raise the
# major version asks first, because a major jump is usually a decision, not a
# consequence of one commit.
#
# Dry run: DRY_RUN=1 (make tag-dry).
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
cd "$ROOT"

VERSION_FILE="${VERSION_FILE:-gradle.properties}"
RELEASE_BRANCH="${RELEASE_BRANCH:-main}"
DRY_RUN="${DRY_RUN:-0}"

current=$(sed -n 's/^appVersion=//p' "$VERSION_FILE" | head -n1)
if [[ -z "$current" ]]; then
  echo "appVersion is missing from $VERSION_FILE" >&2
  exit 1
fi

if ! git diff --quiet -- "$VERSION_FILE"; then
  echo "$VERSION_FILE has uncommitted changes; commit or restore it first" >&2
  exit 1
fi

branch=$(git rev-parse --abbrev-ref HEAD)
if [[ "$branch" != "$RELEASE_BRANCH" ]]; then
  if [[ "$DRY_RUN" == "0" ]]; then
    echo "releases are cut from '$RELEASE_BRANCH' only; this is '$branch'" >&2
    exit 1
  fi
  echo "note: dry run on '$branch'; a real release must run on '$RELEASE_BRANCH'" >&2
fi

last_tag=$(git describe --tags --abbrev=0 2>/dev/null || true)
range="HEAD"
if [[ -n "$last_tag" ]]; then
  range="$last_tag..HEAD"
fi

count=$(git rev-list --no-merges --count "$range")
if [[ "$count" -eq 0 ]]; then
  echo "nothing to tag: no commits since ${last_tag:-the repository start}" >&2
  exit 0
fi

subjects=$(git log --no-merges --format='%s' "$range")
bodies=$(git log --no-merges --format='%b' "$range")

# A hand-set appVersion ahead of the last tag is the version to release as-is;
# otherwise derive the bump from the commit types.
next=""
summary=""
if [[ -n "$last_tag" && "$current" != "${last_tag#v}" ]] &&
  [[ "$(printf '%s\n%s\n' "${last_tag#v}" "$current" | sort -V | tail -n1)" == "$current" ]]; then
  next="$current"
  summary="appVersion $current is ahead of $last_tag, tagging it as-is"
fi

if [[ -z "$next" ]]; then
  if grep -qE '^[a-zA-Z]+(\([^)]*\))?!:' <<<"$subjects" ||
    grep -qE '^BREAKING[ -]CHANGE:' <<<"$bodies"; then
    bump=major
  elif grep -qE '^feat(\([^)]*\))?:' <<<"$subjects"; then
    bump=minor
  else
    bump=patch
  fi
  IFS=. read -r major minor patch <<<"$current"
  case "$bump" in
    major) major=$((major + 1)); minor=0; patch=0 ;;
    minor) minor=$((minor + 1)); patch=0 ;;
    patch) patch=$((patch + 1)) ;;
  esac
  next="$major.$minor.$patch"
  summary="$bump bump: $current -> $next"
fi

tag="v$next"
if git rev-parse -q --verify "refs/tags/$tag" >/dev/null; then
  echo "tag $tag already exists" >&2
  exit 1
fi

echo "$summary ($count commit(s) since ${last_tag:-start})"

# Ask before a major jump, however it was reached: derived or hand-set.
last_major=0
if [[ -n "$last_tag" ]]; then
  last_major="${last_tag#v}"
  last_major="${last_major%%.*}"
fi
next_major="${next%%.*}"
if ((next_major > last_major)); then
  if [[ "$DRY_RUN" != "0" ]]; then
    echo "major bump ${last_tag:-none} -> $tag: a real run would ask for confirmation"
  else
    answer=""
    if [[ -t 0 ]]; then
      read -r -p "major bump ${last_tag:-none} -> $tag: continue? [y/N] " answer
    else
      echo "major bump $tag needs confirmation; rerun from a terminal" >&2
    fi
    if [[ ! "$answer" =~ ^[Yy]$ ]]; then
      echo "aborted: nothing written, nothing tagged" >&2
      exit 1
    fi
  fi
fi

if [[ "$DRY_RUN" != "0" ]]; then
  echo "dry run: left $VERSION_FILE and the tag alone"
  exit 0
fi

sed -i "s/^appVersion=.*/appVersion=$next/" "$VERSION_FILE"
if git diff --quiet -- "$VERSION_FILE"; then
  echo "appVersion is already $next; tagging without a release commit"
else
  git add "$VERSION_FILE"
  git commit -q -m "release: $tag" -- "$VERSION_FILE"
fi
git tag -a "$tag" -m "BaaSSH $tag"

echo "tagged $tag"
echo "publish with: git push && git push --follow-tags"
