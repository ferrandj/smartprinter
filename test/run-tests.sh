#!/usr/bin/env bash
# Tests locaux : fausse imprimante + parsers + IPP. Aucune vraie imprimante.
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLS="${TOOLS:-$HOME/workspace/tools/android-build}"
export PATH="$TOOLS/jdk/bin:$PATH"
mkdir -p build/test-classes
javac -encoding UTF-8 -cp test/lib/json.jar -d build/test-classes \
  src/app/smartprinter/Net.java src/app/smartprinter/PrinterApi.java \
  src/app/smartprinter/Ipp.java src/app/smartprinter/Escl.java \
  test/app/smartprinter/FausseImprimante.java \
  test/app/smartprinter/Tests.java
java -cp build/test-classes:test/lib/json.jar app.smartprinter.Tests
