package com.qcinspector.service.call;

import java.util.List;

/**
 * 新版对话文件解析结果（原 DialogueFileParser 内嵌类型外移）：header 元数据 + 对话行 + 实算统计。
 *
 * @param orderId            单号 → qc_call.order_id
 * @param type               类型（规范/扩展单…）→ 表无对应列，随原文件留存
 * @param businessCategory   业务分类（个人/政企…）→ 表无对应列，随原文件留存
 * @param businessScenario   业务场景 → qc_call.business_type
 * @param declaredDuration   预计录音时长原文 → 表无对应列，随原文件留存
 * @param declaredTurnCount  文件头「对话轮次」声明值
 * @param declaredCharCount  文件头「字数」声明值
 * @param dialogue           对话行（角色已归一化为 营业员/用户）
 * @param turnCount          实算：对话行数
 * @param charCount          实算：对话行字符数总和（含说话人前缀）
 */
public record ParsedCall(
        String orderId,
        String type,
        String businessCategory,
        String businessScenario,
        String declaredDuration,
        Integer declaredTurnCount,
        Integer declaredCharCount,
        List<DialogueLine> dialogue,
        int turnCount,
        int charCount
) {
}
