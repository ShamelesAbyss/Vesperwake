#!/usr/bin/env bash
set -euo pipefail

ROOT="$(git rev-parse --show-toplevel)"
RELEASE_SHA=ac78ab186a250c5e454f94292793ff145c5417d3
TAG_SHA="$(git -C "$ROOT" rev-parse 'refs/tags/v0.0.2^{commit}')"
if [[ "$TAG_SHA" != "$RELEASE_SHA" ]]; then
  echo "v0.0.2 tag mismatch: expected $RELEASE_SHA, got $TAG_SHA" >&2
  exit 2
fi

OUT="${1:-$ROOT/core/src/test/resources/v002-eidolith-saves}"
mkdir -p "$OUT"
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

GRADLE_BIN="${GRADLE_BIN:-/home/ubuntu/toolchains/gradle-8.11.1/bin/gradle}"
"$GRADLE_BIN" -p "$WORKTREE" :core:generateV002CompatibilityFixtures \
  --no-daemon "-Pv002OutputDir=$OUT"

echo "Generated six synthetic saves with v0.0.2 writer $RELEASE_SHA in $OUT"
