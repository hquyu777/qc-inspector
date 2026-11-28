package com.qcinspector.service.split;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * recursive：递归字符分片（Recursive Character Splitter），LangChain 同名策略的实现：
 * 按 自然段落 → 换行 → 中文句读 → 西文标点 → 空格 → 硬切 的优先级，
 * 逐级降级寻找自然边界，合并小片段至目标长度，相邻分片携带 overlap。
 * 对中文文本优于按 token 切分（TokenCountTextSplitter）。
 */
@Component("recursive")
public class RecursiveCharTextSplitter implements TextSplittingStrategy {

    /** 分隔符优先级：越靠前越优先，语义边界越完整 */
    private static final String[] SEPARATORS = {
            "\n\n", "\n", "。", "！", "？", "!", "?", "；", ";", "，", ",", " ", ""
    };

    private final int maxChunkSize;
    private final int overlap;

    public RecursiveCharTextSplitter(
            @Value("${qc.ingestion.chunk-size:500}") int maxChunkSize,
            @Value("${qc.ingestion.chunk-overlap:50}") int overlap) {
        if (maxChunkSize <= 0) {
            throw new IllegalArgumentException("maxChunkSize must be positive");
        }
        if (overlap < 0 || overlap >= maxChunkSize) {
            throw new IllegalArgumentException("overlap must be in [0, maxChunkSize)");
        }
        this.maxChunkSize = maxChunkSize;
        this.overlap = overlap;
    }

    @Override
    public List<SplitChunk> split(String text) {
        List<String> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> pieces = splitRecursively(text, 0);
        mergeIntoChunks(pieces, chunks);
        return chunks.stream().map(SplitChunk::of).toList();
    }

    /** 递归按分隔符切出长度 ≤ maxChunkSize 的原子片段（保留分隔符在片段尾部） */
    private List<String> splitRecursively(String text, int sepIndex) {
        if (text.length() <= maxChunkSize) {
            return List.of(text);
        }
        if (sepIndex >= SEPARATORS.length) {
            return hardSplit(text);
        }
        String sep = SEPARATORS[sepIndex];
        List<String> parts = splitKeepSeparator(text, sep);

        // 只有单个片段时（该分隔符未出现）降到下一级
        if (parts.size() == 1 && parts.get(0) == text) {
            return splitRecursively(text, sepIndex + 1);
        }

        List<String> out = new ArrayList<>();
        StringBuilder buf = new StringBuilder();
        for (String piece : parts) {
            String p = piece.stripTrailing();
            if (p.isEmpty()) {
                continue;
            }
            if (p.length() > maxChunkSize) {
                if (!buf.isEmpty()) {
                    out.add(buf.toString());
                    buf.setLength(0);
                }
                out.addAll(splitRecursively(p, sepIndex + 1));
            } else if (!buf.isEmpty() && buf.length() + p.length() > maxChunkSize) {
                out.add(buf.toString());
                buf.setLength(0);
                buf.append(p);
            } else {
                buf.append(p);
            }
        }
        if (!buf.isEmpty()) {
            out.add(buf.toString());
        }
        return out;
    }

    /** 硬切兜底：固定窗口切割，不做重叠 */
    private List<String> hardSplit(String text) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < text.length(); i += maxChunkSize) {
            out.add(text.substring(i, Math.min(i + maxChunkSize, text.length())));
        }
        return out;
    }

    /** 将原子片段贪心合并为分片，相邻分片尾部携带 overlap */
    private void mergeIntoChunks(List<String> pieces, List<String> chunks) {
        StringBuilder current = new StringBuilder();
        for (String piece : pieces) {
            String p = piece.strip();
            if (p.isEmpty()) {
                continue;
            }
            if (p.length() > maxChunkSize) {
                if (!current.isEmpty()) {
                    chunks.add(current.toString().strip());
                    current.setLength(0);
                }
                chunks.addAll(hardSplit(p));
                continue;
            }
            if (!current.isEmpty() && current.length() + p.length() > maxChunkSize) {
                chunks.add(current.toString().strip());
                String tail = tailWithBoundary(current.toString(), overlap);
                // 回填尾部放不下时收缩尾部（保持为前一分片的 suffix），确保新分片不超过上限
                if (!tail.isEmpty()) {
                    int allowed = maxChunkSize - p.length() - 1;
                    if (allowed < 0) {
                        tail = "";
                    } else if (tail.length() > allowed) {
                        tail = tail.substring(tail.length() - allowed);
                    }
                }
                current.setLength(0);
                current.append(tail);
            }
            if (!current.isEmpty() && !current.toString().endsWith("\n")) {
                current.append(' ');
            }
            current.append(p);
        }
        if (!current.isEmpty()) {
            chunks.add(current.toString().strip());
        }
        // 过滤空分片
        chunks.removeIf(String::isBlank);
    }

    /** 取尾部 overlap 长度，并尽量对齐到句子/词边界，避免语义断裂 */
    private String tailWithBoundary(String s, int overlap) {
        if (overlap <= 0 || s.length() <= overlap) {
            return "";
        }
        String tail = s.substring(s.length() - overlap);
        // 向后对齐到最近的句读或空白之后
        for (int i = 0; i < tail.length(); i++) {
            char c = tail.charAt(i);
            if (c == '。' || c == '！' || c == '？' || c == '；' || c == '，' || c == ',' || c == '\n' || c == ' ') {
                return tail.substring(i + 1);
            }
        }
        return tail;
    }

    /** 用 lookbehind 切分，保留分隔符在前一片段尾部 */
    private List<String> splitKeepSeparator(String text, String sep) {
        if (sep.isEmpty()) {
            return List.of(text);
        }
        String regex = "(?<=" + java.util.regex.Pattern.quote(sep) + ")";
        String[] arr = text.split(regex, -1);
        return List.of(arr);
    }
}
