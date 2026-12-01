package com.qcinspector.service.call;

/**
 * 单文件导入结果（原 CallImportService 内嵌类型外移）。status: IMPORTED 已导入 / DUPLICATE 内容重复跳过。
 */
public record CallImportResult(
        String status,
        String orderId,
        String objectKey,
        long fileSize,
        int charCount,
        int turnCount,
        String message
) {

    public static CallImportResult imported(String orderId, String objectKey, long fileSize, int charCount, int turnCount) {
        return new CallImportResult("IMPORTED", orderId, objectKey, fileSize, charCount, turnCount, null);
    }

    public static CallImportResult duplicate(String orderId, String objectKey, String message) {
        return new CallImportResult("DUPLICATE", orderId, objectKey, 0, 0, 0, message);
    }
}
