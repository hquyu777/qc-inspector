package com.qcinspector.service.call;

/**
 * 对话轮次对象：一句话的四个解析维度。
 *
 * @param seq     全局序号，从 1 编号、永不重排（README 五步链路①的引用基准，
 *                qc_result.evidence 中的句号即此 seq）
 * @param role    角色名（营业员 / 顾客 / 坐席 / 客户…）
 * @param speaker 角色 + 编号（如 营业员1 / 顾客2），与原文字面一致
 * @param content 发言内容（续行已并回本句，不含说话人前缀）
 */
public record DialogueTurn(int seq, String role, String speaker, String content) {
}
