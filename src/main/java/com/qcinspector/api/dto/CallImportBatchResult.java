package com.qcinspector.api.dto;

import java.util.List;

/**
 * 受理单对话文件上传结果：文件级成功/失败统计（行级隔离，单个文件失败不影响其他文件）。
 * 文件级 status：IMPORTED 已导入 / DUPLICATE 内容重复跳过 / FAILED 失败（error 给出原因）。
 */
public record CallImportBatchResult(
        int totalFiles,
        int importedCount,
        int duplicateCount,
        int failCount,
        List<FileResult> files,
        long durationMs
) {

    /** 单个文件的导入结果：orderId/objectKey 仅成功时有值，error 仅失败时有值 */
    public record FileResult(String fileName, String status, String orderId, String objectKey, String error) {
    }
}
