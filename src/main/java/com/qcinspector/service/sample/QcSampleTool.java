package com.qcinspector.service.sample;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.qcinspector.entity.QcSample;
import com.qcinspector.mapper.QcSampleMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * qc_sample 知识表维护工具（两个独立能力，供手动触发或后续编排调用）：
 *  1. {@link #fillContentHash()} —— 为未计算哈希的样例补算 content_hash
 *  2. {@link #vectorizePending()} —— 为 embedding 为空的样例批量向量化
 *
 * 设计约定：
 *  - 哈希口径与入库 SQL 完全一致：encode(sha256(convert_to(txt,'UTF8')),'hex')
 *    = UTF-8 字节的 SHA-256 摘要的小写十六进制（64 字符）
 *  - 两操作均按行提交、重跑幂等：查询条件天然过滤已处理行，失败不影响已完成行
 *  - 唯一索引 uk_sample_rule_hash(rule_code, content_hash) 冲突时跳过并告警，
 *    与入库 SQL 的 ON CONFLICT DO NOTHING 口径一致
 *  - embedding（vector(1024)）不进实体，统一经 setSql CAST 写入（MP 无 pgvector 映射）
 */
@Component
public class QcSampleTool {

    private static final Logger log = LoggerFactory.getLogger(QcSampleTool.class);

    private final QcSampleMapper sampleMapper;
    private final EmbeddingModel embeddingModel;
    private final int embedBatchSize;

    public QcSampleTool(QcSampleMapper sampleMapper,
                        EmbeddingModel embeddingModel,
                        @Value("${qc.sample.embed-batch-size:16}") int embedBatchSize) {
        this.sampleMapper = sampleMapper;
        this.embeddingModel = embeddingModel;
        this.embedBatchSize = embedBatchSize;
    }

    /** 待处理样例行：id + content */
    private record PendingSample(long id, String content) {}

    /**
     * content_hash 计算，与入库 SQL 的 encode(sha256(convert_to(txt,'UTF8')),'hex') 逐字节一致：
     * UTF-8 字节 → SHA-256 → 小写 hex（恒 64 字符）。
     * 公开为静态方法，供后续样例入库等路径复用，保证全链路哈希口径唯一。
     */
    public static String contentHash(String content) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(content.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", e);
        }
    }

    /**
     * 为未计算哈希的样例补算 content_hash（content_hash 为 NULL 或空白视为未计算）。
     * 逐行更新：撞 uk_sample_rule_hash 唯一索引（同规则已有同内容样例）则跳过该行，不中断整体。
     *
     * @return 成功补算的行数
     */
    public int fillContentHash() {
        List<QcSample> rows = sampleMapper.selectList(new LambdaQueryWrapper<QcSample>()
                .isNull(QcSample::getContentHash)
                .or().apply("trim(content_hash) = ''"));
        int updated = 0;
        for (QcSample row : rows) {
            String content = row.getContent();
            if (content == null || content.isBlank()) {
                log.warn("qc_sample id={} content 为空，无法计算哈希，跳过", row.getId());
                continue;
            }
            try {
                QcSample patch = new QcSample();
                patch.setId(row.getId());
                patch.setContentHash(contentHash(content));
                sampleMapper.updateById(patch);   // 非 null 字段才进 SET，只更新 content_hash
                updated++;
            } catch (DuplicateKeyException e) {
                log.warn("qc_sample id={} 补算 content_hash 时与现有样例重复(rule_code+content_hash)，跳过", row.getId());
            }
        }
        log.info("content_hash 补算完成：待处理 {} 行，补算 {} 行，跳过 {} 行",
                rows.size(), updated, rows.size() - updated);
        return updated;
    }

    /**
     * 为 embedding 为空的样例批量向量化（调用 OpenAI 兼容 embedding 接口，模型/维度见 application.yml）。
     * 按 embed-batch-size 分批调用接口，向量以 '[v1,v2,...]' 字面量经 CAST(? AS vector) 写入，
     * 维度须与表列 vector(1024) 一致。
     *
     * @return 成功写入向量的行数
     */
    public int vectorizePending() {
        List<QcSample> rows = sampleMapper.selectList(
                new LambdaQueryWrapper<QcSample>().apply("embedding IS NULL"));
        List<PendingSample> pending = new ArrayList<>(rows.size());
        for (QcSample row : rows) {
            if (row.getContent() == null || row.getContent().isBlank()) {
                log.warn("qc_sample id={} content 为空，无法向量化，跳过", row.getId());
                continue;
            }
            pending.add(new PendingSample(row.getId(), row.getContent()));
        }

        int updated = 0;
        for (int from = 0; from < pending.size(); from += embedBatchSize) {
            List<PendingSample> batch =
                    pending.subList(from, Math.min(from + embedBatchSize, pending.size()));
            List<String> texts = batch.stream().map(PendingSample::content).toList();
            List<float[]> vectors = embeddingModel.embed(texts);
            if (vectors.size() != batch.size()) {
                throw new IllegalStateException(
                        "embedding 接口返回数量与请求不一致：expect=" + batch.size() + ", actual=" + vectors.size());
            }
            for (int i = 0; i < batch.size(); i++) {
                sampleMapper.update(null, new LambdaUpdateWrapper<QcSample>()
                        .setSql("embedding = CAST({0} AS vector)", toPgVectorLiteral(vectors.get(i)))
                        .eq(QcSample::getId, batch.get(i).id()));
            }
            updated += batch.size();
            log.debug("向量化批次完成：{}/{}", updated, pending.size());
        }
        log.info("qc_sample 向量化完成：待处理 {} 行，写入 {} 行", rows.size(), updated);
        return updated;
    }

    /**
     * float[] → pgvector 字面量 '[v1,v2,...]'（pgvector 以 float4 存储，文本入参经 I/O 转换写入）。
     * 公开为静态方法：样例写入与对话轮次检索比对共用，保证全链路向量字面量口径唯一。
     */
    public static String toPgVectorLiteral(float[] vector) {
        StringBuilder sb = new StringBuilder(vector.length * 12).append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        return sb.append(']').toString();
    }
}
