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
import com.codegraph.util.Json;
import com.codegraph.util.Text;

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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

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
            st.execute("DELETE FROM symbols_fts");
            st.execute("DELETE FROM documents_fts");
            st.execute("DELETE FROM documents");
            st.execute("DELETE FROM external_types");
            // v0.8.53：保留 FTS 布局标记——此前连 meta.fts_layout 一起删除，导致每次全量重建后
            // 下次打开图谱库都会再触发一次无意义的 FTS 全量重建（空表也重建）
            st.execute("DELETE FROM meta WHERE key != '" + FtsText.META_LAYOUT + "'");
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
        try (PreparedStatement ps = conn.prepareStatement(
                "DELETE FROM symbols_fts WHERE symbol_key IN (SELECT symbol_key FROM symbols WHERE file_path = ?)")) {
            ps.setString(1, path);
            ps.executeUpdate();
        }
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

    /** 记录解析失败的文件（parse_ok=0）并清理其旧符号/边/未解析引用/注解，避免增量索引保留过期数据。 */
    public void upsertFileOnly(FileRecord file) {
        inTransaction(() -> {
            deleteFileRows(file.path());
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
    /** 只统计覆盖率中指向已不存在符号的行数（用于 doctor 检查覆盖率是否过期）。 */
    public int danglingCoverageCount() {
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT COUNT(*) FROM coverage_methods WHERE symbol_key NOT IN (SELECT symbol_key FROM symbols)")) {
            return rs.next() ? rs.getInt(1) : 0;
        } catch (SQLException e) {
            throw new IllegalStateException("统计覆盖率失败: " + e.getMessage(), e);
        }
    }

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

    /** 指向指定 dst_key 的边所在的源文件路径集合（供符号删除/改名后定向重解析未变调用方）。 */
    public List<String> edgeSourceFilesToTargets(Collection<String> dstKeys) {
        if (dstKeys == null || dstKeys.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        List<String> list = new ArrayList<>(dstKeys);
        String sqlPrefix = "SELECT DISTINCT file_path FROM edges WHERE dst_key IN (";
        for (int i = 0; i < list.size(); i += 500) {
            List<String> part = list.subList(i, Math.min(list.size(), i + 500));
            String placeholders = String.join(", ", java.util.Collections.nCopies(part.size(), "?"));
            try (PreparedStatement ps = conn.prepareStatement(sqlPrefix + placeholders + ")")) {
                for (int j = 0; j < part.size(); j++) {
                    ps.setString(j + 1, part.get(j));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(rs.getString(1));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询目标边来源文件失败: " + e.getMessage(), e);
            }
        }
        List<String> sorted = new ArrayList<>(out);
        java.util.Collections.sort(sorted);
        return sorted;
    }

    /**
     * 指向指定方法名（任意 owner 的同名重载/覆写）的调用边所在源文件路径集合。
     * v0.8.48：新增方法重载后，此前已解析到旧重载（不在 unresolved_refs 中）的未变调用方需定向重解析才能改绑到更具体的新重载。
     */
    public List<String> edgeSourceFilesToMethodNames(Collection<String> methodNames) {
        if (methodNames == null || methodNames.isEmpty()) {
            return List.of();
        }
        List<String> patterns = new ArrayList<>();
        for (String name : new java.util.TreeSet<>(methodNames)) {
            if (name != null && name.matches("[A-Za-z_$][A-Za-z0-9_$]*")) {
                patterns.add("%#" + escapeLike(name) + "(%");
            }
        }
        return edgeSourceFilesCallsByPatterns(patterns, "同名方法");
    }

    /**
     * 指向指定类型构造器（{@code owner#<init>(...)}，兼容 workspace 作用域前缀）的调用边所在源文件路径集合。
     * v0.8.48：新增构造器重载后，此前已解析到旧构造器的未变 new 调用方需定向重解析才能改绑。
     */
    public List<String> edgeSourceFilesToConstructorOwners(Collection<String> ownerKeys) {
        if (ownerKeys == null || ownerKeys.isEmpty()) {
            return List.of();
        }
        List<String> patterns = new ArrayList<>();
        for (String owner : new java.util.TreeSet<>(ownerKeys)) {
            if (owner != null && !owner.isBlank()) {
                patterns.add("%" + escapeLike(owner) + "#<init>(%");
            }
        }
        return edgeSourceFilesCallsByPatterns(patterns, "构造器");
    }

    private List<String> edgeSourceFilesCallsByPatterns(List<String> patterns, String label) {
        if (patterns.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (int i = 0; i < patterns.size(); i += 500) {
            List<String> part = patterns.subList(i, Math.min(patterns.size(), i + 500));
            StringBuilder sql = new StringBuilder("SELECT DISTINCT file_path FROM edges WHERE kind = 'CALLS' AND (");
            for (int j = 0; j < part.size(); j++) {
                if (j > 0) {
                    sql.append(" OR ");
                }
                sql.append("dst_key LIKE ? ESCAPE '\\'");
            }
            sql.append(')');
            try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                for (int j = 0; j < part.size(); j++) {
                    ps.setString(j + 1, part.get(j));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(rs.getString(1));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询" + label + "调用边来源文件失败: " + e.getMessage(), e);
            }
        }
        List<String> sorted = new ArrayList<>(out);
        java.util.Collections.sort(sorted);
        return sorted;
    }

    /** 内容哈希未变但 mtime 变化（touch/复制）时仅更新 files.mtime，使轻量 mtime 新鲜度比较收敛。 */
    public void updateFileMtime(String path, long mtime) {
        try (PreparedStatement ps = conn.prepareStatement("UPDATE files SET mtime = ? WHERE path = ?")) {
            ps.setLong(1, mtime);
            ps.setString(2, path);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("更新文件 mtime 失败: " + e.getMessage(), e);
        }
    }

    /** 存在指定被调/引用名未解析记录的文件路径集合（供增量索引按新增符号定向重解析未变文件）。 */
    public List<String> unresolvedFilePathsForNames(Collection<String> names) {
        if (names == null || names.isEmpty()) {
            return List.of();
        }
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        List<String> list = new ArrayList<>(names);
        String sqlPrefix = "SELECT DISTINCT file_path FROM unresolved_refs WHERE callee_name IN (";
        for (int i = 0; i < list.size(); i += 500) {
            List<String> part = list.subList(i, Math.min(list.size(), i + 500));
            String placeholders = String.join(", ", java.util.Collections.nCopies(part.size(), "?"));
            try (PreparedStatement ps = conn.prepareStatement(sqlPrefix + placeholders + ")")) {
                for (int j = 0; j < part.size(); j++) {
                    ps.setString(j + 1, part.get(j));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        out.add(rs.getString(1));
                    }
                }
            } catch (SQLException e) {
                throw new IllegalStateException("查询未解析引用文件失败: " + e.getMessage(), e);
            }
        }
        List<String> sorted = new ArrayList<>(out);
        java.util.Collections.sort(sorted);
        return sorted;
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

    /** 按 file_path/path 前缀统计（v0.7.2 workspace 逐仓计数；prefix 形如 "appb/"）。 */
    public int countFilesUnder(String prefix) {
        return countUnder("files", "path", prefix);
    }

    public int countSymbolsUnder(String prefix) {
        return countUnder("symbols", "file_path", prefix);
    }

    public int countEdgesUnder(String prefix) {
        return countUnder("edges", "file_path", prefix);
    }

    private int countUnder(String table, String column, String prefix) {
        if (prefix == null || prefix.isEmpty()) {
            return 0;
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT COUNT(*) FROM " + table + " WHERE substr(" + column + ", 1, ?) = ?")) {
            ps.setInt(1, prefix.length());
            ps.setString(2, prefix);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? rs.getInt(1) : 0;
            }
        } catch (SQLException e) {
            return 0;
        }
    }

    public void deleteMeta(String key) {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM meta WHERE key = ?")) {
            ps.setString(1, key);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("删除元数据失败: " + e.getMessage(), e);
        }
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

    /** 解析失败（parse_ok=0）的文件路径集合，供增量索引判断失败/恢复状态变化。 */
    public Set<String> parseFailedPaths() {
        Set<String> out = new java.util.LinkedHashSet<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT path FROM files WHERE parse_ok = 0")) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取解析失败文件失败: " + e.getMessage(), e);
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

    // ------------------------------------------------------------------ v0.6.0：FTS5 检索 / 文档节点 / 外部父类型

    /** FTS5 命中（symbol_key + 片段）。 */
    public record FtsHit(String symbolKey, String snippet) {
    }

    /** 外部父类型记录（classpath 外、图谱内不存在的父类/接口）。 */
    public record ExternalRef(String childKey, String parentFqn, String edgeKind, String filePath, int line) {
    }

    /** 从 symbols 表全量重建 FTS5 索引（索引结束或 deleteFile 后调用，幂等；v0.8.52 按汉字/驼峰切分布局）。 */
    public void rebuildSymbolFts() {
        try {
            FtsText.rebuildSymbols(conn);
        } catch (SQLException e) {
            throw new IllegalStateException("重建 FTS 索引失败: " + e.getMessage(), e);
        }
    }

    /** 把自然语言/标识符查询转成保守的 FTS5 表达式（与索引端同一套汉字/驼峰切分）；空则返回 null。 */
    static String ftsQuery(String query) {
        return FtsText.query(query);
    }

    /** FTS5 符号检索：按 bm25 排序返回 symbol_key 与基于原文（非切分文本）的 Javadoc 片段。 */
    public List<FtsHit> searchSymbolFts(String query, int limit) {
        String fq = ftsQuery(query);
        if (fq == null) {
            return List.of();
        }
        List<String> toks = likeTokens(query);
        List<FtsHit> out = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT symbols_fts.symbol_key, s.name, s.qualified_name, s.signature, s.javadoc FROM symbols_fts "
                        + "JOIN symbols s ON s.symbol_key = symbols_fts.symbol_key "
                        + "WHERE symbols_fts MATCH ? ORDER BY bm25(symbols_fts) LIMIT ?")) {
            ps.setString(1, fq);
            ps.setInt(2, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    // v0.8.53：命中可能来自 name/qualified_name/signature 的切分，不能只从 javadoc 生成片段（否则 snippet=null）
                    String snippet = symbolSnippet(rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), toks);
                    out.add(new FtsHit(rs.getString(1), snippet));
                }
            }
        } catch (SQLException e) {
            // 非法 FTS 语法 / 旧库没有该表：返回空结果，由调用方回退
            out.clear();
        }
        if (out.isEmpty() && query != null && !query.isBlank()) {
            // FTS 无命中时的子串兜底（如 "pplyTax" 这类非边界子串）：按原文做 AND LIKE 匹配
            return likeSymbolHits(query.trim(), limit);
        }
        return out;
    }

    /** 中文子串兜底：按词（与 ftsQuery 同口径拆分）对符号名/限定名/签名/Javadoc 做 AND LIKE 匹配。 */
    private List<FtsHit> likeSymbolHits(String q, int limit) {
        List<String> toks = likeTokens(q);
        if (toks.isEmpty()) {
            return List.of();
        }
        List<FtsHit> out = new ArrayList<>();
        StringBuilder where = new StringBuilder();
        List<Object> params = new ArrayList<>();
        for (int i = 0; i < toks.size(); i++) {
            if (i > 0) {
                where.append(" AND ");
            }
            where.append("(name LIKE ? ESCAPE '\\' OR qualified_name LIKE ? ESCAPE '\\' "
                    + "OR signature LIKE ? ESCAPE '\\' OR javadoc LIKE ? ESCAPE '\\')");
            String p = "%" + escapeLike(toks.get(i)) + "%";
            params.add(p);
            params.add(p);
            params.add(p);
            params.add(p);
        }
        String firstPat = "%" + escapeLike(toks.get(0)) + "%";
        String sql = "SELECT symbol_key, name, qualified_name, signature, javadoc FROM symbols WHERE " + where
                + " ORDER BY CASE WHEN name LIKE ? ESCAPE '\\' THEN 0 ELSE 1 END, symbol_key LIMIT ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            for (Object p : params) {
                ps.setString(idx++, String.valueOf(p));
            }
            ps.setString(idx++, firstPat);
            ps.setInt(idx, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String snippet = symbolSnippet(rs.getString(2), rs.getString(3), rs.getString(4),
                            rs.getString(5), toks);
                    out.add(new FtsHit(rs.getString(1), snippet));
                }
            }
        } catch (SQLException e) {
            return List.of();
        }
        return out;
    }

    /** v0.8.53：符号命中片段——按 Javadoc → 签名 → 限定名 → 名称依次定位命中词，保证非 Javadoc 命中也有可读上下文。 */
    private static String symbolSnippet(String name, String qualifiedName, String signature,
                                        String javadoc, List<String> toks) {
        for (String src : new String[]{javadoc, signature, qualifiedName, name}) {
            if (src == null || src.isEmpty()) {
                continue;
            }
            String hit = firstContained(src, toks);
            if (hit != null) {
                return excerpt(src, hit, 24);
            }
        }
        if (javadoc != null && !javadoc.isEmpty()) {
            return excerpt(javadoc, "", 24);
        }
        return name == null ? "" : name;
    }

    /**
     * 重建文档节点（v0.6.0 M-2 / M-3）：
     * Javadoc（来自 symbols.javadoc）、仓库 Markdown（README/docs/**）与 ADR（.codegraph/adr/*.md）。
     * Markdown/ADR 会尝试关联到内容中出现的仓库类型（首个最长匹配），用于「文档↔代码」检索。
     */
    public void rebuildDocuments(java.nio.file.Path repoRoot) {
        Map<String, String> docTitle = new LinkedHashMap<>();
        List<Object[]> docs = new ArrayList<>();
        // 1) Javadoc
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT symbol_key, name, file_path, start_line, javadoc FROM symbols "
                     + "WHERE javadoc IS NOT NULL AND TRIM(javadoc) <> ''")) {
            while (rs.next()) {
                String key = rs.getString(1);
                String jd = rs.getString(5);
                if (jd.length() > 4000) {
                    jd = jd.substring(0, 4000);
                }
                docs.add(new Object[]{"javadoc:" + key, "javadoc", rs.getString(2), rs.getString(3), rs.getInt(4), key, jd});
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取 Javadoc 失败: " + e.getMessage(), e);
        }
        // 2) Markdown / ADR
        Map<String, String> typeNames = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery(
                     "SELECT symbol_key, name FROM symbols WHERE kind IN ('CLASS','INTERFACE','ENUM','RECORD') ORDER BY LENGTH(name) DESC LIMIT 2000")) {
            while (rs.next()) {
                typeNames.putIfAbsent(rs.getString(2), rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException("读取类型名失败: " + e.getMessage(), e);
        }
        if (repoRoot != null && java.nio.file.Files.isDirectory(repoRoot)) {
            // v0.8.12：与 Workspace/SourceScanner 跳过目录对齐（此前缺 临时产物/.gradle/.vscode/.mvn，会扫入 scratch 笔记）
            java.util.Set<String> skip = java.util.Set.of(".git", "target", "build", "node_modules", ".idea", "out", "dist",
                    ".gradle", ".vscode", ".mvn", "临时产物");
            try (java.util.stream.Stream<java.nio.file.Path> walk = java.nio.file.Files.walk(repoRoot, 8)) {
                List<java.nio.file.Path> mds = walk.filter(java.nio.file.Files::isRegularFile)
                        .filter(f -> f.getFileName().toString().toLowerCase(java.util.Locale.ROOT).endsWith(".md"))
                        .sorted()
                        .toList();
                for (java.nio.file.Path f : mds) {
                    String rel = repoRoot.relativize(f).toString().replace('\\', '/');
                    if (rel.startsWith(".codegraph/") && !rel.startsWith(".codegraph/adr/")) {
                        continue;
                    }
                    boolean skipDir = false;
                    for (String part : rel.split("/")) {
                        if (skip.contains(part)) {
                            skipDir = true;
                            break;
                        }
                    }
                    if (skipDir || rel.equals("CLAUDE.md") || rel.equals("AGENTS.md")) {
                        continue;
                    }
                    String content;
                    try {
                        long size = java.nio.file.Files.size(f);
                        if (size > 256 * 1024) {
                            continue;
                        }
                        // v0.8.16：与 memory 读取一致按 UTF-8→GBK 回退解码（此前 GBK 编码的 Markdown/ADR 抛 MalformedInputException 被静默跳过）
                        content = Text.read(f);
                    } catch (Exception e) {
                        continue;
                    }
                    boolean adr = rel.startsWith(".codegraph/adr/");
                    String kind = adr ? "adr" : "markdown";
                    String title = null;
                    for (String line : content.split("\\R")) {
                        String t = line.trim();
                        if (t.startsWith("#")) {
                            title = t.replaceFirst("^#+\\s*", "").trim();
                            break;
                        }
                    }
                    if (title == null || title.isBlank()) {
                        title = f.getFileName().toString();
                    }
                    String linked = null;
                    for (Map.Entry<String, String> e : typeNames.entrySet()) {
                        if (e.getKey().length() >= 5 && content.contains(e.getKey())) {
                            linked = e.getValue();
                            break;
                        }
                    }
                    if (content.length() > 20000) {
                        content = content.substring(0, 20000);
                    }
                    docs.add(new Object[]{(adr ? "adr:" : "md:") + rel, kind, title, rel, 0, linked, content});
                    docTitle.put((adr ? "adr:" : "md:") + rel, title);
                }
            } catch (java.io.IOException e) {
                throw new IllegalStateException("扫描文档失败: " + e.getMessage(), e);
            }
        }
        try {
            conn.setAutoCommit(false);
            try (Statement st = conn.createStatement()) {
                st.executeUpdate("DELETE FROM documents");
                st.executeUpdate("DELETE FROM documents_fts");
            }
            try (PreparedStatement pd = conn.prepareStatement(
                    "INSERT OR REPLACE INTO documents(doc_key, kind, title, file_path, line, symbol_key, content) VALUES(?,?,?,?,?,?,?)");
                 PreparedStatement pf = conn.prepareStatement(
                         "INSERT INTO documents_fts(doc_key, title, content) VALUES(?,?,?)")) {
                for (Object[] d : docs) {
                    pd.setString(1, (String) d[0]);
                    pd.setString(2, (String) d[1]);
                    pd.setString(3, (String) d[2]);
                    pd.setString(4, (String) d[3]);
                    pd.setInt(5, (Integer) d[4]);
                    pd.setString(6, (String) d[5]);
                    pd.setString(7, (String) d[6]);
                    pd.addBatch();
                    pf.setString(1, (String) d[0]);
                    pf.setString(2, FtsText.index((String) d[2]));
                    pf.setString(3, FtsText.index((String) d[6]));
                    pf.addBatch();
                }
                pd.executeBatch();
                pf.executeBatch();
            }
            conn.commit();
        } catch (SQLException e) {
            try {
                conn.rollback();
            } catch (SQLException ignored) {
                // ignore
            }
            throw new IllegalStateException("重建文档节点失败: " + e.getMessage(), e);
        } finally {
            try {
                conn.setAutoCommit(true);
            } catch (SQLException ignored) {
                // ignore
            }
        }
    }

    /** 文档 FTS 检索（title/content 匹配），返回文档元数据 + 基于原文的片段；无 FTS 命中时用 LIKE 兜底。 */
    public List<Map<String, Object>> searchDocuments(String query, int limit) {
        String fq = ftsQuery(query);
        List<Map<String, Object>> out = new ArrayList<>();
        if (fq == null) {
            return out;
        }
        List<String> toks = likeTokens(query);
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT d.doc_key, d.kind, d.title, d.file_path, d.line, d.symbol_key, d.content "
                        + "FROM documents_fts JOIN documents d ON d.doc_key = documents_fts.doc_key "
                        + "WHERE documents_fts MATCH ? ORDER BY bm25(documents_fts) LIMIT ?")) {
            ps.setString(1, fq);
            ps.setInt(2, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("docKey", rs.getString(1));
                    m.put("kind", rs.getString(2));
                    String title = rs.getString(3);
                    String content = rs.getString(7);
                    m.put("title", title);
                    m.put("file", rs.getString(4));
                    m.put("line", rs.getInt(5));
                    m.put("symbolKey", rs.getString(6));
                    String titleTok = title == null ? null : firstContained(title, toks);
                    String src = titleTok != null ? title : content;
                    String tok = titleTok != null ? titleTok : (content == null ? null : firstContained(content, toks));
                    String snippet = tok != null ? excerpt(src, tok, 32)
                            : (src == null ? "" : excerpt(src, toks.isEmpty() ? "" : toks.get(0), 32));
                    m.put("snippet", snippet);
                    out.add(m);
                }
            }
        } catch (SQLException e) {
            out.clear();
        }
        if (out.isEmpty() && query != null && !query.isBlank()) {
            return likeDocumentHits(query.trim(), limit);
        }
        return out;
    }

    /** 中文子串兜底：按词对文档标题/正文做 AND LIKE 匹配，并生成带 [命中] 标记的片段。 */
    private List<Map<String, Object>> likeDocumentHits(String q, int limit) {
        List<String> toks = likeTokens(q);
        if (toks.isEmpty()) {
            return List.of();
        }
        List<Map<String, Object>> out = new ArrayList<>();
        StringBuilder where = new StringBuilder();
        List<String> params = new ArrayList<>();
        for (int i = 0; i < toks.size(); i++) {
            if (i > 0) {
                where.append(" AND ");
            }
            where.append("(title LIKE ? ESCAPE '\\' OR content LIKE ? ESCAPE '\\')");
            String p = "%" + escapeLike(toks.get(i)) + "%";
            params.add(p);
            params.add(p);
        }
        String firstPat = "%" + escapeLike(toks.get(0)) + "%";
        String sql = "SELECT doc_key, kind, title, file_path, line, symbol_key, content FROM documents WHERE " + where
                + " ORDER BY CASE WHEN title LIKE ? ESCAPE '\\' THEN 0 ELSE 1 END, doc_key LIMIT ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            for (String p : params) {
                ps.setString(idx++, p);
            }
            ps.setString(idx++, firstPat);
            ps.setInt(idx, Math.max(1, limit));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> m = new LinkedHashMap<>();
                    String title = rs.getString(3);
                    String content = rs.getString(7);
                    m.put("docKey", rs.getString(1));
                    m.put("kind", rs.getString(2));
                    m.put("title", title);
                    m.put("file", rs.getString(4));
                    m.put("line", rs.getInt(5));
                    m.put("symbolKey", rs.getString(6));
                    String titleTok = title == null ? null : firstContained(title, toks);
                    String src = titleTok != null ? title : content;
                    String tok = titleTok != null ? titleTok : firstContained(content, toks);
                    m.put("snippet", tok == null ? excerpt(src, toks.get(0), 32) : excerpt(src, tok, 32));
                    out.add(m);
                }
            }
        } catch (SQLException e) {
            return List.of();
        }
        return out;
    }

    /** 与 ftsQuery 同口径拆分查询词（ASCII 标识符 / 数字 / 连续汉字），最多 8 个、去重。 */
    private static List<String> likeTokens(String query) {
        List<String> out = new ArrayList<>();
        if (query == null || query.isBlank()) {
            return out;
        }
        Matcher m = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*|[0-9]+|[\\p{IsHan}]+").matcher(query);
        while (m.find() && out.size() < 8) {
            String t = m.group();
            if (!out.contains(t)) {
                out.add(t);
            }
        }
        return out;
    }

    private static String firstContained(String text, List<String> toks) {
        if (text == null) {
            return null;
        }
        for (String t : toks) {
            if (indexOfIgnoreCase(text, t) >= 0) {
                return t;
            }
        }
        return null;
    }

    /** SQLite LIKE 对 ASCII 大小写不敏感，片段定位需同口径（保留原文大小写）；未命中返回 -1。 */
    private static int indexOfIgnoreCase(String text, String query) {
        if (text == null || query == null || query.isEmpty()) {
            return -1;
        }
        int max = text.length() - query.length();
        for (int i = 0; i <= max; i++) {
            if (text.regionMatches(true, i, query, 0, query.length())) {
                return i;
            }
        }
        return -1;
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** 截取命中词附近的片段，用 [ ] 标出命中（与 FTS5 snippet 风格一致）。 */
    private static String excerpt(String text, String query, int radius) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        int idx = indexOfIgnoreCase(text, query);
        if (idx < 0) {
            int end = Math.min(text.length(), radius * 2);
            return text.substring(0, end) + (end < text.length() ? "…" : "");
        }
        int start = Math.max(0, idx - radius);
        int end = Math.min(text.length(), idx + query.length() + radius);
        return (start > 0 ? "…" : "") + text.substring(start, idx) + "[" + text.substring(idx, idx + query.length()) + "]"
                + text.substring(idx + query.length(), end) + (end < text.length() ? "…" : "");
    }

    /** 各类文档数量（javadoc/markdown/adr）。 */
    public Map<String, Integer> documentCounts() {
        Map<String, Integer> out = new LinkedHashMap<>();
        try (Statement st = conn.createStatement();
             ResultSet rs = st.executeQuery("SELECT kind, COUNT(*) FROM documents GROUP BY kind ORDER BY kind")) {
            while (rs.next()) {
                out.put(rs.getString(1), rs.getInt(2));
            }
        } catch (SQLException e) {
            return out;
        }
        return out;
    }

    /** 增量写入外部父类型（INSERT OR IGNORE；同文件旧记录由 deleteExternalTypesForFile 清理）。 */
    public void insertExternalTypes(List<ExternalRef> refs) {
        if (refs == null || refs.isEmpty()) {
            return;
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT OR IGNORE INTO external_types(child_key, parent_fqn, edge_kind, file_path, line) VALUES(?,?,?,?,?)")) {
            for (ExternalRef r : refs) {
                ps.setString(1, r.childKey());
                ps.setString(2, r.parentFqn());
                ps.setString(3, r.edgeKind());
                ps.setString(4, r.filePath());
                ps.setInt(5, r.line());
                ps.addBatch();
            }
            ps.executeBatch();
        } catch (SQLException e) {
            throw new IllegalStateException("写入外部父类型失败: " + e.getMessage(), e);
        }
    }

    /** 删除某文件对应的旧外部父类型记录（文件重解析前调用）。 */
    public void deleteExternalTypesForFile(String filePath) {
        try (PreparedStatement ps = conn.prepareStatement("DELETE FROM external_types WHERE file_path = ?")) {
            ps.setString(1, filePath);
            ps.executeUpdate();
        } catch (SQLException e) {
            throw new IllegalStateException("清理外部父类型失败: " + e.getMessage(), e);
        }
    }

    /** 清理指向已不存在符号的外部父类型记录。 */
    public int pruneDanglingExternalTypes() {
        try (Statement st = conn.createStatement()) {
            return st.executeUpdate(
                    "DELETE FROM external_types WHERE child_key NOT IN (SELECT symbol_key FROM symbols)");
        } catch (SQLException e) {
            throw new IllegalStateException("清理外部父类型失败: " + e.getMessage(), e);
        }
    }

    /** 外部父类型摘要（按出现次数排序）。 */
    public Map<String, Object> externalTypeSummary(int limit) {
        int total = 0;
        List<Object> byParent = new ArrayList<>();
        try (Statement st = conn.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM external_types")) {
                if (rs.next()) {
                    total = rs.getInt(1);
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(
                    "SELECT parent_fqn, COUNT(*) c FROM external_types GROUP BY parent_fqn ORDER BY c DESC, parent_fqn LIMIT ?")) {
                ps.setInt(1, Math.max(1, limit));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        byParent.add(Json.obj("parent", rs.getString(1), "children", rs.getInt(2)));
                    }
                }
            }
        } catch (SQLException e) {
            return Json.obj("count", 0, "byParent", List.of());
        }
        return Json.obj("count", total, "byParent", byParent);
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
