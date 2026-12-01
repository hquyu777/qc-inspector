package com.qcinspector.api.dto;

/**
 * 单个文件的导入结果（原 CallImportBatchResult 内嵌类型外移）。
 * orderId/objectKey 仅成功时有值，error 仅失败时有值。
 */
public record FileResult(String fileName, String status, String orderId, String objectKey, String error) {
}
