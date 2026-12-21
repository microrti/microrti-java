#!/bin/bash
# Fails when a test that needs the binaries of MicroRTI was skipped: a binary that is missing must not
# pass for a green run. Run after `./mvnw verify`, from the root of the repository.
set -eu
for suite in NetworkTest ExamplesTest; do
  report="target/surefire-reports/TEST-org.microrti.$suite.xml"
  if ! grep -q '<testsuite [^>]*skipped="0"' "$report"; then
    echo "::error::$suite did not run every test: are MICRORTI_BIN and MICRORTI_CHAT_BIN the binaries of MicroRTI?"
    exit 1
  fi
done
echo "the network tests ran"
