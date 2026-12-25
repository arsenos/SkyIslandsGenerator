#!/bin/bash
# find.sh ClassName [only lines with this] [jar]   Full name and public methods of a class, packages shortened.
. "$(dirname "$0")/_jdk.sh"
JAR="${3:-libs/HytaleServer.jar}"
[ -n "$1" ] || { echo "find.sh ClassName [text] [jar]"; exit 1; }
names=$(unzip -l "$JAR" | awk '{print $4}' | grep -E "(^|/|\\$)$1\.class$" | sed 's/\.class$//' | tr / .)
[ -n "$names" ] || { echo "No class $1. Close to it:"; unzip -l "$JAR" | awk '{print $4}' | grep -i "$1" | head -10; exit 1; }
for n in $names; do
  echo "== $n"
  "$J/bin/javap" -cp "$JAR" "$n" | sed '1,2d;$d' | grep -i -- "${2:-}" | sed -E 's/([a-z_0-9]+\.)+([A-Z])/\2/g' | head -60
done
