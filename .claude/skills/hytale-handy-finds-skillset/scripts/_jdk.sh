# finds the JDK: JAVA_HOME, else the newest one in ~/.jdks
J="${JAVA_HOME:-$(ls -d "$HOME"/.jdks/*25* 2>/dev/null | tail -1)}"
[ -x "$J/bin/javap" ] || [ -x "$J/bin/javap.exe" ] || { echo "No JDK found. Set JAVA_HOME."; exit 1; }
export JAVA_HOME="$J"
OUT="${TMPDIR:-${TEMP:-/tmp}}"
