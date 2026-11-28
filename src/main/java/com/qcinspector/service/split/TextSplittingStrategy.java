package com.qcinspector.service.split;

import java.util.List;
import java.util.Map;

/**
 * 分片策略接口。实现类以 bean 名作为策略名注册，运行时按名选择：
 * <ul>
 *   <li>{@code recursive} —— RecursiveCharTextSplitter，递归字符分片（段落→句子→词降级 + overlap），中文场景默认</li>
 *   <li>{@code token}     —— TokenCountTextSplitter，按 token 数切分（包装 Spring AI TokenTextSplitter，cl100k_base）</li>
 *   <li>{@code fixed}     —— FixedSizeTextSplitter，固定窗口切分（无语义边界感知，兜底用）</li>
 *   <li>{@code dialogue}  —— DialogueTextSplitter，对话按行切分并解析说话人角色入 metadata（质检场景）</li>
 * </ul>
 * 通过 {@code qc.ingestion.splitting-strategy} 配置默认值，请求可按名覆盖。
 */
public interface TextSplittingStrategy {

    /**
     * 将文本切分为分片（不返回 null，空输入返回空列表）。
     * 每个分片可携带策略自身的元数据（如对话的说话人角色），入库时与文档级 metadata 合并。
     */
    List<SplitChunk> split(String text);

    /** 分片内容 + 策略级元数据 */
    record SplitChunk(String content, Map<String, Object> metadata) {

        public static SplitChunk of(String content) {
            return new SplitChunk(content, Map.of());
        }

        public static SplitChunk of(String content, Map<String, Object> metadata) {
            return new SplitChunk(content, metadata == null ? Map.of() : metadata);
        }
    }
}
