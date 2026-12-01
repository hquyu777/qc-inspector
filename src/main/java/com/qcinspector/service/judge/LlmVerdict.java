package com.qcinspector.service.judge;

import java.util.List;

/**
 * LLM 结构化输出的中间解析结果（仅判定服务内部使用）。
 *
 * @param tokens 本次调用消耗 token（来自响应 usage，缺失为 0）
 * @param raw    模型原文预览（诊断用）
 */
record LlmVerdict(boolean hit, List<Integer> evidence, String reason, int tokens, String raw) {
}
