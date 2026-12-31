#!/usr/bin/env bash
# make.sh <work folder> [revision]: makes jdk-nullness-<version>.jar in the work folder, from a revision of github.com/jspecify/jdk, or from the newest one. README.md says what for.
# The version is the day of that revision. Needs git, and a JDK of 21 or newer. It fetches 3,600 files, which takes a minute or more; making the JAR takes seconds.
# INSTALL=1 puts it where Chord's Gradle plugin looks for it, too. The plugin takes no other file than the one it was made for.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; mkdir -p "$1"; WORK="$(cd "$1" && pwd)"; REVISION="${2:-main}"; JDK="$WORK/jdk"
# Of each module what a program can use. Folders in the root of the repository are left out, and its files, which have the license, are there
FOLDERS=(); for module in base desktop logging management net.http prefs sql xml; do FOLDERS+=("src/java.$module/share/classes/java" "src/java.$module/share/classes/javax"); done
[ -d "$JDK/.git" ] || { git init -q "$JDK"; git -C "$JDK" remote add origin https://github.com/jspecify/jdk; git -C "$JDK" config core.autocrlf false; }
git -C "$JDK" sparse-checkout set "${FOLDERS[@]}"
git -C "$JDK" fetch -q --depth 1 --filter=blob:none origin "$REVISION"
git -C "$JDK" -c advice.detachedHead=false checkout -q --force FETCH_HEAD
REVISION="$(git -C "$JDK" rev-parse HEAD)"; VERSION="$(TZ=UTC git -C "$JDK" log -1 --format=%cd --date=format-local:%Y.%m.%d)"
rm -f "$WORK"/jdk-nullness-*.jar
JAR="$WORK/jdk-nullness-$VERSION.jar"; path() { if command -v cygpath > /dev/null; then cygpath -w "$1"; else echo "$1"; fi; }
"${JAVA_HOME:+$JAVA_HOME/bin/}java" "$(path "$HERE/JdkNullness.java")" "$(path "$JDK")" "$REVISION" "$(path "$JAR")"
if [ -n "${INSTALL:-}" ]; then mkdir -p "$HOME/.chord/cache/jdk-nullness"; cp "$JAR" "$HOME/.chord/cache/jdk-nullness/"; fi
