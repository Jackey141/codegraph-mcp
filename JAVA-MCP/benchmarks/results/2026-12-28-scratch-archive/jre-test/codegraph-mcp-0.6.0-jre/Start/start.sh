#!/usr/bin/env bash
# ==========================================================================
#  CodeGraph 工作区启动脚本（Git Bash / WSL / Linux）
#
#    Start/start.sh                 需要时构建、需要时建索引，然后启动 MCP stdio server
#    Start/start.sh <repo>          同上，但针对指定 Java 仓库
#    Start/start.sh index [repo]    建立 / 增量同步图谱索引（默认 fixtures/shop）
#    Start/start.sh mcp [args...]   只启动 MCP server（参数透传给 codegraph mcp）
#    Start/start.sh cli <args...>   直接运行 CLI：explore / callers / impact / affected-tests / change / sync / status / install / doctor / stats
#    Start/start.sh install [args]  在仓库内写入 MCP 客户端配置（默认 <repo>/.mcp.json，不触碰全局个人目录；--write-rules 写入 AGENTS.md）
#    Start/start.sh doctor [args]   只读自检：JDK、图谱库、覆盖率、新鲜度、客户端配置与规则
#    Start/start.sh sync|status|change|stats [args]  对应 CodeGraph CLI 子命令的快捷方式
#    Start/start.sh build [args...] 运行 Maven（默认 package -DskipTests）
#    Start/start.sh env             打印解析后的路径
#
#  环境变量：
#    CODEGRAPH_JAVA_HOME   JDK 21+ 路径（默认优先用包内 runtime/，其次 <root>/临时产物/tools 下的便携 JDK）
#    CODEGRAPH_REPO        无参启动与 index 的默认仓库
#    CODEGRAPH_DB          覆盖无参 / <repo> 启动时的图谱库路径
#
#  注意：stdout 只留给 JSON-RPC，脚本自身的日志全部走 stderr。
# ==========================================================================
set -euo pipefail

START_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "$START_DIR/.." && pwd)"
APP_DIR="$ROOT_DIR/JAVA-MCP"
JAR="$APP_DIR/target/codegraph-mcp.jar"
BUILD_SH="$APP_DIR/scripts/build.sh"
DEFAULT_REPO="${CODEGRAPH_REPO:-$APP_DIR/fixtures/shop}"

# ---- 定位 Java 21+ -------------------------------------------------------
JAVA_BIN=""
if [ -n "${CODEGRAPH_JAVA_HOME:-}" ] && [ -x "$CODEGRAPH_JAVA_HOME/bin/java" ]; then
  JAVA_BIN="$CODEGRAPH_JAVA_HOME/bin/java"
fi
if [ -z "$JAVA_BIN" ] && [ -x "$ROOT_DIR/runtime/bin/java" ]; then
  JAVA_BIN="$ROOT_DIR/runtime/bin/java"   # jlink 运行时发布包（codegraph-mcp-*-jre.zip）自带
fi
if [ -z "$JAVA_BIN" ] && [ -x "$ROOT_DIR/runtime/bin/java" ]; then
  JAVA_BIN="$ROOT_DIR/runtime/bin/java"   # jlink 运行时发布包（codegraph-mcp-*-jre.zip）自带
fi
if [ -z "$JAVA_BIN" ]; then
  for candidate in "$ROOT_DIR"/*/tools/jdk-21.0.13.1+2/bin/java; do
    if [ -x "$candidate" ]; then
      JAVA_BIN="$candidate"
      break
    fi
  done
fi
if [ -z "$JAVA_BIN" ] && command -v java >/dev/null 2>&1; then
  JAVA_BIN="$(command -v java)"
fi
if [ -z "$JAVA_BIN" ]; then
  echo "[start] ERROR: 未找到 Java。请安装 JDK 21+ 或设置 CODEGRAPH_JAVA_HOME。" >&2
  exit 1
fi

JAVA_VER="$("$JAVA_BIN" -version 2>&1 | sed -n 's/.*version "\([^"]*\)".*/\1/p' | head -n 1 || true)"
JAVA_MAJOR="${JAVA_VER%%.*}"
if [ "$JAVA_MAJOR" = "1" ]; then
  JAVA_MAJOR="$(printf '%s' "$JAVA_VER" | cut -d. -f2)"
fi
case "$JAVA_MAJOR" in
  ''|*[!0-9]*)
    ;;
  *)
    if [ "$JAVA_MAJOR" -lt 21 ]; then
      echo "[start] ERROR: 需要 Java 21+，但 $JAVA_BIN 是 $JAVA_VER。请设置 CODEGRAPH_JAVA_HOME。" >&2
      exit 1
    fi
    ;;
esac

# ---- 辅助函数 -------------------------------------------------------------
usage() {
  cat <<'EOF'
CodeGraph 工作区启动脚本

用法:
  start.sh                 需要时构建、需要时建索引，然后启动 MCP stdio server
  start.sh <repo>          同上，但针对指定 Java 仓库
  start.sh index [repo]    建立 / 增量同步图谱索引（默认 Java 仓库: fixtures/shop）
  start.sh mcp [args...]   只启动 MCP server（参数透传给 codegraph mcp）
  start.sh cli <args...>   运行 CLI: explore / callers / impact / affected-tests / change / sync / status / install / doctor / stats
  start.sh install [args]  在仓库内写入 MCP 客户端配置（默认 .mcp.json；--write-rules 写入 AGENTS.md 规则段）
  start.sh doctor [args]   只读自检（JDK、图谱库、覆盖率、新鲜度、客户端配置、规则）
  start.sh sync|status|change [args]  对应 CLI 子命令快捷方式
  start.sh build [args...] 运行 Maven（默认 package -DskipTests）
  start.sh env             打印解析后的路径

示例:
  Start/start.sh index ~/work/my-java-repo
  Start/start.sh cli explore "place order" --db ~/work/my-java-repo/.codegraph/graph.db
  Start/start.sh cli impact "OrderService" --depth 3
  Start/start.sh ~/work/my-java-repo

环境变量:
  CODEGRAPH_JAVA_HOME   JDK 21+ 路径
  CODEGRAPH_REPO        无参启动与 index 的默认仓库
  CODEGRAPH_DB          覆盖无参 / <repo> 启动时的图谱库路径

MCP 客户端接入命令示例:
  Start/start.sh mcp --db <repo>/.codegraph/graph.db
stdout 只输出 JSON-RPC，脚本日志全部走 stderr。
EOF
}

ensure_jar() {
  if [ -f "$JAR" ]; then
    return 0
  fi
  echo "[start] 未找到 $JAR，使用 Maven 构建（首次会下载依赖到 DLC/m2-repository）..." >&2
  if ! "$BUILD_SH" -q package -DskipTests >&2; then
    echo "[start] ERROR: 构建失败。请直接运行 \"$BUILD_SH\" package 查看详细错误。" >&2
    return 1
  fi
  if [ ! -f "$JAR" ]; then
    echo "[start] ERROR: 构建结束但未生成 $JAR。" >&2
    return 1
  fi
  echo "[start] 构建完成: $JAR" >&2
  return 0
}

launch_repo() {
  local repo="$1"
  ensure_jar
  if [ ! -d "$repo" ]; then
    echo "[start] ERROR: 仓库目录不存在: $repo" >&2
    exit 1
  fi
  local db="${CODEGRAPH_DB:-$repo/.codegraph/graph.db}"
  if [ ! -f "$db" ]; then
    echo "[start] 未找到图谱库，开始建立索引: $repo" >&2
    if ! "$JAVA_BIN" -jar "$JAR" index "$repo" --db "$db" >&2; then
      echo "[start] ERROR: 建立索引失败。" >&2
      exit 1
    fi
  fi
  echo "[start] 启动 MCP stdio server (db=$db)，等待 stdin 上的 JSON-RPC，Ctrl+C 停止 ..." >&2
  exec "$JAVA_BIN" -jar "$JAR" mcp --db "$db"
}

# ---- 命令分发 -------------------------------------------------------------
cmd="${1:-}"
case "$cmd" in
  help|-h|--help)
    usage
    exit 0
    ;;

  env)
    echo "ROOT_DIR=$ROOT_DIR"
    echo "APP_DIR=$APP_DIR"
    echo "JAVA_BIN=$JAVA_BIN ($JAVA_VER)"
    echo "JAR=$JAR"
    echo "DEFAULT_REPO=$DEFAULT_REPO"
    echo "GRAPH_DB=${CODEGRAPH_DB:-$DEFAULT_REPO/.codegraph/graph.db}"
    exit 0
    ;;

  build)
    shift
    if [ "$#" -eq 0 ]; then
      set -- -q package -DskipTests
    fi
    exec "$BUILD_SH" "$@"
    ;;

  index)
    shift
    ensure_jar
    repo="${1:-$DEFAULT_REPO}"
    if [ "$#" -gt 0 ]; then
      shift
    fi
    if [ ! -d "$repo" ]; then
      echo "[start] ERROR: 仓库目录不存在: $repo" >&2
      exit 1
    fi
    echo "[start] 索引 $repo ..." >&2
    exec "$JAVA_BIN" -jar "$JAR" index "$repo" "$@"
    ;;

  mcp)
    shift
    ensure_jar
    echo "[start] 启动 MCP stdio server ..." >&2
    exec "$JAVA_BIN" -jar "$JAR" mcp "$@"
    ;;

  cli)
    shift
    ensure_jar
    if [ "$#" -eq 0 ]; then
      usage >&2
      exit 2
    fi
    exec "$JAVA_BIN" -jar "$JAR" "$@"
    ;;

  install|doctor|sync|status|change|stats)
    ensure_jar
    exec "$JAVA_BIN" -jar "$JAR" "$@"
    ;;

  "")
    launch_repo "$DEFAULT_REPO"
    ;;

  *)
    launch_repo "$cmd"
    ;;
esac
