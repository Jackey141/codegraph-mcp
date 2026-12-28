# LLM A/B 量化实验结果

- 生成时间：2026-12-27T01:39:16+08:00
- 接口：https://text.pollinations.ai/openai；请求模型：openai-fast；服务端回显模型：['accounts/fireworks/models/nemotron-lightning-3p5-30b-a3b']
- 每组每题重复次数：1；题数：8

## 汇总

| 组 | 调用数 | 平均召回 | 全对率 | 平均上下文字符 | 平均 prompt tokens | 平均耗时 ms |
|---|---:|---:|---:|---:|---:|---:|
| A 朴素 grep 上下文（按方法名） | 8 | 0.0312 | 0.0 | 2979 | 1053.2 | 4526 |
| C 类名限定 grep 上下文（同名文件优先） | 8 | 0.1562 | 0.125 | 2996 | 1079.4 | 6218 |
| B codegraph 图谱上下文 | 8 | 0.6528 | 0.625 | 756 | 436.6 | 4612 |

## 分题结果（run 1）

| 题 | 组 | 召回 | 耗时 ms | 答案摘要 |
|---|---|---:|---:|---|
| affected-tests-filetype | A | 0/11 | 4958 | 无法确定。 |
| affected-tests-filetype | C | 0/11 | 5148 | # 测试方法符号  - `cn.hutool.core.io.FileTypeUtilTest#getType` (2行) |
| affected-tests-filetype | B | 11/11 | 1208 | 以下测试方法受影响：  - cn.hutool.core.img.ImgTest#scaleTest() - cn.hutool.core.io.FileTypeUtilTest#fileTypeUtilTest() - cn.hutool.core.io.FileTypeUtilTest#emptyTest() -  |
| callees-strjoiner-append | A | 0/2 | 3234 | 无法确定 |
| callees-strjoiner-append | C | 0/2 | 4284 | StrJoiner.java:205: append(Object obj) |
| callees-strjoiner-append | B | 2/2 | 6811 | - cn.hutool.core.text.CharSequenceUtil#length(CharSequence) - cn.hutool.core.text.StrJoiner#append(CharSequence,int,int) |
| callers-caesar | A | 0/9 | 1237 | 无法确定。上下文中未提供 cn.hutool.core.codec.Caesar 类或 encode 方法的相关信息。 |
| callers-caesar | C | 0/9 | 8725 | Caesar.encode(String, int) |
| callers-caesar | B | 0/9 | 8026 | cn.hutool.core.codec.Caesar#encode |
| callers-dateutil-between | A | 0/9 | 5381 | 根据提供的上下文，直接调用 `cn.hutool.core.date.DateUtil#between(Date,Date,DateUnit)` 的符号为：  *   `cn.hutool.core.date.DateUtil#between(Date beginDate, Date endDate, DateUnit |
| callers-dateutil-between | C | 0/9 | 5296 | cn.hutool.core.date.DateUtil#between(Date, Date, DateUnit) |
| callers-dateutil-between | B | 2/9 | 6095 | 根据提供的上下文，直接调用 `cn.hutool.core.date.DateUtil#between(Date,Date,DateUnit)` 的符号如下：  *   `cn.hutool.core.date.DateUtil#betweenDay(Date,Date,boolean)` *   `cn.hutool |
| callers-urlbuilder-addpath | A | 0/9 | 6470 | cn.hutool.core.net.url.UrlBuilder#addPath(CharSequence) |
| callers-urlbuilder-addpath | C | 0/9 | 8247 | cn.hutool.core.net.url.UrlBuilder#addPath(CharSequence) |
| callers-urlbuilder-addpath | B | 0/9 | 991 | cn.hutool.core.net.url.UrlBuilder#addPath(CharSequence) |
| detail-annotationutil | A | 1/4 | 6022 | # 方法定位与复杂度分析  ## 文件位置 - **相对路径**：`hutool-core/src/main/java/cn/hutool/core/annotation/AnnotationUtil.java` - **起始行**：624 - **结束行**：646  ## 圈复杂度 - **复杂度**：3  ##  |
| detail-annotationutil | C | 1/4 | 7496 | 根据提供的上下文，该方法定义如下：  *   **定义文件**：`hutool-core/src/main/java/cn/hutool/core/annotation/AnnotationUtil.java` *   **起始行**：624 *   **结束行**：624（根据上下文仅检测到一行匹配） *   **圈 |
| detail-annotationutil | B | 4/4 | 5374 | 文件相对路径: hutool-core/src/main/java/cn/hutool/core/annotation/AnnotationUtil.java 起始行: 623 结束行: 655 圈复杂度: 7 |
| inheritance-generic-annotation | A | 0/2 | 5874 | 无法确定。 |
| inheritance-generic-annotation | C | 0/2 | 5104 | 无法确定。 |
| inheritance-generic-annotation | B | 2/2 | 1992 | cn.hutool.core.annotation.AbstractAnnotationSynthesizer, cn.hutool.core.annotation.SynthesizedAggregateAnnotation |
| module-json-util | A | 0/2 | 3037 | 无法确定。 |
| module-json-util | C | 2/2 | 5446 | 该类位于 `hutool-json` 模块。该模块直接依赖的仓库内模块为：`hutool-core`、`hutool-log`、`hutool-reflect`、`hutool-util`。 |
| module-json-util | B | 2/2 | 6402 | 该类位于 `hutool-json` 模块。该模块直接依赖 `hutool-core`。 |
