#!/usr/bin/env bash
set -euo pipefail

if [[ $# != 1 || "$1" != /* || ! -d "$1" ]]; then
  echo "Usage: $0 /absolute/path/to/empty/scratch-directory" >&2
  exit 2
fi
ROOT="$(cd -- "$(git rev-parse --show-toplevel)" && pwd -P)"
OUT="$(cd -- "$1" && pwd -P)"
case "$OUT/" in "$ROOT/"*) echo "Output must be outside the checkout" >&2; exit 2 ;; esac
entries="$(find "$OUT" -mindepth 1 -maxdepth 1 -print -quit)"
if [[ -n "$entries" ]]; then echo "Output must be empty: $OUT" >&2; exit 2; fi
# The historical release does not ship a wrapper.
GRADLE_BIN="${GRADLE_BIN:-gradle}"
if ! command -v "$GRADLE_BIN" >/dev/null || ! "$GRADLE_BIN" --offline --version | grep -Fx "Gradle 8.11.1" >/dev/null; then
  echo "Installed Gradle 8.11.1 required; set GRADLE_BIN if necessary." >&2
  exit 2
fi

RELEASE_SHA=ac78ab186a250c5e454f94292793ff145c5417d3
TAG_SHA="$(git -C "$ROOT" rev-parse 'refs/tags/v0.0.2^{commit}')"
if [[ "$TAG_SHA" != "$RELEASE_SHA" ]]; then
  echo "v0.0.2 tag mismatch: expected $RELEASE_SHA, got $TAG_SHA" >&2
  exit 2
fi

TMP="$(mktemp -d "${TMPDIR:-/tmp}/vesperwake-v002-writer.XXXXXX")"
WORKTREE="$TMP/release"
cleanup() {
  git -C "$ROOT" worktree remove --force "$WORKTREE" >/dev/null 2>&1 || true
  rm -rf "$TMP"
}
trap cleanup EXIT

git -C "$ROOT" worktree add --detach "$WORKTREE" "$RELEASE_SHA" >/dev/null
GENERATOR="$ROOT/tools/v002/V002SaveFixtureGenerator.kt"
DEST="$WORKTREE/core/src/test/kotlin/com/shamelessabyss/vesperwake/core/V002SaveFixtureGenerator.kt"
cp "$GENERATOR" "$DEST"
cat >> "$WORKTREE/core/build.gradle.kts" <<'TASK'

tasks.register<JavaExec>("generateV002CompatibilityFixtures") {
    dependsOn(tasks.testClasses)
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("com.shamelessabyss.vesperwake.core.V002SaveFixtureGeneratorKt")
    args(project.findProperty("v002OutputDir")?.toString() ?: error("Pass -Pv002OutputDir"))
}
TASK

"$GRADLE_BIN" -p "$WORKTREE" :core:generateV002CompatibilityFixtures \
  --offline --no-daemon -Pandroid.builder.sdkDownload=false "-Pv002OutputDir=$OUT"

golden="$ROOT/core/src/test/resources/v002-eidolith-saves"
for size in tiny small medium large huge titanic; do
  expected="$(sed -n 's/^rawSha256=//p' "$golden/$size.properties")"
  [[ "$expected" =~ ^[a-f0-9]{64}$ ]]
  printf '%s  %s.bin\n' "$expected" "$size" | (cd -- "$OUT" && sha256sum --strict --check --status)
  cmp -- "$golden/$size.bin" "$OUT/$size.bin"
  cmp -- "$golden/$size.properties" "$OUT/$size.properties"
done
echo "Regenerated and verified all six binary/manifest pairs from $RELEASE_SHA in $OUT"
