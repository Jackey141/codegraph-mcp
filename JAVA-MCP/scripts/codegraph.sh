#!/usr/bin/env bash
# CodeGraph CLI 启动脚本（Git Bash / WSL 可用）
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"
JAR="$HERE/target/codegraph-mcp.jar"

JDK="${CODEGRAPH_JAVA_HOME:-$ROOT/临时产物/tools/jdk-21.0.13.1+2}"
if [ -x "$JDK/bin/java" ]; then
  JAVA_BIN="$JDK/bin/java"
else
  JAVA_BIN="java"
fi

if [ ! -f "$JAR" ]; then
  echo "[codegraph] 未找到 $JAR，请先执行 scripts/build.sh" >&2
  exit 1
fi
exec "$JAVA_BIN" -jar "$JAR" "$@"
