#!/usr/bin/env bash
# Compila e testa o módulo core sem Android SDK nem internet,
# usando o compilador Kotlin que vem dentro do Gradle.
# No seu PC, prefira: ./gradlew :core:test
set -euo pipefail
cd "$(dirname "$0")/.."
L=${GRADLE_LIB:-$(dirname "$(readlink -f "$(command -v gradle)")")/../lib}
STD=$L/kotlin-stdlib-2.0.21.jar
TESTCP=$L/junit-4.13.2.jar:$L/hamcrest-core-1.3.jar
KC="$L/kotlin-compiler-embeddable-2.0.21.jar:$STD:$L/kotlin-script-runtime-2.0.21.jar:$L/kotlin-reflect-2.0.21.jar:$L/kotlin-daemon-embeddable-2.0.21.jar:$L/trove4j-1.0.20200330.jar:$(ls $L/annotations-*.jar 2>/dev/null | head -1):$(ls $L/kotlinx-coroutines-core-jvm-*.jar | head -1)"
OUT=build/core-test
rm -rf "$OUT"; mkdir -p "$OUT"
java -cp "$KC" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -nowarn -cp "$STD:$TESTCP" -d "$OUT" \
  $(find core/src/main/kotlin core/src/test/kotlin -name '*.kt') 2>&1 | grep -v "Picked up" || true
[ -n "$(find "$OUT" -name '*Test.class')" ] || { echo "COMPILE FAILED"; exit 1; }
CLASSES=$(cd "$OUT" && find . -name '*Test.class' | sed 's#^\./##; s#\.class$##; s#/#.#g')
java -cp "$OUT:$STD:$TESTCP" org.junit.runner.JUnitCore $CLASSES 2>&1 | grep -v "Picked up"
exit ${PIPESTATUS[0]}
