#!/usr/bin/env bash
set -euo pipefail

PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
BUILD_DIR="$PROJECT_DIR/build"
MAIN_CLASSES="$BUILD_DIR/classes"
TEST_CLASSES="$BUILD_DIR/test-classes"

# Détection automatique de Java 21+ (JAVA_HOME, PATH fonctionnel, ou JVMs macOS)
if [[ -n "${JAVA_HOME:-}" && -x "$JAVA_HOME/bin/javac" ]]; then
  JAVAC="$JAVA_HOME/bin/javac"
  JAVA="$JAVA_HOME/bin/java"
elif command -v javac >/dev/null 2>&1 && javac -version >/dev/null 2>&1; then
  JAVAC="javac"
  JAVA="java"
elif [[ -x "/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home/bin/javac" ]]; then
  JAVAC="/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home/bin/javac"
  JAVA="/Library/Java/JavaVirtualMachines/temurin-21.jdk/Contents/Home/bin/java"
elif [[ -x "/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/javac" ]]; then
  JAVAC="/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/javac"
  JAVA="/Library/Java/JavaVirtualMachines/temurin-25.jdk/Contents/Home/bin/java"
else
  echo "Erreur : JDK 21+ introuvable. Installez OpenJDK 21 ou définissez JAVA_HOME." >&2
  exit 1
fi

compile_main() {
  mkdir -p "$MAIN_CLASSES"
  find "$PROJECT_DIR/src/main/java" -name "*.java" | sed 's/^/"/;s/$/"/' > "$BUILD_DIR/main-sources.txt"
  "$JAVAC" --release 21 -encoding UTF-8 -d "$MAIN_CLASSES" @"$BUILD_DIR/main-sources.txt"
  if [[ -d "$PROJECT_DIR/src/main/resources" ]]; then
    cp -R "$PROJECT_DIR/src/main/resources/." "$MAIN_CLASSES/"
  fi
}

compile_tests() {
  compile_main
  mkdir -p "$TEST_CLASSES"
  find "$PROJECT_DIR/src/test/java" -name "*.java" | sed 's/^/"/;s/$/"/' > "$BUILD_DIR/test-sources.txt"
  "$JAVAC" --release 21 -encoding UTF-8 -cp "$MAIN_CLASSES" -d "$TEST_CLASSES" @"$BUILD_DIR/test-sources.txt"
}

CMD="${1:-run}"
shift || true

case "$CMD" in
  build)
    echo "Compilation de Survie en ligne..."
    compile_main
    echo "Compilation réussie -> $MAIN_CLASSES"
    ;;
  test)
    compile_tests
    "$JAVA" -cp "$MAIN_CLASSES:$TEST_CLASSES" fr.survieenligne.SurvieServerTestSuite
    ;;
  run)
    compile_main
    exec "$JAVA" -cp "$MAIN_CLASSES" fr.survieenligne.Main "$@"
    ;;
  benchmark)
    compile_main
    "$JAVA" -cp "$MAIN_CLASSES" fr.survieenligne.Main benchmark "$@"
    ;;
  clean)
    rm -rf "$BUILD_DIR"
    echo "Dossier build/ nettoyé."
    ;;
  *)
    echo "Usage : ./survie.sh {build|test|run|benchmark [nb_bots] [secondes]|clean}"
    exit 1
    ;;
esac
