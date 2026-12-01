package com.qcinspector.service.recall;

/**
 * 规则级聚合判定结果（调参观测用）：候选池内每条规则的聚合值与召回结论。
 *
 * @param ruleCode 规则编号
 * @param maxSim   该规则的最大相似度（保留 4 位小数）
 * @param support  相似度 ≥ support-similarity 的不同对话句数量
 * @param recalled 是否召回
 * @param reason   召回原因：STRONG（maxSim ≥ strong-similarity）/
 *                 SUPPORTED（maxSim ≥ support-similarity 且 support 达标）/ null（未召回）
 */
public record RuleRecallStat(String ruleCode, double maxSim, int support, boolean recalled, String reason) {
}
