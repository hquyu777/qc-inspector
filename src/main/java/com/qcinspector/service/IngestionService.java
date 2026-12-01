package com.qcinspector.service;

import com.qcinspector.api.dto.ImportResult;
import com.qcinspector.api.dto.IngestResult;
import com.qcinspector.api.dto.RowFailure;
import com.qcinspector.service.clean.TextCleaningStrategy;
import com.qcinspector.service.excel.ExcelDialogueParser;
import com.qcinspector.service.excel.ParsedRow;
import com.qcinspector.service.split.SplitChunk;
import com.qcinspector.service.split.TextSplittingStrategy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 入库编排：清洗（策略）→ 分片（策略）→ 幂等入库。
 *
 * 策略选择：默认来自配置（qc.ingestion.cleaning-strategy / splitting-strategy），
 * 请求可按名覆盖（策略名 = 实现 bean 名）。
 *
 * 幂等策略（生产实践）：分片 id 稳定生成（确定性 UUID），PgVector 主键 upsert；
 * 入库前再按 docId 过滤删除旧分片，避免文档变短后残留旧分片。
 */
@Service
public class IngestionService {

    private static final Logger log = LoggerFactory.getLogger(IngestionService.class);
    private static final int PREVIEW_LENGTH = 80;

    private final VectorStore vectorStore;
    private final ExcelDialogueParser parser;
    private final Map<String, TextCleaningStrategy> cleaningStrategies;
    private final Map<String, TextSplittingStrategy> splittingStrategies;
    private final String defaultCleaningStrategy;
    private final String defaultSplittingStrategy;

    public IngestionService(VectorStore vectorStore,
                            Map<String, TextCleaningStrategy> cleaningStrategies,
                            Map<String, TextSplittingStrategy> splittingStrategies,
                            @Value("${qc.ingestion.cleaning-strategy:basic}") String defaultCleaningStrategy,
                            @Value("${qc.ingestion.splitting-strategy:recursive}") String defaultSplittingStrategy,
                            ExcelDialogueParser parser) {
        this.vectorStore = vectorStore;
        this.cleaningStrategies = cleaningStrategies;
        this.splittingStrategies = splittingStrategies;
        this.defaultCleaningStrategy = defaultCleaningStrategy;
        this.defaultSplittingStrategy = defaultSplittingStrategy;
        this.parser = parser;
        if (!cleaningStrategies.containsKey(defaultCleaningStrategy)) {
            throw new IllegalStateException("默认清洗策略不存在: " + defaultCleaningStrategy
                    + "，已注册: " + cleaningStrategies.keySet());
        }
        if (!splittingStrategies.containsKey(defaultSplittingStrategy)) {
            throw new IllegalStateException("默认分片策略不存在: " + defaultSplittingStrategy
                    + "，已注册: " + splittingStrategies.keySet());
        }
    }

    public IngestResult ingest(String docIdInput, String title, String text) {
        return ingest(docIdInput, title, text, Map.of(), null, null);
    }

    public IngestResult ingest(String docIdInput, String title, String text, Map<String, Object> extraMetadata) {
        return ingest(docIdInput, title, text, extraMetadata, null, null);
    }

    /** 完整入库入口：cleaningStrategy / splittingStrategy 为空时使用配置默认 */
    public IngestResult ingest(String docIdInput, String title, String text,
                               Map<String, Object> extraMetadata, String cleaningStrategy, String splittingStrategy) {
        TextCleaningStrategy cleaner = resolveCleaning(cleaningStrategy);
        TextSplittingStrategy splitter = resolveSplitting(splittingStrategy);

        String docId = resolveDocId(docIdInput);
        String cleaned = cleaner.clean(text);
        if (cleaned.isBlank()) {
            throw new IllegalArgumentException("清洗后内容为空，无可入库文本");
        }
        List<SplitChunk> chunks = splitter.split(cleaned);
        if (chunks.isEmpty()) {
            throw new IllegalArgumentException("分片结果为空");
        }

        // 幂等第一步：删除该 docId 的旧分片
        vectorStore.delete("docId == '" + docId + "'");

        Instant now = Instant.now();
        List<Document> documents = new ArrayList<>(chunks.size());
        List<String> previews = new ArrayList<>(chunks.size());
        for (int seq = 0; seq < chunks.size(); seq++) {
            // 确定性 UUID：同一 docId+seq 永远映射到同一主键 → PgVector upsert 覆盖，不产生重复
            String chunkId = UUID.nameUUIDFromBytes((docId + ":" + seq).getBytes(StandardCharsets.UTF_8)).toString();
            Map<String, Object> metadata = new HashMap<>();
            metadata.put("docId", docId);
            metadata.put("seq", seq);
            metadata.put("chunkCount", chunks.size());
            metadata.put("title", title == null ? "" : title);
            metadata.put("ingestedAt", now.toString());
            metadata.putAll(extraMetadata == null ? Map.of() : extraMetadata);
            // 策略级元数据（如对话的说话人角色）最后合并，分片特有信息优先
            metadata.putAll(chunks.get(seq).metadata());
            documents.add(new Document(chunkId, chunks.get(seq).content(), metadata));

            String chunk = chunks.get(seq).content();
            previews.add(chunk.length() <= PREVIEW_LENGTH ? chunk : chunk.substring(0, PREVIEW_LENGTH) + "...");
        }

        // 稳定 id：重复入库时 PgVector 按主键覆盖
        vectorStore.add(documents);

        log.info("docId={} ingested: cleanedChars={}, chunks={}, cleaning={}, splitting={}",
                docId, cleaned.length(), chunks.size(),
                strategyName(cleaner), strategyName(splitter));
        return new IngestResult(docId, cleaned.length(), chunks.size(), previews);
    }

    /**
     * Excel 批量导入：逐行入库（单号→docId，对话文本→text，其余列进 metadata）。
     * 行级错误不影响其他行。策略参数为空时使用配置默认。
     */
    public ImportResult importExcel(MultipartFile file, String cleaningStrategy, String splittingStrategy) {
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("请上传文件");
        }
        String name = file.getOriginalFilename() == null ? "" : file.getOriginalFilename().toLowerCase();
        if (!name.endsWith(".xlsx") && !name.endsWith(".xls")) {
            throw new IllegalArgumentException("仅支持 .xlsx / .xls 文件");
        }

        long start = System.currentTimeMillis();
        List<ParsedRow> rows;
        try {
            rows = parser.parse(file.getInputStream());
        } catch (IOException e) {
            throw new IllegalArgumentException("文件解析失败: " + e.getMessage());
        }

        List<RowFailure> failures = new ArrayList<>();
        int success = 0;
        for (ParsedRow row : rows) {
            try {
                if (row.docId().isEmpty()) {
                    throw new IllegalArgumentException("单号为空");
                }
                ingest(row.docId(), null, row.text(), row.metadata(), cleaningStrategy, splittingStrategy);
                success++;
            } catch (IllegalArgumentException e) {
                failures.add(new RowFailure(row.rowNumber(), row.docId(), e.getMessage()));
                log.warn("row={} docId={} import failed: {}", row.rowNumber(), row.docId(), e.getMessage());
            }
        }
        long duration = System.currentTimeMillis() - start;
        log.info("excel import done: total={}, success={}, fail={}, durationMs={}",
                rows.size(), success, failures.size(), duration);
        return new ImportResult(rows.size(), success, failures.size(), failures, duration);
    }

    public void deleteByDocId(String docId) {
        String id = resolveDocId(docId);
        vectorStore.delete("docId == '" + id + "'");
        log.info("docId={} chunks deleted", id);
    }

    private TextCleaningStrategy resolveCleaning(String name) {
        if (name == null || name.isBlank()) {
            return cleaningStrategies.get(defaultCleaningStrategy);
        }
        TextCleaningStrategy strategy = cleaningStrategies.get(name.trim());
        if (strategy == null) {
            throw new IllegalArgumentException("未知清洗策略: " + name + "，可选: " + cleaningStrategies.keySet());
        }
        return strategy;
    }

    private TextSplittingStrategy resolveSplitting(String name) {
        if (name == null || name.isBlank()) {
            return splittingStrategies.get(defaultSplittingStrategy);
        }
        TextSplittingStrategy strategy = splittingStrategies.get(name.trim());
        if (strategy == null) {
            throw new IllegalArgumentException("未知分片策略: " + name + "，可选: " + splittingStrategies.keySet());
        }
        return strategy;
    }

    /** 反查策略名，用于日志 */
    private String strategyName(Object strategy) {
        return cleaningStrategies.containsValue(strategy)
                ? keyOf(cleaningStrategies, strategy)
                : keyOf(splittingStrategies, strategy);
    }

    private String keyOf(Map<String, ?> map, Object value) {
        return map.entrySet().stream().filter(e -> e.getValue() == value)
                .map(Map.Entry::getKey).findFirst().orElse("unknown");
    }

    private String resolveDocId(String input) {
        String docId = (input == null || input.isBlank()) ? UUID.randomUUID().toString() : input.trim();
        if (!docId.matches("[A-Za-z0-9._-]{1,100}")) {
            throw new IllegalArgumentException("docId 仅允许字母数字与 -_.，最长 100 字符");
        }
        return docId;
    }
}
