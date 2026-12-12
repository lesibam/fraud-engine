#!/usr/bin/env bash
# Compile (if needed) and run MockProducerMain against kafka-clients from ~/.m2.
set -euo pipefail
cd "$(dirname "$0")"

JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@25/libexec/openjdk.jdk/Contents/Home}"
export PATH="$JAVA_HOME/bin:$PATH"

CP_FILE="${CP_FILE:-/tmp/fraud-engine-cp.txt}"
if [[ ! -f "$CP_FILE" ]]; then
  mvn -q -f ../../pom.xml dependency:build-classpath -Dmdep.outputFile="$CP_FILE"
fi
CP=$(cat "$CP_FILE")

javac -cp "$CP" MockProducerMain.java
exec java -cp ".:$CP" MockProducerMain "$@"
