package com.qcinspector.service.judge;

import java.math.BigDecimal;
import java.util.List;

/**
 * 判定结果：status=DONE 时带明细与汇总（results 为本次判定的逐规则结果），失败 status=FAILED。
 * callId 为 qc_call.id；totalRules 为候选规则数；hitCount 为命中规则数；
 * score = max(0, 100 - Σ(命中规则 weight × 10))，两位小数。
 */
public record JudgmentResult(String orderId, Long callId, String status, int totalRules, int hitCount,
                             BigDecimal score, List<RuleJudge> results) {
}
