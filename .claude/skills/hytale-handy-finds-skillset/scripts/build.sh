#!/bin/bash
# Quiet build. Prints the exit code, and only the errors.
. "$(dirname "$0")/_jdk.sh"
./gradlew -q build --offline > "$OUT/skybuild.txt" 2>&1; code=$?
echo "build exit $code"
[ $code -eq 0 ] || { grep -A3 'error:' "$OUT/skybuild.txt" || tail -15 "$OUT/skybuild.txt"; } | head -40
exit $code
