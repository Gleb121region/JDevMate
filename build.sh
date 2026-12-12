#!/usr/bin/env bash
set -euo pipefail

unset CDPATH
PROJECT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd -P)"

message() {
  case "${JDEVMATE_LANGUAGE:-${LC_ALL:-${LC_MESSAGES:-${LANG:-}}}}" in
    ru*) printf '%s\n' "$1" ;;
    *) printf '%s\n' "$2" ;;
  esac
}

if [[ -z "${JDEV_HOME:-}" ]]; then
  for candidate in "${ORACLE_HOME:+$ORACLE_HOME/jdeveloper}" "$PROJECT_DIR/.." "$PROJECT_DIR/../.."; do
    [[ -n "$candidate" ]] || continue
    if [[ -f "$candidate/ide/extensions/oracle.ide.jar" ]]; then
      JDEV_HOME="$candidate"
      break
    fi
  done
fi
if [[ -z "${JDEV_HOME:-}" || ! -f "$JDEV_HOME/ide/extensions/oracle.ide.jar" ]]; then
  message "Укажите JDEV_HOME — каталог jdeveloper внутри Oracle Home." \
          "Set JDEV_HOME to the jdeveloper directory inside Oracle Home." >&2
  exit 2
fi
JDEV_HOME="$(cd "$JDEV_HOME" && pwd -P)"
ORACLE_HOME="$(dirname "$JDEV_HOME")"

JDK8_HOME="${JDK8_HOME:-}"
if [[ -z "$JDK8_HOME" ]] && [[ -x /usr/libexec/java_home ]]; then
  JDK8_HOME="$(/usr/libexec/java_home -F -v 1.8 2>/dev/null || true)"
fi
if [[ -z "$JDK8_HOME" && -n "${JAVA_HOME:-}" ]]; then
  JDK8_HOME="$JAVA_HOME"
fi
if [[ -z "$JDK8_HOME" ]] && command -v javac >/dev/null 2>&1; then
  JAVAC_PATH="$(command -v javac)"
  if [[ "$OSTYPE" == linux* ]]; then
    JAVAC_PATH="$(readlink -f "$JAVAC_PATH")"
  fi
  JDK8_HOME="$(cd "$(dirname "$JAVAC_PATH")/.." && pwd -P)"
fi
if [[ -z "$JDK8_HOME" || ! -x "$JDK8_HOME/bin/javac" || ! -x "$JDK8_HOME/bin/jar" ]]; then
  message "Укажите в JDK8_HOME путь к установленному JDK 8." \
          "Set JDK8_HOME to the installation directory of JDK 8." >&2
  exit 2
fi
if ! JAVAC_VERSION="$("$JDK8_HOME/bin/javac" -version 2>&1)" || \
    [[ ! "$JAVAC_VERSION" =~ (^|[[:space:]])javac[[:space:]]1\.8\. ]]; then
  message "Нужен JDK 8. Проверьте JDK8_HOME ($JDK8_HOME). $JAVAC_VERSION" \
          "JDK 8 is required. Check JDK8_HOME ($JDK8_HOME). $JAVAC_VERSION" >&2
  exit 2
fi

CLASSPATH=""
add_jar() {
  local jar_path="$1"
  if [[ ! -f "$jar_path" ]]; then
    message "Не найден обязательный JAR JDeveloper — $jar_path" \
            "Missing required JDeveloper JAR — $jar_path" >&2
    exit 2
  fi
  if [[ -n "$CLASSPATH" ]]; then
    CLASSPATH="$CLASSPATH:$jar_path"
  else
    CLASSPATH="$jar_path"
  fi
}
add_jar "$JDEV_HOME/ide/extensions/oracle.ide.jar"
add_jar "$JDEV_HOME/ide/lib/javatools.jar"
add_jar "$JDEV_HOME/ide/lib/javax-ide.jar"
add_jar "$ORACLE_HOME/oracle_common/modules/oracle.javatools/javatools-nodeps.jar"
add_jar "$JDEV_HOME/modules/oracle.javatools/javatools-exports.jar"
add_jar "$JDEV_HOME/jdev/extensions/oracle.jdeveloper.build.jar"
add_jar "$JDEV_HOME/jdev/extensions/oracle.jdeveloper.java.core.jar"
add_jar "$JDEV_HOME/jdev/extensions/oracle.jdeveloper.common.jar"
add_jar "$JDEV_HOME/jdev/extensions/oracle.ide.library.jar"

OUTPUT_DIR="${JDEVMATE_OUTPUT_DIR:-$PROJECT_DIR/dist}"
OUTPUT_JAR="$OUTPUT_DIR/JDevMate.jdev.jar"
mkdir -p "$PROJECT_DIR/build" "$OUTPUT_DIR"
BUILD_DIR="$(mktemp -d "$PROJECT_DIR/build/classes.XXXXXXXX")"
trap 'rm -rf "$BUILD_DIR"' EXIT

"$JDK8_HOME/bin/javac" -source 8 -target 8 -encoding UTF-8 -Xlint:all \
    -cp "$CLASSPATH" -d "$BUILD_DIR" "$PROJECT_DIR"/src/llmagent/*.java
TEMP_JAR="$(mktemp "$OUTPUT_DIR/.JDevMate.XXXXXXXX")"
trap 'rm -rf "$BUILD_DIR"; rm -f "$TEMP_JAR"' EXIT
"$JDK8_HOME/bin/jar" cfm "$TEMP_JAR" "$PROJECT_DIR/META-INF/MANIFEST.MF" \
  -C "$BUILD_DIR" . -C "$PROJECT_DIR" META-INF/extension.xml
chmod 644 "$TEMP_JAR"
mv -f "$TEMP_JAR" "$OUTPUT_JAR"

message "Сборка готова — $OUTPUT_JAR" "Build complete — $OUTPUT_JAR"
