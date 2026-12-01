package com.qcinspector.service.excel;

import java.util.Map;

/**
 * Excel 解析结果行（原 ExcelDialogueParser 内嵌类型外移）。
 *
 * @param rowNumber 1-based Excel 行号（含表头偏移）
 * @param docId     表头「单号」列
 * @param text      表头「对话文本」列
 * @param metadata  其余非空列
 */
public record ParsedRow(int rowNumber, String docId, String text, Map<String, Object> metadata) {
}
