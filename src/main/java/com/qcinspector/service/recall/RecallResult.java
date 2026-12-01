package com.qcinspector.service.recall;

import java.util.List;

/**
 * 规则召回结果（原 RuleRecallService 内嵌类型外移）：
 * ruleCodes —— 判定阶段候选集（聚合召回的规则 ∪ 必检规则，去重排序）
 * matches   —— 已召回规则的句子级明细（对话句 seq/内容/样例句/相似度，按相似度降序）
 * ruleStats —— 候选池内每条规则的聚合值与召回结论（调参观测用，按规则编号排序）
 */
public record RecallResult(List<String> ruleCodes, List<RecallMatch> matches, List<RuleRecallStat> ruleStats) {
}
