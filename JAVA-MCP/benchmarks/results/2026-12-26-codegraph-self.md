### codegraph-self

- 图谱规模：57 文件 / 787 符号 / 1735 边（tier: {'EXACT': 1, 'HEURISTIC': 43, 'INFERRED': 1521, 'NAME_ONLY': 170}，未解析引用 5528）
- 图谱库：4376.0 KB；重建索引（--full）耗时 1747 ms（子进程墙钟 1986.0 ms）
- 查询：7 次统计（另有 1 次预热不计入）；环境：Windows-11-10.0.26100-SP0 / openjdk version "21.0.13.1" 2026-11-17 LTS

| 任务 | 工具 | P50 (ms) | P95 (ms) | 最小 (ms) | 最大 (ms) | 输出字节 | 估算 token |
|---|---|---:|---:|---:|---:|---:|---:|
| explore: explore (auto, limit 8) | explore | 23.48 | 25.47 | 14.94 | 25.47 | 10561 | 3521 |
| explore: callers (auto, limit 5) | explore | 10.38 | 11.16 | 10.06 | 11.16 | 9957 | 3319 |
| explore: com.codegraph.graph (area) | explore | 16.17 | 20.89 | 15.26 | 20.89 | 11446 | 3816 |
| callers: GraphQueryService#explore (depth 1) | callers | 4.39 | 4.58 | 4.26 | 4.58 | 11780 | 3927 |
| impact: GraphStore#findByKeys (depth 3) | impact | 5.18 | 6.0 | 4.88 | 6.0 | 11615 | 3872 |
| affected-tests: ChangeContextService#changeContext | affected-tests | 4.9 | 5.08 | 4.69 | 5.08 | 6792 | 2264 |
| change-context: Bench.java (compact) | change-context | 7.39 | 8.06 | 7.17 | 8.06 | 11917 | 3973 |
| index-status | index-status | 12.32 | 14.19 | 11.82 | 14.19 | 738 | 246 |
| stats | stats | 3.59 | 3.87 | 3.47 | 3.87 | 859 | 287 |
| **合计（9 个任务）** | | Σ 87.8 | | | | **75665** | **25222** |

> 口径：P50/P95 为进程内 service 调用耗时（不含 JSON-RPC、JVM 启动与模型推理）；token = 紧凑 JSON 字节数 / 3 的估算，非精确 tokenizer。
