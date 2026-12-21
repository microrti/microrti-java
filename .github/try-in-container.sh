#!/bin/bash
# Runs inside a container of a Linux distribution, from the root of the repository, with the JDKs of the
# distribution installed: tries the jar with each of them (.github/try-jar.sh). Usage:
#   .github/try-in-container.sh <jar> [tests]
# On a musl system without libgcc, the first attempt must fail and say which package is missing.
# With `tests`, the whole test suite then runs on the native libraries taken out of the jar, with the oldest
# JDK of the image, as the job `try` of the release workflow runs it on the other systems.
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
oldest=
for home in $homes; do
  [ -x "$home/bin/javac" ] || continue
  PATH="$home/bin:$PATH" bash .github/try-jar.sh "$jar"
  tried=$((tried + 1))
  oldest=${oldest:-$home}
done
if [ "$tried" -lt 2 ]; then
  echo "::error::only $tried JDK found in /usr/lib/jvm"
  exit 1
fi
if [ "${2-}" = tests ]; then
  export JAVA_HOME=$oldest
  rm -rf taken && mkdir taken
  (cd taken && "$JAVA_HOME/bin/jar" xf "../$jar" org/microrti/native)
  # The wrapper downloads Maven once; a download that fails for a moment is tried again.
  for attempt in 1 2 3; do
    if ./mvnw --batch-mode --version; then break; fi
    [ "$attempt" -lt 3 ] || exit 1
    sleep 20
  done
  ./mvnw --batch-mode --no-transfer-progress -Dmicrorti.native.prebuilt=taken/org/microrti/native verify
fi
