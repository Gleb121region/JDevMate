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

JDEV_HOME="${1:-${JDEV_HOME:-}}"
if [[ -z "$JDEV_HOME" ]]; then
  for candidate in "${ORACLE_HOME:+$ORACLE_HOME/jdeveloper}" "$PROJECT_DIR/.." "$PROJECT_DIR/../.."; do
    [[ -n "$candidate" ]] || continue
    if [[ -f "$candidate/ide/extensions/oracle.ide.jar" ]]; then
      JDEV_HOME="$candidate"
      break
    fi
  done
fi
if [[ -z "$JDEV_HOME" || ! -f "$JDEV_HOME/ide/extensions/oracle.ide.jar" ]]; then
  message "Укажите JDEV_HOME — каталог jdeveloper внутри Oracle Home." \
          "Set JDEV_HOME to the jdeveloper directory inside Oracle Home." >&2
  exit 2
fi
JDEV_HOME="$(cd "$JDEV_HOME" && pwd -P)"
SOURCE_JAR="${JDEVMATE_OUTPUT_DIR:-$PROJECT_DIR/dist}/JDevMate.jdev.jar"
DROPINS_DIR="$JDEV_HOME/dropins"
TARGET_JAR="$DROPINS_DIR/JDevMate.jdev.jar"
LEGACY_JAR="$DROPINS_DIR/llm-agent.jdev.jar"
if [[ ! -f "$SOURCE_JAR" || ! -s "$SOURCE_JAR" ]]; then
  message "Нет готового JAR $SOURCE_JAR. Выполните ./build.sh." \
          "Missing or empty $SOURCE_JAR. Run ./build.sh first." >&2
  exit 2
fi

for existing in "$JDEV_HOME/codecheck/jdev/"{llm-agent,JDevMate}.jdev.jar; do
  if [[ -f "$existing" ]]; then
    message "Перенесите предыдущую копию $existing из каталога расширений и повторите установку." \
            "Move the existing copy $existing outside the extension directories and retry." >&2
    exit 2
  fi
done

mkdir -p "$DROPINS_DIR"
if [[ -d "$TARGET_JAR" || "$SOURCE_JAR" -ef "$TARGET_JAR" ]]; then
  message "Выберите отдельный каталог сборки в JDEVMATE_OUTPUT_DIR." \
          "Set JDEVMATE_OUTPUT_DIR to a separate build output directory." >&2
  exit 2
fi

TEMP_JAR="$(mktemp "$DROPINS_DIR/.JDevMate.XXXXXXXX")"
trap 'rm -f "$TEMP_JAR"' EXIT
cp "$SOURCE_JAR" "$TEMP_JAR"
chmod 644 "$TEMP_JAR"
STAMP="$(date +%Y%m%d-%H%M%S)-$$"
if [[ -f "$TARGET_JAR" ]]; then
  cp -p "$TARGET_JAR" "$TARGET_JAR.bak-$STAMP"
  message "Резервная копия — $TARGET_JAR.bak-$STAMP" "Backup — $TARGET_JAR.bak-$STAMP"
fi
if [[ -f "$LEGACY_JAR" ]]; then
  mv "$LEGACY_JAR" "$LEGACY_JAR.bak-$STAMP"
  message "Резервная копия — $LEGACY_JAR.bak-$STAMP" "Backup — $LEGACY_JAR.bak-$STAMP"
fi
if ! mv -f "$TEMP_JAR" "$TARGET_JAR"; then
  if [[ -f "$LEGACY_JAR.bak-$STAMP" ]]; then
    mv "$LEGACY_JAR.bak-$STAMP" "$LEGACY_JAR"
  fi
  exit 1
fi
message "JDevMate установлен в $TARGET_JAR. Перезапустите JDeveloper." \
        "Installed JDevMate in $TARGET_JAR. Restart JDeveloper."
