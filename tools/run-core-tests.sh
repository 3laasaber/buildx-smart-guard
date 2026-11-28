#!/usr/bin/env bash
# Compiles and runs the pure-Kotlin core unit tests WITHOUT the Android SDK,
# using the Kotlin compiler + JUnit jars bundled inside a Gradle distribution.
# Used in the sandbox where Google Maven / Maven Central were unreachable.
# Normal developers should run:  ./gradlew testDebugUnitTest
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
GL="${GRADLE_LIB:-/opt/gradle-8.14.3/lib}"
OUT="${OUT_DIR:-/tmp/sg-core-build}"
rm -rf "$OUT"; mkdir -p "$OUT/main" "$OUT/test"
j() { (ls "$GL"/$1 "$GL"/plugins/$1 2>/dev/null || true) | head -1; }
KCP="$(j 'kotlin-compiler-embeddable-*.jar'):$(j 'kotlin-stdlib-[0-9]*.jar'):$(j 'kotlin-script-runtime-*.jar'):$(j 'kotlin-reflect-*.jar'):$(j 'kotlin-daemon-embeddable-*.jar'):$(j 'trove4j-*.jar'):$(j 'annotations-[0-9]*.jar'):$(j 'kotlinx-coroutines-core-jvm-*.jar')"
LIBS="$(j 'kotlin-stdlib-[0-9]*.jar'):$(j 'kotlinx-serialization-core-jvm-*.jar'):$(j 'kotlinx-serialization-json-jvm-*.jar')"
TLIBS="$LIBS:$(j 'junit-4*.jar'):$(j 'hamcrest-core-*.jar')"
kotlinc() { java -Xmx2g -cp "$KCP" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -jvm-target 17 "$@"; }
echo "== compiling core =="
kotlinc -cp "$LIBS" -d "$OUT/main" $(find "$ROOT/app/src/main/java/com/buildxhue/smartguard/core" -name '*.kt')
echo "== compiling tests =="
kotlinc -cp "$TLIBS:$OUT/main" -Xfriend-paths="$OUT/main" -d "$OUT/test" $(find "$ROOT/app/src/test/java" -name '*.kt')
CLASSES=$(cd "$OUT/test" && find . -name '*Test.class' | sed 's#^\./##; s#\.class$##; s#/#.#g' | sort)
echo "== running: $CLASSES =="
java -cp "$TLIBS:$OUT/main:$OUT/test" org.junit.runner.JUnitCore $CLASSES
