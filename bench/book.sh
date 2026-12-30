#!/bin/bash
set -eu
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src=application/skills/ophelia/native/OpheliaBook.kt
if command -v kotlinc >/dev/null; then
  kotlinc "$src" "${src%/*}/OpheliaThread.kt" "${src%/*}/OpheliaShelf.kt" "${src%/*}/OpheliaCover.kt" bench/OpheliaBookTest.kt -include-runtime -d "$out/book.jar"
  java -jar "$out/book.jar"
else
  java="${JAVA_HOME:-/Applications/Android Studio.app/Contents/jbr/Contents/Home}/bin/java"
  cache="${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1"
  cp=""
  for jar in kotlin-compiler-embeddable-2.2.21 kotlin-stdlib-2.2.21 kotlin-script-runtime-2.2.21 kotlin-reflect-2.2.0 kotlinx-coroutines-core-jvm-1.10.2 annotations-23.0.0; do
    item=$(find "$cache"/org.jetbrains* -name "$jar.jar" -print -quit)
    test -n "$item" || { echo "Install kotlinc or cache $jar" >&2; exit 1; }
    cp="$item:${cp}"
  done
  "$java" -cp "$cp" org.jetbrains.kotlin.cli.jvm.K2JVMCompiler -no-stdlib -no-reflect -classpath "$cp" -d "$out" "$src" "${src%/*}/OpheliaThread.kt" "${src%/*}/OpheliaShelf.kt" "${src%/*}/OpheliaCover.kt" bench/OpheliaBookTest.kt
  "$java" -cp "$out:$cp" app.vivy.android.OpheliaBookTestKt
fi
