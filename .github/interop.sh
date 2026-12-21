#!/bin/bash
# Runs the interoperability scenario of MicroRTI with a jar of this library: a federate written against the
# standard Java API, kept in the MicroRTI repository, against a fresh `microrti` server for each run.
# Usage, from the root of this repository:
#   .github/interop.sh <jar> <checkout of the MicroRTI repository> <microrti server>
# A checkout whose interop/ci.sh has the client microrti-java makes its runs: single (99 steps) and pair
# (247 steps) on tcp, ws, tls, wss and tls-auth (the certificate of the server checked against a trust
# anchor). An older checkout (v0.7.1) runs its scenario as it is, single and pair, on tcp only: it gives
# the RTI address without a scheme, which this library reads as tcp, and settings of another library,
# which it reports as ignored (4.2). The outputs and the server logs go to $MICRORTI_INTEROP_LOGS.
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
if grep -q 'microrti-java' "$src/interop/ci.sh"; then
  export MICRORTI_JAVA_JAR="$jar"
  for transport in tcp ws tls wss tls-auth; do
    for mode in single pair; do
      "$src/interop/ci.sh" microrti-java "$transport" "$mode" > /dev/null || status=1
      out="$MICRORTI_INTEROP_LOGS/microrti-java-$transport-$mode.out"
      grep '^RESULT ' "$out" | sed "s/^/$transport $mode: /" || true
    done
  done
  exit "$status"
fi

# An older checkout: the scenario compiled against the jar alone, one fresh server per run.
scenarios=("$src"/interop/*/src/microrti/interop)
scenario=${scenarios[0]}
[ -d "$scenario" ] || { echo "error: no interoperability scenario in $src/interop" >&2; exit 2; }
classes=$(mktemp -d)
javac --release 11 -Xlint:all -Werror -encoding UTF-8 -cp "$jar" -d "$classes" "$scenario"/*.java
for mode in single pair; do
  case "$mode" in
    single) groups=(--time --sync --mom --mom-ext --save) ;; # 99 steps
    pair) groups=(--time --sync --mom --mom-ext --objects --ownership --ddm --save --burst 100) ;; # 247 steps
  esac
  name="microrti-java-tcp-$mode"
  listen="$MICRORTI_INTEROP_LOGS/$name.listen"
  "$MICRORTI_BIN" --listen tcp://127.0.0.1:0 > "$listen" 2> "$MICRORTI_INTEROP_LOGS/$name.server.log" &
  server=$!
  port=""
  for _ in $(seq 1 100); do
    port=$(sed -n 's/^listening on .*:\([0-9][0-9]*\)$/\1/p' "$listen" | head -n 1)
    [ -n "$port" ] && break
    kill -0 "$server" 2> /dev/null || break
    sleep 0.1
  done
  run=0
  if [ -n "$port" ]; then
    java -cp "$classes:$jar" microrti.interop.Main "127.0.0.1:$port" "$src/fom/RestaurantFOMmodule-2025.xml" \
      "$mode" --strict "${groups[@]}" > "$MICRORTI_INTEROP_LOGS/$name.out" 2>&1 || run=$?
  else
    echo "error: the server did not report its port" > "$MICRORTI_INTEROP_LOGS/$name.out"
    run=2
  fi
  kill "$server" 2> /dev/null || true
  wait "$server" 2> /dev/null || true
  result=$(grep '^RESULT ' "$MICRORTI_INTEROP_LOGS/$name.out" || tail -n 1 "$MICRORTI_INTEROP_LOGS/$name.out")
  echo "tcp $mode: $result (exit status $run)"
  if [ -n "${GITHUB_STEP_SUMMARY:-}" ]; then
    echo "- \`$name\`: \`$result\`, exit status $run" >> "$GITHUB_STEP_SUMMARY"
  fi
  if [ "$run" != 0 ]; then
    out="$MICRORTI_INTEROP_LOGS/$name.out"
    detail=$(grep -m 1 '^STEP .* FAIL' "$out" || tail -n 1 "$out")
    if [ "${GITHUB_ACTIONS:-}" = true ]; then
      echo "::error title=interop $name::exit status $run: ${detail//'%'/%25}"
    else
      echo "error: $name: exit status $run: $detail" >&2
    fi
    status=1
  fi
done
rm -rf "$classes"
exit "$status"
