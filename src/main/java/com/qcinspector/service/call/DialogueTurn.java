package com.qcinspector.service.call;

/**
 * 对话轮次对象：一句话的四个解析维度。角色全局规范为「营业员 / 用户」两种（见 DialogueRoles）。
 *
 * @param seq     全局序号，从 1 编号、永不重排（README 五步链路①的引用基准，
 *                qc_result.evidence 中的句号即此 seq）
 * @param role    标准角色名（营业员 / 用户）
 * @param speaker 角色 + 编号（如 营业员1 / 用户2），与原文写法归一化后一致
 * @param content 发言内容（续行已并回本句，不含说话人前缀）
 */
public record DialogueTurn(int seq, String role, String speaker, String content) {
}
