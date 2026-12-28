package com.codegraph.graph;

/**
 * SQLite 表结构（Schema v4）。所有语句幂等。
 *
 * <p>打开顺序（见 {@link Database#open(java.nio.file.Path)}）：
 * 先执行 {@link #TABLES}，再对旧库做列补齐迁移（{@code ensureColumn} + 回填 tier/resolver），
 * 最后执行 {@link #INDEXES}（因为新索引依赖迁移后才存在的列）。
 *
 * <p>v3 增补：symbols.complexity / symbols.origin（P1-3/P1-4）、annotations 表（框架注解语义）、
 * modules / module_deps 表（Maven/Gradle 构建模型）。
 * <p>v4 增补：coverage_methods 表（P2 JaCoCo 方法级覆盖，按符号 key + 测试标签存储；聚合行 test_label=''）。
 * <p>v5 增补（v0.6.0）：symbols_fts（FTS5 符号检索，含 javadoc）、documents + documents_fts（Javadoc / Markdown / ADR 文档节点）、
 * external_types（classpath 外的父类型/父接口，供外部继承链与框架识别）。
 */
public final class Schema {

    private Schema() {
    }

    /** 建表语句（新库直接得到 v3 列；旧库因表已存在而跳过，靠 Database 的 ALTER 补齐）。 */
    public static final String[] TABLES = {
            """
            CREATE TABLE IF NOT EXISTS meta (
              key   TEXT PRIMARY KEY,
              value TEXT NOT NULL
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS files (
              id           INTEGER PRIMARY KEY AUTOINCREMENT,
              path         TEXT NOT NULL UNIQUE,
              package_name TEXT,
              content_hash TEXT NOT NULL,
              size_bytes   INTEGER NOT NULL DEFAULT 0,
              line_count   INTEGER NOT NULL DEFAULT 0,
              is_test      INTEGER NOT NULL DEFAULT 0,
              indexed_at   INTEGER NOT NULL DEFAULT 0,
              mtime        INTEGER NOT NULL DEFAULT 0,
              parse_ok     INTEGER NOT NULL DEFAULT 1
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS symbols (
              id             INTEGER PRIMARY KEY AUTOINCREMENT,
              symbol_key     TEXT NOT NULL UNIQUE,
              kind           TEXT NOT NULL,
              name           TEXT NOT NULL,
              qualified_name TEXT NOT NULL,
              parent_key     TEXT,
              file_path      TEXT NOT NULL,
              start_line     INTEGER NOT NULL,
              end_line       INTEGER NOT NULL,
              signature      TEXT,
              return_type    TEXT,
              is_test        INTEGER NOT NULL DEFAULT 0,
              modifiers      TEXT,
              javadoc        TEXT,
              complexity     INTEGER NOT NULL DEFAULT 0,
              origin         TEXT
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS edges (
              id         INTEGER PRIMARY KEY AUTOINCREMENT,
              src_key    TEXT NOT NULL,
              dst_key    TEXT NOT NULL,
              kind       TEXT NOT NULL,
              line       INTEGER NOT NULL DEFAULT 0,
              confidence REAL NOT NULL DEFAULT 1.0,
              file_path  TEXT NOT NULL DEFAULT '',
              tier       TEXT NOT NULL DEFAULT 'HEURISTIC',
              resolver   TEXT NOT NULL DEFAULT ''
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS unresolved_refs (
              id            INTEGER PRIMARY KEY AUTOINCREMENT,
              file_path     TEXT NOT NULL,
              line          INTEGER NOT NULL,
              src_key       TEXT NOT NULL,
              callee_name   TEXT NOT NULL,
              receiver_hint TEXT,
              reason        TEXT NOT NULL,
              UNIQUE(file_path, line, src_key, callee_name, reason)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS annotations (
              id          INTEGER PRIMARY KEY AUTOINCREMENT,
              symbol_key  TEXT NOT NULL,
              file_path   TEXT NOT NULL,
              name        TEXT NOT NULL,
              arguments   TEXT,
              line        INTEGER NOT NULL DEFAULT 0,
              UNIQUE(symbol_key, name, line)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS modules (
              id         TEXT PRIMARY KEY,
              kind       TEXT NOT NULL,
              name       TEXT NOT NULL,
              path       TEXT NOT NULL,
              group_id   TEXT,
              version    TEXT,
              packaging  TEXT
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS module_deps (
              from_id TEXT NOT NULL,
              to_id   TEXT NOT NULL,
              scope   TEXT,
              UNIQUE(from_id, to_id, scope)
            )
            """,
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS symbols_fts USING fts5(
              symbol_key UNINDEXED,
              name,
              qualified_name,
              signature,
              javadoc,
              tokenize='unicode61'
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS documents (
              doc_key    TEXT PRIMARY KEY,
              kind       TEXT NOT NULL,
              title      TEXT,
              file_path  TEXT,
              line       INTEGER NOT NULL DEFAULT 0,
              symbol_key TEXT,
              content    TEXT
            )
            """,
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS documents_fts USING fts5(
              doc_key UNINDEXED,
              title,
              content,
              tokenize='unicode61'
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS external_types (
              child_key  TEXT NOT NULL,
              parent_fqn TEXT NOT NULL,
              edge_kind  TEXT NOT NULL,
              file_path  TEXT,
              line       INTEGER NOT NULL DEFAULT 0,
              UNIQUE(child_key, parent_fqn, edge_kind)
            )
            """,
            """
            CREATE TABLE IF NOT EXISTS coverage_methods (
              symbol_key     TEXT NOT NULL,
              class_name     TEXT NOT NULL,
              method_name    TEXT NOT NULL,
              descriptor     TEXT,
              line           INTEGER NOT NULL DEFAULT 0,
              line_covered   INTEGER NOT NULL DEFAULT 0,
              line_missed    INTEGER NOT NULL DEFAULT 0,
              instr_covered  INTEGER NOT NULL DEFAULT 0,
              instr_missed   INTEGER NOT NULL DEFAULT 0,
              branch_covered INTEGER NOT NULL DEFAULT 0,
              branch_missed  INTEGER NOT NULL DEFAULT 0,
              method_covered INTEGER NOT NULL DEFAULT 0,
              test_label     TEXT NOT NULL DEFAULT '',
              matched_by     TEXT,
              UNIQUE(symbol_key, test_label)
            )
            """
    };

    /** 索引语句（需在列迁移之后执行）。 */
    public static final String[] INDEXES = {
            "CREATE UNIQUE INDEX IF NOT EXISTS ux_edges ON edges(src_key, dst_key, kind, line)",
            "CREATE INDEX IF NOT EXISTS ix_edges_dst ON edges(dst_key, kind)",
            "CREATE INDEX IF NOT EXISTS ix_edges_src ON edges(src_key, kind)",
            "CREATE INDEX IF NOT EXISTS ix_edges_tier ON edges(tier)",
            "CREATE INDEX IF NOT EXISTS ix_symbols_name ON symbols(name)",
            "CREATE INDEX IF NOT EXISTS ix_symbols_qualified ON symbols(qualified_name)",
            "CREATE INDEX IF NOT EXISTS ix_symbols_file ON symbols(file_path)",
            "CREATE INDEX IF NOT EXISTS ix_symbols_parent ON symbols(parent_key)",
            "CREATE INDEX IF NOT EXISTS ix_files_hash ON files(content_hash)",
            "CREATE INDEX IF NOT EXISTS ix_unresolved_src ON unresolved_refs(src_key)",
            "CREATE INDEX IF NOT EXISTS ix_unresolved_file ON unresolved_refs(file_path)",
            "CREATE INDEX IF NOT EXISTS ix_annotations_symbol ON annotations(symbol_key)",
            "CREATE INDEX IF NOT EXISTS ix_annotations_name ON annotations(name)",
            "CREATE INDEX IF NOT EXISTS ix_annotations_file ON annotations(file_path)",
            "CREATE INDEX IF NOT EXISTS ix_coverage_label ON coverage_methods(test_label)"
    };

    /** 旧库缺少的列：table → {column, 列定义}。 */
    public static final String[][] MIGRATION_COLUMNS = {
            {"edges", "tier", "TEXT NOT NULL DEFAULT 'HEURISTIC'"},
            {"edges", "resolver", "TEXT NOT NULL DEFAULT ''"},
            {"files", "mtime", "INTEGER NOT NULL DEFAULT 0"},
            {"files", "parse_ok", "INTEGER NOT NULL DEFAULT 1"},
            {"symbols", "complexity", "INTEGER NOT NULL DEFAULT 0"},
            {"symbols", "origin", "TEXT"}
    };

    public static final String SCHEMA_VERSION = "5";
}
