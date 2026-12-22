#!/bin/bash
# Runs the interoperability scenario of MicroRTI with a jar of this library: a federate written against the
# standard Java API, kept in the MicroRTI repository, against a fresh `microrti` server for each run.
# Usage, from the root of this repository:
#   .github/interop.sh <jar> <checkout of the MicroRTI repository> <microrti server>
# The interop/ci.sh of the checkout (MicroRTI 0.7.2 or later) makes the runs of the client microrti-java:
# single (99 steps) and pair (247 steps) on tcp, ws, tls, wss and tls-auth (the certificate of the server
# checked against a trust anchor). The outputs and the server logs go to $MICRORTI_INTEROP_LOGS.
set -euo pipefail
[ $# = 3 ] || { echo "usage: $0 <jar> <checkout of MicroRTI> <microrti server>" >&2; exit 2; }
absolute() { echo "$(cd "$(dirname "$1")" && pwd)/$(basename "$1")"; }
jar=$(absolute "$1")
src=$(cd "$2" && pwd)
export MICRORTI_BIN
MICRORTI_BIN=$(absolute "$3")
export MICRORTI_INTEROP_LOGS="${MICRORTI_INTEROP_LOGS:-${RUNNER_TEMP:-${TMPDIR:-/tmp}}/interop-logs}"
mkdir -p "$MICRORTI_INTEROP_LOGS"
[ -f "$jar" ] && [ -x "$MICRORTI_BIN" ] || { echo "error: $jar or $MICRORTI_BIN not found" >&2; exit 2; }
echo "MicroRTI checkout: $(git -C "$src" describe --tags --always 2>/dev/null || echo unknown)"

status=0
grep -q 'microrti-java' "$src/interop/ci.sh" || {
  echo "error: the interop/ci.sh of $src has no client microrti-java (MicroRTI 0.7.2 or later needed)" >&2
  exit 2
}
export MICRORTI_JAVA_JAR="$jar"
for transport in tcp ws tls wss tls-auth; do
  for mode in single pair; do
    "$src/interop/ci.sh" microrti-java "$transport" "$mode" > /dev/null || status=1
    out="$MICRORTI_INTEROP_LOGS/microrti-java-$transport-$mode.out"
    grep '^RESULT ' "$out" | sed "s/^/$transport $mode: /" || true
  done
done
exit "$status"
