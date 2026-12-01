package com.qcinspector.service.split;

import java.util.Map;

/**
 * 分片内容 + 策略级元数据（原 TextSplittingStrategy 内嵌类型外移）。
 * 策略实现以 {@code SplitChunk.of(...)} 构造，metadata 可携带策略特有信息（如说话人角色）。
 */
public record SplitChunk(String content, Map<String, Object> metadata) {

    public static SplitChunk of(String content) {
        return new SplitChunk(content, Map.of());
    }

    public static SplitChunk of(String content, Map<String, Object> metadata) {
        return new SplitChunk(content, metadata == null ? Map.of() : metadata);
    }
}
