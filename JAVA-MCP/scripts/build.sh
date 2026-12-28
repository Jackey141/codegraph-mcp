#!/usr/bin/env bash
# Maven 包装脚本：优先使用 临时产物/tools 下的便携 JDK 21 + Maven，否则退回系统工具
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
ROOT="$(cd "$HERE/.." && pwd)"

JDK="${CODEGRAPH_JAVA_HOME:-$ROOT/临时产物/tools/jdk-21.0.13.1+2}"
MVN="$ROOT/临时产物/tools/apache-maven-3.9.16/bin/mvn"
SETTINGS="$ROOT/临时产物/tools/settings.xml"

if [ -x "$JDK/bin/java" ]; then
  export JAVA_HOME="$JDK"
fi
if [ ! -x "$MVN" ]; then
  MVN="mvn"
fi
if [ -f "$SETTINGS" ]; then
  exec "$MVN" -B -s "$SETTINGS" -f "$HERE/pom.xml" "$@"
else
  exec "$MVN" -B -f "$HERE/pom.xml" "$@"
fi
