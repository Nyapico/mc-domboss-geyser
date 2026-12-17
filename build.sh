#!/usr/bin/env bash
# Builds dist/domboss-geyser-<ver>.jar against the Geyser jar the proxy runs (API only, nothing shaded).
# Classes are compiled outside the source tree (BUILD_OUT). usage: build.sh [path/to/Geyser-Velocity.jar]
set -euo pipefail
ROOT="$(cd "$(dirname "$0")" && pwd)"
JAVA_ROOT="${JAVA_HOME:-/usr/lib/jvm/java-21-openjdk-amd64}"
GEYSER="${1:-${GEYSER_JAR:?usage: build.sh <Geyser-Velocity.jar> (or GEYSER_JAR=...)}}"
VERSION="$(tr -d '[:space:]' < "$ROOT/VERSION")"
OUT="${BUILD_OUT:-${TMPDIR:-/tmp}/domboss-geyser-build}"
DIST="${BUILD_DIST:-$ROOT/dist}"
rm -rf "$OUT/classes"; mkdir -p "$OUT/classes" "$DIST"
find "$ROOT/src/main/java" -name '*.java' > "$OUT/sources.txt"
"$JAVA_ROOT/bin/javac" -encoding UTF-8 --release 17 -cp "$GEYSER" -d "$OUT/classes" @"$OUT/sources.txt"
sed "s/\${version}/$VERSION/" "$ROOT/src/main/resources/extension.yml" > "$OUT/classes/extension.yml"
rm -f "$DIST/domboss-geyser-$VERSION.jar"
"$JAVA_ROOT/bin/jar" --create --file "$DIST/domboss-geyser-$VERSION.jar" -C "$OUT/classes" .
echo "Built $DIST/domboss-geyser-$VERSION.jar"
