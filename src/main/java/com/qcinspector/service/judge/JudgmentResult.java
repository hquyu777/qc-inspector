package com.qcinspector.service.judge;

import java.math.BigDecimal;
import java.util.List;

/**
 * 判定结果/状态：判定为异步任务——POST 触发后 status=JUDGING（results 为空），
 * 完成后 status=DONE 且带明细与汇总（results 从 qc_result 落库数据读取），失败 status=FAILED。
 * callId 为 qc_call.id；hitCount 为命中规则数；score = max(0, 100 - Σ(命中规则 weight × 10))，两位小数。
 */
public record JudgmentResult(String orderId, Long callId, String status, int totalRules, int hitCount,
                             BigDecimal score, List<RuleJudge> results) {
}
