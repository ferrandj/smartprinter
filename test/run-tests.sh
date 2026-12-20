#!/usr/bin/env bash
# Tests locaux : fausse imprimante + parsers + IPP, puis v2 (textes fr/en/es,
# etats traduits, PDF multi-pages, controle pre-impression et suivi de job).
# Aucune vraie imprimante.
set -euo pipefail
cd "$(dirname "$0")/.."
TOOLS="${TOOLS:-$HOME/workspace/tools/android-build}"
export PATH="$TOOLS/jdk/bin:$PATH"
mkdir -p build/test-classes
javac -encoding UTF-8 -cp test/lib/json.jar -d build/test-classes \
  src/app/smartprinter/Net.java src/app/smartprinter/PrinterApi.java \
  src/app/smartprinter/Ipp.java src/app/smartprinter/Escl.java \
  src/app/smartprinter/I18n.java src/app/smartprinter/StatusText.java \
  src/app/smartprinter/Pdf.java src/app/smartprinter/Preflight.java \
  test/app/smartprinter/FausseImprimante.java \
  test/app/smartprinter/Tests.java \
  test/app/smartprinter/TestsV2.java \
  test/app/smartprinter/TestsPreflight.java
java -cp build/test-classes:test/lib/json.jar app.smartprinter.Tests
java -cp build/test-classes:test/lib/json.jar app.smartprinter.TestsV2
java -cp build/test-classes:test/lib/json.jar app.smartprinter.TestsPreflight
