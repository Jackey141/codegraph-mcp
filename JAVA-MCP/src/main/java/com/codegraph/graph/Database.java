package com.codegraph.graph;

import com.codegraph.model.EdgeTier;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.nio.file.Files;
import java.nio.file.Path;

/** 本地 SQLite 图谱库连接。零成本、免部署，单文件即整个图谱。 */
public final class Database implements AutoCloseable {

    private final Connection connection;
    private final Path path;

    private Database(Connection connection, Path path) {
        this.connection = connection;
        this.path = path;
    }

    public static Database open(Path path) {
        Path abs = path.toAbsolutePath().normalize();
        try {
            if (abs.getParent() != null) {
                Files.createDirectories(abs.getParent());
            }
            Connection conn = DriverManager.getConnection("jdbc:sqlite:" + abs);
            try (Statement st = conn.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("PRAGMA synchronous=NORMAL");
                st.execute("PRAGMA busy_timeout=5000");
            }
            for (String ddl : Schema.TABLES) {
                try (Statement st = conn.createStatement()) {
                    st.execute(ddl);
                }
            }
            migrate(conn);
            for (String ddl : Schema.INDEXES) {
                try (Statement st = conn.createStatement()) {
                    st.execute(ddl);
                }
            }
            return new Database(conn, abs);
        } catch (SQLException | java.io.IOException e) {
            throw new IllegalStateException("无法打开图谱库: " + abs + " (" + e.getMessage() + ")", e);
        }
    }

    /**
     * Schema v1 → v2 自动迁移（幂等）：
     * 1) 补齐 v2 新增列（edges.tier/resolver、files.mtime/parse_ok）；
     * 2) 对旧库中 resolver 为空的边，按 kind/confidence 回填 tier 与 resolver，避免旧边永远停留在默认值；
     * 3) 把 meta.schema_version 更新为当前版本。
     */
    private static void migrate(Connection conn) throws SQLException {
        boolean altered = false;
        for (String[] col : Schema.MIGRATION_COLUMNS) {
            if (!hasColumn(conn, col[0], col[1])) {
                try (Statement st = conn.createStatement()) {
                    st.execute("ALTER TABLE " + col[0] + " ADD COLUMN " + col[1] + " " + col[2]);
                }
                altered = true;
            }
        }
        // 旧边（resolver=''）回填：迁移前没有任何 resolver 信息，只能按既有 confidence 推断一个诚实的初始层级；
        // resolver 记为 java-ast（它们确实是 JavaParser 快速层产出的）。重新 index 后用新规则重算。
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("UPDATE edges SET resolver = '" + com.codegraph.model.Edge.RESOLVER_JAVA_AST + "', tier = CASE"
                    + " WHEN kind IN ('EXTENDS','IMPLEMENTS') THEN '" + EdgeTier.EXACT.name() + "'"
                    + " WHEN kind = 'REFERENCES_TYPE' THEN '" + EdgeTier.INFERRED.name() + "'"
                    + " WHEN confidence >= 0.6 THEN '" + EdgeTier.INFERRED.name() + "'"
                    + " WHEN confidence <= 0.3 THEN '" + EdgeTier.NAME_ONLY.name() + "'"
                    + " ELSE '" + EdgeTier.HEURISTIC.name() + "' END"
                    + " WHERE resolver = ''");
        }
        try (Statement st = conn.createStatement()) {
            st.executeUpdate("INSERT INTO meta(key, value) VALUES('schema_version', '" + Schema.SCHEMA_VERSION + "') "
                    + "ON CONFLICT(key) DO UPDATE SET value=excluded.value");
        }
        // v5：旧库首次打开时把 symbols 回填进 symbols_fts（之后每次 index 结束时也会刷新）
        try (Statement st = conn.createStatement()) {
            long fts = 0;
            long syms = 0;
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM symbols_fts")) {
                if (rs.next()) {
                    fts = rs.getLong(1);
                }
            }
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM symbols")) {
                if (rs.next()) {
                    syms = rs.getLong(1);
                }
            }
            if (fts == 0 && syms > 0) {
                st.executeUpdate("INSERT INTO symbols_fts(symbol_key, name, qualified_name, signature, javadoc) "
                        + "SELECT symbol_key, name, qualified_name, COALESCE(signature, ''), COALESCE(javadoc, '') FROM symbols");
            }
        }
        if (altered) {
            // 迁移只做列补齐，具体数据在下一次 index（或旧边回填）后完整
        }
    }

    private static boolean hasColumn(Connection conn, String table, String column) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA table_info(" + table + ")")) {
            while (rs.next()) {
                if (column.equalsIgnoreCase(rs.getString("name"))) {
                    return true;
                }
            }
        }
        return false;
    }

    public Connection connection() {
        return connection;
    }

    public Path path() {
        return path;
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException ignored) {
            // 关闭失败无需中断调用方
        }
    }
}
