#!/usr/bin/env bash
set -euo pipefail
readonly tag=v0.0.1
readonly repo=ShamelesAbyss/Vesperwake
readonly title='Vesperwake v0.0.1 · Lantern at the Threshold'
[[ "$GITHUB_REPOSITORY" == "$repo" && "$GITHUB_REF" == refs/heads/main ]]
[[ "$GITHUB_SHA" =~ ^[a-f0-9]{40}$ ]]
[[ "$(gh repo view "$repo" --json visibility --jq .visibility)" == PRIVATE ]] ||
  { echo 'Unexpected repository visibility; no release written' >&2; exit 1; }
[[ "$(git rev-parse HEAD)" == "$GITHUB_SHA" && "$(cat ready/SOURCE-COMMIT.txt)" == "$GITHUB_SHA" ]]
(cd ready; sha256sum --strict --check SHA256SUMS.txt)
tmp=$(mktemp -d "$RUNNER_TEMP/release-readback.XXXXXX")
trap 'rm -rf -- "$tmp"' EXIT
mkdir "$tmp/draft" "$tmp/published"
if gh release view "$tag" --repo "$repo" --json isDraft,isPrerelease >"$tmp/release" 2>"$tmp/release-error"; then
  echo 'A release record already exists. No asset or release was overwritten.' >&2
  exit 1
fi
grep -iq 'release not found' "$tmp/release-error" ||
  { echo 'Could not establish the absence of an existing release.' >&2; exit 1; }
if existing=$(gh api "repos/$repo/git/ref/tags/$tag" --jq '.object.type+" "+.object.sha' 2>"$tmp/tag-error"); then
  [[ "$existing" == "commit $GITHUB_SHA" ]] ||
    { echo 'Refusing to change an existing release tag' >&2; exit 1; }
else
  grep -Fq '(HTTP 404)' "$tmp/tag-error" ||
    { echo 'Cannot verify whether the release tag exists' >&2; exit 1; }
  [[ "$(gh api --method POST "repos/$repo/git/refs" -f "ref=refs/tags/$tag" -f "sha=$GITHUB_SHA" --jq .object.sha)" == "$GITHUB_SHA" ]]
fi
gh release create "$tag" --repo "$repo" --verify-tag --draft --title "$title" --notes-file READY-RELEASE-NOTES.md \
  ready/Vesperwake-v0.0.1-android.apk ready/APK-QUALIFICATION.json ready/SOURCE-COMMIT.txt \
  ready/signed-runtime.json ready/signed-gameplay.png ready/signed-restored-slot.png ready/SHA256SUMS.txt
gh release download "$tag" --repo "$repo" --dir "$tmp/draft" --pattern '*'
(cd "$tmp/draft"; cmp SHA256SUMS.txt "$GITHUB_WORKSPACE/ready/SHA256SUMS.txt"; sha256sum --strict --check SHA256SUMS.txt)
gh release edit "$tag" --repo "$repo" --draft=false --prerelease=false --latest
[[ "$(gh release view "$tag" --repo "$repo" --json isDraft,isPrerelease --jq '.isDraft or .isPrerelease')" == false ]]
gh release download "$tag" --repo "$repo" --dir "$tmp/published" --pattern '*'
(cd "$tmp/published"; cmp SHA256SUMS.txt "$GITHUB_WORKSPACE/ready/SHA256SUMS.txt"; sha256sum --strict --check SHA256SUMS.txt)
[[ "$(gh api "repos/$repo/git/ref/tags/$tag" --jq .object.sha)" == "$GITHUB_SHA" ]]
gh release view "$tag" --repo "$repo" --json url --jq .url
