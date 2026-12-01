package com.qcinspector.service.recall;

/**
 * 规则级聚合的 SQL 查询投影：候选池（sim ≥ support-similarity）内每条规则的聚合值。
 * 判定在 Java 侧进行（阈值来自配置），本 record 只承载聚合结果。
 *
 * @param ruleCode 规则编号（VIOLATION 正例 + 启用 + 非必检）
 * @param maxSim   该规则全部样例与全部对话句相似度的最大值
 * @param support  相似度 ≥ support-similarity 的不同对话句数量（按句去重，一句命中多条样例只算一份证据）
 */
public record RuleRecallStatRow(String ruleCode, double maxSim, int support) {
}
