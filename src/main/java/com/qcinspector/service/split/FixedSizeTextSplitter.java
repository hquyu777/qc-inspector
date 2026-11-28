package com.qcinspector.service.split;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * fixed：固定窗口切分。按 chunkSize 滑窗切割，窗口间携带 overlap 字符。
 * 无语义边界感知，仅作为兜底策略。
 */
@Component("fixed")
public class FixedSizeTextSplitter implements TextSplittingStrategy {

    private final int chunkSize;
    private final int overlap;

    public FixedSizeTextSplitter(
            @Value("${qc.ingestion.chunk-size:500}") int chunkSize,
            @Value("${qc.ingestion.chunk-overlap:50}") int overlap) {
        if (chunkSize <= 0) {
            throw new IllegalArgumentException("chunkSize must be positive");
        }
        if (overlap < 0 || overlap >= chunkSize) {
            throw new IllegalArgumentException("overlap must be in [0, chunkSize)");
        }
        this.chunkSize = chunkSize;
        this.overlap = overlap;
    }

    @Override
    public List<SplitChunk> split(String text) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String t = text.strip();
        int step = chunkSize - overlap;
        for (int i = 0; i < t.length(); i += step) {
            chunks.add(t.substring(i, Math.min(i + chunkSize, t.length())));
            if (i + chunkSize >= t.length()) {
                break;
            }
        }
        return chunks.stream().map(SplitChunk::of).toList();
    }
}
