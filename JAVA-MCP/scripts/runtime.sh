#!/usr/bin/env bash
# ==========================================================================
#  CodeGraph 精简运行时打包脚本（M-6，v0.7.0；Git Bash / WSL / Linux）
#
#  用 JDK 自带 jlink 生成内置 JRE（约 50 MB），并产出：
#    dist/codegraph-mcp-<version>-jre.zip + .sha256
#  包内结构：
#    runtime/                         jlink 精简运行时（bin/java + lib + conf + legal）
#    JAVA-MCP/target/codegraph-mcp.jar
#    Start/start.cmd | start.sh | 使用教程.md   （自动优先使用包内 runtime/）
#    LICENSE / NOTICE / README.md / CHANGELOG.md
#    rules/codegraph-rules.md / ci/codegraph.yml / web/index.html
#
#  用法：
#    bash scripts/runtime.sh                # 使用 target/codegraph-mcp.jar 打包
#    bash scripts/runtime.sh 0.7.0          # 指定版本号
#    CODEGRAPH_JLINK_MODULES=java.base,...  # 覆盖默认模块集合
#
#  许可提示：jlink 运行时来自 OpenJDK（GPLv2 + Classpath Exception），可以随产品再分发；
#  包内保留 runtime/legal/ 下的第三方许可与 NOTICE/ASSEMBLY_EXCEPTION 等声明，请勿删除。
# ==========================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"     # JAVA-MCP
ROOT="$(cd "$HERE/.." && pwd)"
JAR="$HERE/target/codegraph-mcp.jar"

JDK="${CODEGRAPH_JAVA_HOME:-$ROOT/临时产物/tools/jdk-21.0.13.1+2}"
if [ -x "$JDK/bin/jlink" ]; then
  JLINK="$JDK/bin/jlink"
  JAVA_BIN="$JDK/bin/java"
else
  JLINK="$(command -v jlink || true)"
  JAVA_BIN="$(command -v java || true)"
fi
if [ -z "$JLINK" ] || [ -z "$JAVA_BIN" ]; then
  echo "[runtime] ERROR: 找不到 jlink / java（设置 CODEGRAPH_JAVA_HOME 指向 JDK 21+）" >&2
  exit 1
fi
JAR_TOOL="$(dirname "$JAVA_BIN")/jar"
if [ ! -x "$JAR_TOOL" ]; then
  JAR_TOOL="$(command -v jar || true)"
fi
if [ -z "$JAR_TOOL" ]; then
  echo "[runtime] ERROR: 找不到 jar 工具" >&2
  exit 1
fi

if [ ! -f "$JAR" ]; then
  echo "[runtime] 未找到 $JAR，先构建（跳过测试）..." >&2
  "$HERE/scripts/build.sh" -q package -DskipTests >&2
fi

if [ $# -ge 1 ] && [ -n "${1:-}" ]; then
  VERSION="$1"
else
  VERSION="$("$JAVA_BIN" -jar "$JAR" version | awk '{print $2}')"
fi
if [ -z "$VERSION" ]; then
  echo "[runtime] ERROR: 无法确定版本号" >&2
  exit 1
fi

# 模块集合：jdeps --print-module-deps 的结果 + 运行期常用补充（logging/xml/naming/crypto/zipfs）
MODULES="${CODEGRAPH_JLINK_MODULES:-java.base,java.compiler,java.desktop,java.instrument,java.logging,java.management,java.naming,java.net.http,java.security.jgss,java.sql,java.xml,jdk.attach,jdk.crypto.ec,jdk.httpserver,jdk.jdi,jdk.unsupported,jdk.zipfs}"

RT="$HERE/target/runtime"
echo "[runtime] jlink 生成运行时（$MODULES）..."
rm -rf "$RT"
"$JLINK" --add-modules "$MODULES" --strip-debug --no-header-files --no-man-pages \
  --compress=zip-6 --output "$RT"

NAME="codegraph-mcp-$VERSION-jre"
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
PKG="$STAGE/$NAME"

copy() {
  local src="$1" dst="$2"
  if [ ! -f "$src" ]; then
    echo "[runtime] ERROR: 缺少文件 $src" >&2
    exit 1
  fi
  mkdir -p "$(dirname "$dst")"
  cp "$src" "$dst"
}

echo "[runtime] 组装 $NAME ..."
mkdir -p "$PKG"
cp -r "$RT" "$PKG/runtime"
rm -rf "$PKG/runtime/lib/src.zip" 2>/dev/null || true
copy "$ROOT/LICENSE" "$PKG/LICENSE"
copy "$ROOT/NOTICE" "$PKG/NOTICE"
copy "$ROOT/README.md" "$PKG/README.md"
copy "$ROOT/CHANGELOG.md" "$PKG/CHANGELOG.md"
copy "$ROOT/Start/start.cmd" "$PKG/Start/start.cmd"
copy "$ROOT/Start/start.sh" "$PKG/Start/start.sh"
copy "$ROOT/Start/使用教程.md" "$PKG/Start/使用教程.md"
copy "$JAR" "$PKG/JAVA-MCP/target/codegraph-mcp.jar"
copy "$HERE/mcp.example.json" "$PKG/JAVA-MCP/mcp.example.json"
copy "$HERE/README.md" "$PKG/JAVA-MCP/README.md"
copy "$HERE/src/main/resources/rules/codegraph-rules.md" "$PKG/rules/codegraph-rules.md"
copy "$HERE/src/main/resources/ci/codegraph.yml" "$PKG/ci/codegraph.yml"
copy "$ROOT/web/index.html" "$PKG/web/index.html"
chmod +x "$PKG/Start/start.sh" "$PKG/runtime/bin/"* 2>/dev/null || true

echo "[runtime] 启动验证（包内运行时）..."
RUN_JAVA="$PKG/runtime/bin/java"
[ -x "$RUN_JAVA" ] || RUN_JAVA="$PKG/runtime/bin/java.exe"
T0=$(date +%s%N 2>/dev/null || echo 0)
VER_OUT="$("$RUN_JAVA" -jar "$PKG/JAVA-MCP/target/codegraph-mcp.jar" version)"
T1=$(date +%s%N 2>/dev/null || echo 0)
if [ "$T0" != "0" ] && [ "$T1" != "0" ]; then
  START_MS=$(( (T1 - T0) / 1000000 ))
else
  START_MS="n/a"
fi
echo "[runtime] 包内运行时输出: $VER_OUT（version 启动耗时 ${START_MS} ms）"

mkdir -p "$ROOT/dist"
ZIP="$ROOT/dist/$NAME.zip"
rm -f "$ZIP"
"$JAR_TOOL" cfM "$ZIP" -C "$STAGE" "$NAME"

RUNTIME_BYTES=$(du -sb "$RT" 2>/dev/null | awk '{print $1}' || echo 0)
ZIP_BYTES=$(wc -c < "$ZIP" | tr -d ' ')
echo "[runtime] 运行时目录大小: ${RUNTIME_BYTES} 字节；发布包: $ZIP（${ZIP_BYTES} 字节）"
if command -v sha256sum >/dev/null 2>&1; then
  (cd "$ROOT/dist" && sha256sum "$NAME.zip" > "$NAME.zip.sha256")
elif command -v shasum >/dev/null 2>&1; then
  (cd "$ROOT/dist" && shasum -a 256 "$NAME.zip" > "$NAME.zip.sha256")
fi
cat > "$ROOT/dist/$NAME.metrics.txt" <<EOF
version=$VERSION
runtimeDirBytes=$RUNTIME_BYTES
zipBytes=$ZIP_BYTES
startupMs=$START_MS
versionOutput=$VER_OUT
modules=$MODULES
generatedAt=$(date '+%Y-%m-%d %H:%M:%S')
EOF
echo "[runtime] 完成。指标已写入 $ROOT/dist/$NAME.metrics.txt"
# v0.8.41 起随发布自动清理 dist/ 历史版本发布包（只保留当版；幂等）。
# 清理脚本位于工作区 Start/clean_dist.sh（私有，不随仓库分发）；仓库用户无该文件时静默跳过。
if [ -f "$ROOT/Start/clean_dist.sh" ]; then
  bash "$ROOT/Start/clean_dist.sh" "$VERSION"
fi

