#!/bin/bash
# Runs inside a container of a Linux distribution, from the root of the repository, with the JDKs of the
# distribution installed: tries the jar with each of them (.github/try-jar.sh). Usage:
#   .github/try-in-container.sh <jar>
# On a musl system without libgcc, the first attempt must fail and say which package is missing.
set -eu
jar=$1
homes=$(find /usr/lib/jvm -mindepth 1 -maxdepth 1 -type d | sort)
if [ -f /etc/alpine-release ] && [ ! -e /usr/lib/libgcc_s.so.1 ] && [ ! -e /lib/libgcc_s.so.1 ]; then
  home=$(echo "$homes" | head -1)
  if output=$("$home/bin/java" -cp "$jar" examples/hello/Hello.java 2>&1); then
    echo "$output"
    echo "::error::the library loaded without libgcc_s.so.1"
    exit 1
  fi
  if [[ "$output" != *"install the package libgcc"* ]]; then
    echo "$output"
    echo "::error::without libgcc, the error does not name the package"
    exit 1
  fi
  echo "without libgcc, the loader says: ${output%%$'\n'*}"
  apk add --no-cache --quiet libgcc
fi
tried=0
for home in $homes; do
  [ -x "$home/bin/javac" ] || continue
  PATH="$home/bin:$PATH" bash .github/try-jar.sh "$jar"
  tried=$((tried + 1))
done
if [ "$tried" -lt 2 ]; then
  echo "::error::only $tried JDK found in /usr/lib/jvm"
  exit 1
fi
