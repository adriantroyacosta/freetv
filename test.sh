#!/usr/bin/env bash
# Runs the tests of the code that doesn't need Android. Needs a JDK (17+).
set -euo pipefail
cd "$(dirname "$0")"
BIN="${JAVA_HOME:+$JAVA_HOME/bin/}"
rm -rf out/test && mkdir -p out/test
"${BIN}javac" -d out/test core/src/io/freemytv/ShelfOrder.java app/src/io/freemytv/ModePlan.java tests/io/freemytv/*.java
"${BIN}java" -ea -cp out/test io.freemytv.ModePlanTest
"${BIN}java" -ea -cp out/test io.freemytv.ShelfOrderTest
