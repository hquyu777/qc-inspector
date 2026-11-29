package com.qcinspector.service.recall;

/**
 * 单条召回明细：一句对话轮次命中一条样例句。
 *
 * @param ruleCode      样例所属规则编号（启用规则）
 * @param seq           命中的对话轮次序号（全局从 1 编号，证据句号引用基准；同一内容多次出现时每个 seq 各一条明细）
 * @param hitContent    命中的对话轮次内容
 * @param sampleContent 命中的样例句内容（qc_sample.content）
 * @param similarity    余弦相似度 = 1 - 余弦距离，∈[-1,1]，保留 4 位小数
 */
public record RecallMatch(String ruleCode, int seq, String hitContent, String sampleContent, double similarity) {
}
