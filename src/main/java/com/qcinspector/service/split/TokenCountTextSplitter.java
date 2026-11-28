package com.qcinspector.service.split;

import org.springframework.ai.document.Document;
import org.springframework.ai.transformer.splitter.TokenTextSplitter;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * token：按 token 数切分，包装 Spring AI 自带的 TokenTextSplitter（cl100k_base 编码，纯本地计算）。
 * 适用于 embedding 模型按 token 计费的场景，对英文长文本更友好；中文按字符切分（recursive）通常更稳。
 */
@Component("token")
public class TokenCountTextSplitter implements TextSplittingStrategy {

    private final TokenTextSplitter delegate;

    public TokenCountTextSplitter(
            @Value("${qc.ingestion.token-chunk-size:800}") int chunkSizeTokens,
            @Value("${qc.ingestion.token-min-chunk-size:100}") int minChunkSizeTokens) {
        // 参数：目标 token 数 / 最小 token 数 / 最小字符数 / 最小行数 / 保留分隔符 / 句读标记（不可为空）
        this.delegate = new TokenTextSplitter(chunkSizeTokens, minChunkSizeTokens, 5, 100, true,
                List.of('。', '！', '？', '，', '；', '.', ',', '!', '?', ';'));
    }

    @Override
    public List<TextSplittingStrategy.SplitChunk> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        return delegate.apply(List.of(new Document(text))).stream()
                .map(Document::getText)
                .map(SplitChunk::of)
                .toList();
    }
}
