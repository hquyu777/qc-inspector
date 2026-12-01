package com.qcinspector.service.judge;

import java.util.List;

/**
 * 单规则判定结果：
 * verdict ∈ {HIT 命中违规 / MISS 未命中 / UNKNOWN 无法判定}；
 * evidence 为依据句 seq（全局编号）；tokens 为本次 LLM 消耗（关键词策略为 0）；latencyMs 含 LLM 调用耗时。
 */
public record RuleJudge(String ruleCode, String ruleName, String strategy, String verdict,
                        List<Integer> evidence, String reason, int tokens, long latencyMs) {
}
