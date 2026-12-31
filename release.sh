#!/usr/bin/env bash
# release.sh <work folder>: a release of the JAR that make.sh has made there, if it says something else than that of the last release. For the workflow: needs gh, and GH_TOKEN.
# A file that was published never changes: whoever downloads it knows its checksum.
set -euo pipefail
JAR="$(ls "$1"/jdk-nullness-*.jar)"; NAME="$(basename "$JAR")"; VERSION="${NAME#jdk-nullness-}"; VERSION="${VERSION%.jar}"
LAST="$(gh release list --limit 1 --json tagName --jq '.[].tagName')"
# What it says of null, without the revision that it is made of
said() { unzip -p "$1" 'nullness/*' | sha256sum | cut -d' ' -f1; }
if [ -n "$LAST" ]; then
  rm -rf "$1/last"; gh release download "$LAST" --pattern 'jdk-nullness-*.jar' --dir "$1/last"
  if [ "$(said "$1/last/jdk-nullness-$LAST.jar")" = "$(said "$JAR")" ]; then echo "Nothing new since $LAST"; exit 0; fi
  if [ "$LAST" = "$VERSION" ]; then echo "::error::There is a release $VERSION already, and its file says something else"; exit 1; fi
fi
(cd "$1" && sha256sum "$NAME" > "$NAME.sha256")
{ unzip -p "$JAR" SOURCE; echo; echo "SHA-256: \`$(cut -d' ' -f1 "$JAR.sha256")\`"; } > "$1/notes.md"
gh release create "$VERSION" "$JAR" "$JAR.sha256" --title "$VERSION" --notes-file "$1/notes.md"
