#!/bin/bash
# Runs the first federation of the README with nothing but the `java` of a JDK and a jar of MicroRTI for
# Java, as a user does: the native library comes out of the jar. Usage, from the root of the repository:
#   .github/try-jar.sh <jar>
# The library is copied to the directory of temporary files, then twice to a directory whose name has
# spaces and letters outside ASCII (on Windows the second time finds the copy of the first), unless file
# names are ASCII only on this system.
set -eu
jar=$1
java -version
hello() {
  local output
  output=$(java "$@" -cp "$jar" examples/hello/Hello.java)
  echo "$output"
  if [[ "$output" != *"received: hello, federation"* ]]; then
    echo "::error::the first federation did not print its greeting with $jar $*"
    exit 1
  fi
}
hello
# A virtual machine whose file names are ASCII (a C locale) cannot name the directory at all.
encoding=$(java -XshowSettings:properties -version 2>&1 | sed -n 's/^ *sun.jnu.encoding = //p' | tr -d '\r')
case "$encoding" in
  ANSI_X3.4-1968 | US-ASCII | ASCII | POSIX | "")
    echo "file names are $encoding here: no directory outside ASCII" ;;
  *)
    directory="${RUNNER_TEMP:-${TMPDIR:-/tmp}}/microrti java été"
    hello "-Dorg.microrti.native.directory=$directory"
    hello "-Dorg.microrti.native.directory=$directory" ;;
esac
echo "the jar runs the first federation"
