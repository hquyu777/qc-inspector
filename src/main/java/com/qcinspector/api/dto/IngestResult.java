package com.qcinspector.api.dto;

import java.util.List;

/**
 * 文档入库结果：清洗后字符数、分片数与各分片预览。
 */
public record IngestResult(
        String docId,
        int cleanedChars,
        int chunkCount,
        List<String> chunkPreviews
) {
}
