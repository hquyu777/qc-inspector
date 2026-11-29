package com.qcinspector.service.recall;

/**
 * 规则召回的 SQL 查询投影（不含 seq——seq 由服务层按「内容 → seq 列表」展开得出）。
 *
 * @param ruleCode      样例所属规则编号（启用规则）
 * @param hitContent    命中的对话轮次内容（去重后的唯一内容）
 * @param sampleContent 命中的样例句内容（qc_sample.content）
 * @param similarity    余弦相似度 = 1 - 余弦距离，∈[-1,1]
 */
public record RecallMatchRow(String ruleCode, String hitContent, String sampleContent, double similarity) {
}
