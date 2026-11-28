package com.qcinspector.api.dto;

import java.util.List;

/**
 * Excel 批量导入结果：行级成功/失败统计。
 */
public record ImportResult(
        int totalRows,
        int successCount,
        int failCount,
        List<RowFailure> failures,
        long durationMs
) {

    public record RowFailure(int row, String docId, String error) {
    }
}
