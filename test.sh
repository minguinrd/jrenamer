#!/bin/bash
# Usage: ./test.sh [word...]   runs only the tests whose name contains one of the words
set -e
cd "$(dirname "$0")"

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$WORK/tmp" "$WORK/prefs/.java/.userPrefs"

javac --release 17 -d "$WORK/classes" src/ImageRenamer.java test/ImageRenamerTest.java

# Separate preferences and temp folder so tests never touch the user's saved folders or leave files behind
java -Djava.util.prefs.userRoot="$WORK/prefs" -Djava.io.tmpdir="$WORK/tmp" \
     -cp "$WORK/classes" ImageRenamerTest "$@"
