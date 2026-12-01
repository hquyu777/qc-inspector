package com.qcinspector.api.dto;

/**
 * Excel 批量导入的行级失败明细（原 ImportResult 内嵌类型外移）。
 */
public record RowFailure(int row, String docId, String error) {
}
