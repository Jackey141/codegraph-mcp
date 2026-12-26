package com.codegraph.graph;

import com.codegraph.model.AnnotationRecord;
import com.codegraph.model.BuildModule;
import com.codegraph.model.CoverageRecord;
import com.codegraph.model.Edge;
import com.codegraph.model.EdgeKind;
import com.codegraph.model.EdgeTier;
import com.codegraph.model.ModuleDep;
import com.codegraph.model.Symbol;
import com.codegraph.model.SymbolKind;
import com.codegraph.model.UnresolvedRef;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * 图谱读写。所有 SQL 集中在这里，便于审阅与替换存储实现（SQLite → PG/Neo4j）。
 */
public final class GraphStore {

    private static final String SYMBOL_COLS =
            "symbol_key, kind, name, qualified_name, parent_key, file_path, start_line, end_line, signature, return_type, is_test, modifiers, javadoc, complexity, origin";

    private static final String EDGE_COLS =
            "src_key, dst_key, kind, line, confidence, file_path, tier, resolver";

    private static final String COVERAGE_COLS =
            "symbol_key, class_name, method_name, descriptor, line, line_covered, line_missed, instr_covered, instr_missed, "
                    + "branch_covered, branch_missed, method_covered, test_label, matched_by";

    private static final int CHUNK = 400;

    private final Connection conn;

    public GraphStore(Database db) {
        this.conn = db.connection();
    }

    // ------------------------------------------------------------------ 写操作

    /** 清空图谱（全量重建时使用）。 */
    public void clearAll() {
        try (Statement st = conn.createStatement()) {
            st.execute("DELETE FROM unresolved_refs");
            st.execute("DELETE FROM annotations");
            st.execute("DELETE FROM coverage_methods");
            st.execute("DELETE FROM edges");
            st.execute("DELETE FROM symbols");
            st.execute("DELETE FROM files");
            st.execute("DELETE FROM modules");
            st.execute("DELETE FROM module_deps");
            st.execute("DELETE FROM meta");
        } catch (SQLException e) {
            throw new IllegalStateException("清空图谱失败: " + e.getMessage(), e);
        }
    }

    /** 删除某个文件带来的全部符号、边与未解析引用。 */
    public void deleteFile(String path) {
        inTransaction(() -> {
            deleteFileRows(path);
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM files WHERE path = ?")) {
                ps.setString(1, path);
                ps.executeUpdate();
            }
        });
    }

    private void deleteFileRows(String path) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM edges WHERE file_path = ?")) {
            ps.setString(1, path);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM unresolved_refs WHERE file_path = ?")) {
            ps.setString(1, path);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM annotations WHERE file_path = ?")) {
            ps.setString(1, path);
            ps.executeUpdate();
        }
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM symbols WHERE file_path = ?")) {
            ps.setString(1, path);
            ps.executeUpdate();
        }
    }

    /** 替换文件记录并写入其全部符号（边在解析完类型表后另行写入）。 */
    public void replaceFileAndSymbols(FileRecord file, List<Symbol> symbols) {
        inTransaction(() -> {
            deleteFileRows(file.path());
            upsertFileRow(file, true);
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO symbols(symbol_key, kind, name, qualified_name, parent_key, file_path, start_line, end_line, signature, return_type, is_test, modifiers, javadoc, complexity, origin) "
                            + "VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?) "
                            + "ON CONFLICT(symbol_key) DO UPDATE SET kind=excluded.kind, name=excluded.name, qualified_name=excluded.qualified_name, "
                            + "parent_key=excluded.parent_key, file_path=excluded.file_path, start_line=excluded.start_line, end_line=excluded.end_line, "
                            + "signature=excluded.signature, return_type=excluded.return_type, is_test=excluded.is_test, modifiers=excluded.modifiers, javadoc=excluded.javadoc, "
                            + "complexity=excluded.complexity, origin=excluded.origin")) {
                for (Symbol s : symbols) {
                    ps.setString(1, s.key());
                    ps.setString(2, s.kind().name());
                    ps.setString(3, s.name());
                    ps.setString(4, s.qualifiedName());
                    if (s.parentKey() == null) {
                        ps.setNull(5, Types.VARCHAR);
                    } else {
                        ps.setString(5, s.parentKey());
                    }
                    ps.setString(6, s.filePath());
                    ps.setInt(7, s.startLine());
                    ps.setInt(8, s.endLine());
                    ps.setString(9, s.signature());
                    ps.setString(10, s.returnType());
                    ps.setInt(11, s.test() ? 1 : 0);
                    ps.setString(12, s.modifiers());
                    ps.setString(13, s.javadoc());
                    ps.setInt(14, s.complexity());
                    ps.setString(15, s.origin());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /** 仅记录文件（解析失败的文件也记录哈希，避免每次重试）；parse_ok=0 表示该文件未能解析。 */
    public void upsertFileOnly(FileRecord file) {
        inTransaction(() -> {
            upsertFileRow(file, false);
            try (PreparedStatement ps = conn.prepareStatement("UPDATE files SET parse_ok = 0 WHERE path = ?")) {
                ps.setString(1, file.path());
                ps.executeUpdate();
            }
        });
    }

    private void upsertFileRow(FileRecord f, boolean parseOk) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO files(path, package_name, content_hash, size_bytes, line_count, is_test, indexed_at, mtime, parse_ok) VALUES(?,?,?,?,?,?,?,?,?) "
                        + "ON CONFLICT(path) DO UPDATE SET package_name=excluded.package_name, content_hash=excluded.content_hash, size_bytes=excluded.size_bytes, "
                        + "line_count=excluded.line_count, is_test=excluded.is_test, indexed_at=excluded.indexed_at, mtime=excluded.mtime, parse_ok=excluded.parse_ok")) {
            ps.setString(1, f.path());
            ps.setString(2, f.packageName());
            ps.setString(3, f.contentHash());
            ps.setLong(4, f.sizeBytes());
            ps.setInt(5, f.lineCount());
            ps.setInt(6, f.test() ? 1 : 0);
            ps.setLong(7, System.currentTimeMillis());
            ps.setLong(8, f.mtime());
            ps.setInt(9, parseOk ? 1 : 0);
            ps.executeUpdate();
        }
    }

    /** 写入一批边（重复边自动忽略）。 */
    public void insertEdges(List<Edge> edges) {
        if (edges == null || edges.isEmpty()) {
            return;
        }
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO edges(src_key, dst_key, kind, line, confidence, file_path, tier, resolver) VALUES(?,?,?,?,?,?,?,?)")) {
                for (Edge e : edges) {
                    ps.setString(1, e.srcKey());
                    ps.setString(2, e.dstKey());
                    ps.setString(3, e.kind().name());
                    ps.setInt(4, e.line());
                    ps.setDouble(5, e.confidence());
                    ps.setString(6, e.filePath() == null ? "" : e.filePath());
                    ps.setString(7, (e.tier() == null ? EdgeTier.HEURISTIC : e.tier()).name());
                    ps.setString(8, e.resolver() == null ? "" : e.resolver());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /** 替换某文件的未解析引用（文件内容变更/全量重建时调用）。 */
    public void replaceUnresolvedRefs(String filePath, List<UnresolvedRef> refs) {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM unresolved_refs WHERE file_path = ?")) {
                ps.setString(1, filePath);
                ps.executeUpdate();
            }
            if (refs == null || refs.isEmpty()) {
                return;
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO unresolved_refs(file_path, line, src_key, callee_name, receiver_hint, reason) VALUES(?,?,?,?,?,?)")) {
                for (UnresolvedRef r : refs) {
                    ps.setString(1, r.filePath());
                    ps.setInt(2, r.line());
                    ps.setString(3, r.srcKey());
                    ps.setString(4, r.calleeName());
                    if (r.receiverHint() == null) {
                        ps.setNull(5, Types.VARCHAR);
                    } else {
                        ps.setString(5, r.receiverHint());
                    }
                    ps.setString(6, r.reason());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /** 替换某文件的注解记录（文件内容变更/全量重建时调用）。 */
    public void replaceAnnotations(String filePath, List<AnnotationRecord> annotations) {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM annotations WHERE file_path = ?")) {
                ps.setString(1, filePath);
                ps.executeUpdate();
            }
            if (annotations == null || annotations.isEmpty()) {
                return;
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR IGNORE INTO annotations(symbol_key, file_path, name, arguments, line) VALUES(?,?,?,?,?)")) {
                for (AnnotationRecord a : annotations) {
                    ps.setString(1, a.symbolKey());
                    ps.setString(2, a.filePath());
                    ps.setString(3, a.name());
                    if (a.arguments() == null) {
                        ps.setNull(4, Types.VARCHAR);
                    } else {
                        ps.setString(4, a.arguments());
                    }
                    ps.setInt(5, a.line());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /** 全部注解记录（按 symbol_key, line 排序）。 */
    public List<AnnotationRecord> allAnnotations() {
        List<AnnotationRecord> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT symbol_key, file_path, name, arguments, line FROM annotations ORDER BY symbol_key, line")) {
            while (rs.next()) {
                out.add(new AnnotationRecord(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4), rs.getInt(5)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取注解失败: " + e.getMessage(), e);
        }
        return out;
    }

    /** 带某个注解（按简单名）的符号。 */
    public List<Symbol> findSymbolsByAnnotation(String annotationName) {
        return findSymbols("symbol_key IN (SELECT symbol_key FROM annotations WHERE name = ?)", List.of(annotationName), null);
    }

    /** 替换构建模型（modules 与模块依赖）。索引时每次重算，模块数量小、开销可忽略。 */
    public void replaceModules(List<BuildModule> modules, List<ModuleDep> deps) {
        inTransaction(() -> {
            try (Statement st = conn.createStatement()) {
                st.execute("DELETE FROM module_deps");
                st.execute("DELETE FROM modules");
            }
            if (modules != null) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "INSERT OR REPLACE INTO modules(id, kind, name, path, group_id, version, packaging) VALUES(?,?,?,?,?,?,?)")) {
                    for (BuildModule m : modules) {
                        ps.setString(1, m.id());
                        ps.setString(2, m.kind());
                        ps.setString(3, m.name());
                        ps.setString(4, m.path());
                        ps.setString(5, m.groupId());
                        ps.setString(6, m.version());
                        ps.setString(7, m.packaging());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
            if (deps != null) {
                try (PreparedStatement ps = conn.prepareStatement("INSERT OR IGNORE INTO module_deps(from_id, to_id, scope) VALUES(?,?,?)")) {
                    for (ModuleDep d : deps) {
                        ps.setString(1, d.fromId());
                        ps.setString(2, d.toId());
                        ps.setString(3, d.scope() == null ? "compile" : d.scope());
                        ps.addBatch();
                    }
                    ps.executeBatch();
                }
            }
        });
    }

    public List<BuildModule> allModules() {
        List<BuildModule> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT id, kind, name, path, group_id, version, packaging FROM modules ORDER BY path, id")) {
            while (rs.next()) {
                out.add(new BuildModule(rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getString(5), rs.getString(6), rs.getString(7)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取模块失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<ModuleDep> allModuleDeps() {
        List<ModuleDep> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT from_id, to_id, scope FROM module_deps ORDER BY from_id, to_id")) {
            while (rs.next()) {
                out.add(new ModuleDep(rs.getString(1), rs.getString(2), rs.getString(3)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取模块依赖失败: " + e.getMessage(), e);
        }
        return out;
    }

    // ------------------------------------------------------------------ 覆盖率（P2）

    /** 替换某个覆盖标签（{@code ""} 为聚合）的全部覆盖记录（先删后插，单事务）。 */
    public void replaceCoverage(String testLabel, List<CoverageRecord> rows) {
        String label = testLabel == null ? "" : testLabel;
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement("DELETE FROM coverage_methods WHERE test_label = ?")) {
                ps.setString(1, label);
                ps.executeUpdate();
            }
            if (rows == null || rows.isEmpty()) {
                return;
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT OR REPLACE INTO coverage_methods(" + COVERAGE_COLS + ") VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                for (CoverageRecord r : rows) {
                    ps.setString(1, r.symbolKey());
                    ps.setString(2, r.className());
                    ps.setString(3, r.methodName());
                    if (r.descriptor() == null) {
                        ps.setNull(4, Types.VARCHAR);
                    } else {
                        ps.setString(4, r.descriptor());
                    }
                    ps.setInt(5, r.line());
                    ps.setInt(6, r.lineCovered());
                    ps.setInt(7, r.lineMissed());
                    ps.setInt(8, r.instrCovered());
                    ps.setInt(9, r.instrMissed());
                    ps.setInt(10, r.branchCovered());
                    ps.setInt(11, r.branchMissed());
                    ps.setInt(12, r.methodCovered() ? 1 : 0);
                    ps.setString(13, r.testLabel() == null ? label : r.testLabel());
                    ps.setString(14, r.matchedBy());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
        });
    }

    /** 全部覆盖记录（按 test_label, symbol_key 排序）。 */
    public List<CoverageRecord> allCoverage() {
        List<CoverageRecord> out = new ArrayList<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT " + COVERAGE_COLS + " FROM coverage_methods ORDER BY test_label, symbol_key")) {
            while (rs.next()) {
                out.add(new CoverageRecord(
                        rs.getString(1), rs.getString(2), rs.getString(3), rs.getString(4),
                        rs.getInt(5), rs.getInt(6), rs.getInt(7), rs.getInt(8), rs.getInt(9),
                        rs.getInt(10), rs.getInt(11), rs.getInt(12) != 0,
                        rs.getString(13), rs.getString(14)));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取覆盖率失败: " + e.getMessage(), e);
        }
        return out;
    }

    /** 清空全部覆盖率记录（{@code coverage import --reset} 用）。 */
    public int clearCoverage() {
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate("DELETE FROM coverage_methods");
        } catch (SQLException e) {
            throw new IllegalStateException("清空覆盖率失败: " + e.getMessage(), e);
        }
    }

    /** 清理指向已不存在符号的覆盖记录（符号改名/删除/重建后调用）。 */
    public int pruneDanglingCoverage() {
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate("DELETE FROM coverage_methods WHERE symbol_key NOT IN (SELECT symbol_key FROM symbols)");
        } catch (SQLException e) {
            throw new IllegalStateException("清理悬空覆盖率失败: " + e.getMessage(), e);
        }
    }

    /** 按被调方法名统计未解析调用点数（用于 callers 的诚实提示）。 */
    public int countUnresolvedByCallee(String calleeName) {
        try (PreparedStatement ps = conn.prepareStatement("SELECT COUNT(*) FROM unresolved_refs WHERE callee_name = ?")) {
            ps.setString(1, calleeName);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("统计未解析引用失败: " + e.getMessage(), e);
        }
    }

    /** 清理指向已不存在符号的悬空边（文件删除/方法改名后调用）。 */
    public int pruneDanglingEdges() {
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate("DELETE FROM edges WHERE src_key NOT IN (SELECT symbol_key FROM symbols) OR dst_key NOT IN (SELECT symbol_key FROM symbols)");
        } catch (SQLException e) {
            throw new IllegalStateException("清理悬空边失败: " + e.getMessage(), e);
        }
    }

    /** 清理源符号已不存在的未解析引用。 */
    public int pruneDanglingUnresolved() {
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate("DELETE FROM unresolved_refs WHERE src_key NOT IN (SELECT symbol_key FROM symbols)");
        } catch (SQLException e) {
            throw new IllegalStateException("清理未解析引用失败: " + e.getMessage(), e);
        }
    }

    // ------------------------------------------------------------------ 元数据

    public void setMeta(String key, String value) {
        inTransaction(() -> {
            try (PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO meta(key, value) VALUES(?, ?) ON CONFLICT(key) DO UPDATE SET value=excluded.value")) {
                ps.setString(1, key);
                ps.setString(2, value);
                ps.executeUpdate();
            }
        });
    }

    public Optional<String> getMeta(String key) {        try (PreparedStatement ps = conn.prepareStatement("SELECT value FROM meta WHERE key = ?")) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.ofNullable(rs.getString(1)) : Optional.empty();
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 meta 失败: " + e.getMessage(), e);
        }
    }

    /** 当前连接的 SQLite journal_mode（预期 wal）。 */
    public String journalMode() {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery("PRAGMA journal_mode")) {
            return rs.next() ? rs.getString(1) : "";
        } catch (SQLException e) {
            return "";
        }
    }

    // ------------------------------------------------------------------ 读操作

    /** path → 文件记录。 */
    public Map<String, FileRecord> loadFiles() {
        Map<String, FileRecord> out = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT path, package_name, content_hash, size_bytes, line_count, is_test, mtime FROM files")) {
            while (rs.next()) {
                FileRecord f = new FileRecord(
                        rs.getString(1),
                        rs.getString(2),
                        rs.getString(3),
                        rs.getLong(4),
                        rs.getInt(5),
                        rs.getInt(6) != 0,
                        rs.getLong(7));
                out.put(f.path(), f);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取文件表失败: " + e.getMessage(), e);
        }
        return out;
    }

    public List<Symbol> allSymbols() {
        return findSymbols(null, List.of(), null);
    }

    /** 通用符号查询：whereClause 只能来自内部固定 SQL，用户输入一律走 params。 */
    public List<Symbol> findSymbols(String whereClause, List<Object> params, String tail) {
        String sql = "SELECT " + SYMBOL_COLS + " FROM symbols "
                + (whereClause == null || whereClause.isBlank() ? "" : "WHERE " + whereClause + " ")
                + (tail == null ? "" : tail);
        List<Symbol> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapSymbol(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询符号失败: " + e.getMessage() + " | SQL=" + sql, e);
        }
        return out;
    }

    public List<Symbol> findByKeys(Collection<String> keys) {
        List<Symbol> out = new ArrayList<>();
        for (List<String> chunk : chunk(keys)) {
            String placeholders = String.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
            List<Object> params = new ArrayList<>(chunk);
            out.addAll(findSymbols("symbol_key IN (" + placeholders + ")", params, null));
        }
        return out;
    }

    public List<Symbol> childrenOf(String parentKey) {
        return findSymbols("parent_key = ?", List.of(parentKey), null);
    }

    /** 所有指向 dstKeys 的指定类型的边（用于反向遍历 callers / impact）。 */
    public List<Edge> findEdgesTo(Collection<String> dstKeys, Set<EdgeKind> kinds) {
        List<Edge> out = new ArrayList<>();
        if (dstKeys.isEmpty() || kinds.isEmpty()) {
            return out;
        }
        String kindSql = String.join(",", java.util.Collections.nCopies(kinds.size(), "?"));
        for (List<String> chunk : chunk(dstKeys)) {
            String placeholders = String.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
            String sql = "SELECT " + EDGE_COLS + " FROM edges WHERE dst_key IN (" + placeholders + ") AND kind IN (" + kindSql + ")";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int i = 1;
                for (String k : chunk) {
                    ps.setString(i++, k);
                }
                for (EdgeKind k : kinds) {
                    ps.setString(i++, k.name());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(mapEdge(rs));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询入边失败: " + e.getMessage(), e);
            }
        }
        return out;
    }

    /** 从 srcKeys 出发的指定类型的边（用于 explore 的一跳关系）。 */
    public List<Edge> findEdgesFrom(Collection<String> srcKeys, Set<EdgeKind> kinds) {
        List<Edge> out = new ArrayList<>();
        if (srcKeys.isEmpty() || kinds.isEmpty()) {
            return out;
        }
        String kindSql = String.join(",", java.util.Collections.nCopies(kinds.size(), "?"));
        for (List<String> chunk : chunk(srcKeys)) {
            String placeholders = String.join(",", java.util.Collections.nCopies(chunk.size(), "?"));
            String sql = "SELECT " + EDGE_COLS + " FROM edges WHERE src_key IN (" + placeholders + ") AND kind IN (" + kindSql + ")";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                int i = 1;
                for (String k : chunk) {
                    ps.setString(i++, k);
                }
                for (EdgeKind k : kinds) {
                    ps.setString(i++, k.name());
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(mapEdge(rs));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询出边失败: " + e.getMessage(), e);
            }
        }
        return out;
    }

    public List<Edge> edgesByKind(EdgeKind kind) {
        List<Edge> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement("SELECT " + EDGE_COLS + " FROM edges WHERE kind = ?")) {
            ps.setString(1, kind.name());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    out.add(mapEdge(rs));
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("查询边失败: " + e.getMessage(), e);
        }
        return out;
    }

    public Stats stats() {
        try {
            int files = count("SELECT COUNT(*) FROM files");
            int testFiles = count("SELECT COUNT(*) FROM files WHERE is_test = 1");
            int parseFailures = count("SELECT COUNT(*) FROM files WHERE parse_ok = 0");
            int symbols = count("SELECT COUNT(*) FROM symbols");
            Map<String, Integer> symbolsByKind = groupCount("SELECT kind, COUNT(*) FROM symbols GROUP BY kind");
            int edges = count("SELECT COUNT(*) FROM edges");
            Map<String, Integer> edgesByKind = groupCount("SELECT kind, COUNT(*) FROM edges GROUP BY kind");
            Map<String, Integer> edgesByTier = groupCount("SELECT tier, COUNT(*) FROM edges GROUP BY tier");
            Map<String, Integer> edgesByResolver = groupCount("SELECT resolver, COUNT(*) FROM edges GROUP BY resolver");
            int unresolvedRefs = count("SELECT COUNT(*) FROM unresolved_refs");
            Map<String, Integer> unresolvedByReason = groupCount("SELECT reason, COUNT(*) FROM unresolved_refs GROUP BY reason");
            int dangling = count("SELECT COUNT(*) FROM edges WHERE src_key NOT IN (SELECT symbol_key FROM symbols) OR dst_key NOT IN (SELECT symbol_key FROM symbols)");
            return new Stats(files, testFiles, parseFailures, symbols, symbolsByKind, edges, edgesByKind,
                    edgesByTier, edgesByResolver, unresolvedRefs, unresolvedByReason, dangling);
        } catch (SQLException e) {
            throw new IllegalStateException("统计失败: " + e.getMessage(), e);
        }
    }

    private int count(String sql) throws SQLException {
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            return rs.next() ? rs.getInt(1) : 0;
        }
    }

    private Map<String, Integer> groupCount(String sql) throws SQLException {
        Map<String, Integer> out = new LinkedHashMap<>();
        try (Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getInt(2));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ 内部工具

    @FunctionalInterface
    private interface SqlRunnable {
        void run() throws SQLException;
    }

    private void inTransaction(SqlRunnable body) {
        try {
            boolean auto = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                body.run();
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(auto);
            }
        } catch (SQLException e) {
            throw new IllegalStateException("写入图谱失败: " + e.getMessage(), e);
        }
    }

    private static void bind(PreparedStatement ps, List<Object> params) throws SQLException {
        if (params == null) {
            return;
        }
        for (int i = 0; i < params.size(); i++) {
            Object p = params.get(i);
            if (p == null) {
                ps.setNull(i + 1, Types.VARCHAR);
            } else {
                ps.setObject(i + 1, p);
            }
        }
    }

    private static Symbol mapSymbol(ResultSet rs) throws SQLException {
        return new Symbol(
                rs.getString(1),
                SymbolKind.valueOf(rs.getString(2)),
                rs.getString(3),
                rs.getString(4),
                rs.getString(5),
                rs.getString(6),
                rs.getInt(7),
                rs.getInt(8),
                rs.getString(9),
                rs.getString(10),
                rs.getInt(11) != 0,
                rs.getString(12),
                rs.getString(13),
                rs.getInt(14),
                rs.getString(15));
    }

    private static Edge mapEdge(ResultSet rs) throws SQLException {
        EdgeTier tier;
        try {
            String t = rs.getString(7);
            tier = t == null || t.isBlank() ? EdgeTier.HEURISTIC : EdgeTier.valueOf(t);
        } catch (IllegalArgumentException e) {
            tier = EdgeTier.HEURISTIC;
        }
        String resolver = rs.getString(8);
        return new Edge(
                rs.getString(1),
                rs.getString(2),
                EdgeKind.valueOf(rs.getString(3)),
                rs.getInt(4),
                rs.getDouble(5),
                rs.getString(6),
                tier,
                resolver == null ? "" : resolver);
    }

    private static List<List<String>> chunk(Collection<String> keys) {
        List<String> all = new ArrayList<>(keys);
        List<List<String>> chunks = new ArrayList<>();
        for (int i = 0; i < all.size(); i += CHUNK) {
            chunks.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
        }
        return chunks;
    }

    /** 图谱规模摘要。 */
    public record Stats(
            int files,
            int testFiles,
            int parseFailures,
            int symbols,
            Map<String, Integer> symbolsByKind,
            int edges,
            Map<String, Integer> edgesByKind,
            Map<String, Integer> edgesByTier,
            Map<String, Integer> edgesByResolver,
            int unresolvedRefs,
            Map<String, Integer> unresolvedByReason,
            int danglingEdges
    ) {
    }
}
