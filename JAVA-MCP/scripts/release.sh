#!/usr/bin/env bash
# ==========================================================================
#  CodeGraph 发布打包脚本（Git Bash / WSL / Linux）
#
#  生成 dist/codegraph-mcp-<version>.zip（默认版本取 `codegraph-mcp version`）：
#    LICENSE / NOTICE / README.md / CHANGELOG.md
#    Start/start.cmd / Start/start.sh / Start/使用教程.md
#    JAVA-MCP/target/codegraph-mcp.jar / mcp.example.json / README.md
#    rules/codegraph-rules.md
#    ci/codegraph.yml（GitHub Actions 门禁模板）
#    web/index.html（产品展示页）
#
#  用法：
#    bash scripts/release.sh            # 用当前 target/codegraph-mcp.jar 打包
#    bash scripts/release.sh 0.8.42     # 指定版本号
#
#  说明：不跑测试、不重新构建（缺 jar 时会自动跳过测试构建一次）；发布前请先
#  `bash scripts/build.sh package` 跑全量测试并产出最新 jar。
# ==========================================================================
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"     # JAVA-MCP
ROOT="$(cd "$HERE/.." && pwd)"
JAR="$HERE/target/codegraph-mcp.jar"

JDK="${CODEGRAPH_JAVA_HOME:-$ROOT/临时产物/tools/jdk-21.0.13.1+2}"
if [ -x "$JDK/bin/java" ]; then
  JAVA_BIN="$JDK/bin/java"
else
  JAVA_BIN="$(command -v java || true)"
fi
if [ -z "$JAVA_BIN" ] || [ ! -x "$JAVA_BIN" ]; then
  echo "[release] ERROR: 找不到 Java 21+（设置 CODEGRAPH_JAVA_HOME 或安装 JDK）" >&2
  exit 1
fi

if [ ! -f "$JAR" ]; then
  echo "[release] 未找到 $JAR，先构建（跳过测试）..." >&2
  "$HERE/scripts/build.sh" -q package -DskipTests >&2
fi

JAR_TOOL="$(dirname "$JAVA_BIN")/jar"
if [ ! -x "$JAR_TOOL" ]; then
  JAR_TOOL="$(command -v jar || true)"
fi
if [ -z "$JAR_TOOL" ]; then
  echo "[release] ERROR: 找不到 jar 工具（随 JDK 提供）" >&2
  exit 1
fi

if [ $# -ge 1 ] && [ -n "${1:-}" ]; then
  VERSION="$1"
else
  VERSION="$("$JAVA_BIN" -jar "$JAR" version | awk '{print $2}')"
fi
if [ -z "$VERSION" ]; then
  echo "[release] ERROR: 无法确定版本号" >&2
  exit 1
fi

NAME="codegraph-mcp-$VERSION"
STAGE="$(mktemp -d)"
trap 'rm -rf "$STAGE"' EXIT
PKG="$STAGE/$NAME"

copy() {
  local src="$1" dst="$2"
  if [ ! -f "$src" ]; then
    echo "[release] ERROR: 缺少文件 $src" >&2
    exit 1
  fi
  mkdir -p "$(dirname "$dst")"
  cp "$src" "$dst"
}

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

chmod +x "$PKG/Start/start.sh" 2>/dev/null || true

mkdir -p "$ROOT/dist"
ZIP="$ROOT/dist/$NAME.zip"
rm -f "$ZIP"
"$JAR_TOOL" cfM "$ZIP" -C "$STAGE" "$NAME"

echo "[release] 已生成 $ZIP ($(wc -c < "$ZIP" | tr -d ' ') 字节)"
echo "[release] 包内文件："
"$JAR_TOOL" tf "$ZIP" | sed 's/^/  /'
if command -v sha256sum >/dev/null 2>&1; then
  (cd "$ROOT/dist" && sha256sum "$NAME.zip" > "$NAME.zip.sha256")
  echo "[release] SHA-256 已写入 $ZIP.sha256（纯文件名，可在任意目录 sha256sum -c）"
elif command -v shasum >/dev/null 2>&1; then
  (cd "$ROOT/dist" && shasum -a 256 "$NAME.zip" > "$NAME.zip.sha256")
  echo "[release] SHA-256 已写入 $ZIP.sha256（纯文件名）"
fi
# v0.8.41 起随发布自动清理 dist/ 历史版本发布包（只保留当版；幂等）。
# 清理脚本位于工作区 Start/clean_dist.sh（私有，不随仓库分发）；仓库用户无该文件时静默跳过。
if [ -f "$ROOT/Start/clean_dist.sh" ]; then
  bash "$ROOT/Start/clean_dist.sh" "$VERSION"
fi

