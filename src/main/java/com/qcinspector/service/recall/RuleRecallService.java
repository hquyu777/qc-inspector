package com.qcinspector.service.recall;

import com.qcinspector.mapper.QcRuleMapper;
import com.qcinspector.mapper.QcSampleMapper;
import com.qcinspector.service.call.DialogueTurn;
import com.qcinspector.service.call.DialogueTurnParser;
import com.qcinspector.service.sample.QcSampleTool;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 规则召回工作流（README 五步链路②③）：
 * 录音切片（orderId → MinIO 原文 → 轮次集合）→ 轮次批量向量化 →
 * 与样例库样例句做余弦相似度比对 → 输出命中明细（对话句 + 样例句 + 相似度）与涉及规则编号。
 *
 * 性能约定（README 链路②）：批量向量化、一次 SQL 完成比对，不逐句查库。
 * 样例库 < 1000 条时顺序比对即可（schema.sql 附注），暂无向量索引压力。
 */
@Service
public class RuleRecallService {

    private static final Logger log = LoggerFactory.getLogger(RuleRecallService.class);

    /** 召回结果：候选规则编号（向量召回 ∪ 必检规则，去重排序）+ 逐条命中明细（对话句/样例句/相似度），明细按相似度降序 */
    public record RecallResult(List<String> ruleCodes, List<RecallMatch> matches) {}

    /** 对话内容与内容串之间的分隔符：控制字符，正文中不会出现（| 已被向量字面量占用） */
    private static final String CONTENT_SEP = "\u001F";

    private final DialogueTurnParser turnParser;
    private final EmbeddingModel embeddingModel;
    private final QcSampleMapper sampleMapper;
    private final QcRuleMapper ruleMapper;
    private final int embedBatchSize;
    private final double similarityThreshold;

    public RuleRecallService(DialogueTurnParser turnParser,
                             EmbeddingModel embeddingModel,
                             QcSampleMapper sampleMapper,
                             QcRuleMapper ruleMapper,
                             @Value("${qc.recall.embed-batch-size:16}") int embedBatchSize,
                             @Value("${qc.recall.similarity-threshold:0.5}") double similarityThreshold) {
        this.turnParser = turnParser;
        this.embeddingModel = embeddingModel;
        this.sampleMapper = sampleMapper;
        this.ruleMapper = ruleMapper;
        this.embedBatchSize = embedBatchSize;
        this.similarityThreshold = similarityThreshold;
    }

    /**
     * 检索召回：返回该受理单对话与样例库的命中明细及涉及的规则编号集合（去重、仅启用规则）。
     *
     * @param orderId 受理单号（qc_call.order_id）
     * @return 召回结果；无对话轮次或无命中时返回空集合
     */
    public RecallResult recallRules(String orderId) {
        // ① 切片：qc_call → MinIO 原文 → 轮次集合
        List<DialogueTurn> turns = turnParser.parseByOrderId(orderId);
        if (turns.isEmpty()) {
            log.warn("orderId={} 无对话轮次，返回空召回结果", orderId);
            return new RecallResult(List.of(), List.of());
        }

        // ② 批量向量化：内容去重（保序），同一句话只调一次 embedding；
        //    同时记录「内容 → seq 列表」，命中后按 seq 展开还原每一条明细
        Map<String, List<Integer>> seqByContent = new LinkedHashMap<>();
        for (DialogueTurn turn : turns) {
            if (turn.content() == null || turn.content().isBlank()) {
                continue;
            }
            seqByContent.computeIfAbsent(turn.content(), k -> new ArrayList<>()).add(turn.seq());
        }
        if (seqByContent.isEmpty()) {
            log.warn("orderId={} 对话内容均为空，返回空召回结果", orderId);
            return new RecallResult(List.of(), List.of());
        }
        List<String> contents = new ArrayList<>(seqByContent.keySet());
        List<String> literals = new ArrayList<>(contents.size());
        for (int from = 0; from < contents.size(); from += embedBatchSize) {
            List<String> batch = contents.subList(from, Math.min(from + embedBatchSize, contents.size()));
            List<float[]> vectors = embeddingModel.embed(batch);
            if (vectors.size() != batch.size()) {
                throw new IllegalStateException(
                        "embedding 接口返回数量与请求不一致：expect=" + batch.size() + ", actual=" + vectors.size());
            }
            for (float[] vector : vectors) {
                literals.add(QcSampleTool.toPgVectorLiteral(vector));
            }
        }
        if (literals.size() != contents.size()) {
            // 双数组 unnest 按下标 zip 对齐的前提：句内容与向量必须一一对应
            throw new IllegalStateException("向量数量与句子数量不一致，无法对齐比对");
        }

        // ③ 向量比对：余弦相似度 > threshold ⇔ 余弦距离 < 1 - threshold（pgvector <=> 为余弦距离）
        double distanceLimit = 1.0 - similarityThreshold;
        List<RecallMatchRow> rows = sampleMapper.selectRecallMatches(
                String.join("|", literals), String.join(CONTENT_SEP, contents), CONTENT_SEP, distanceLimit);
        // SQL 返回的是「去重内容 × 样例」的投影（不含 seq）；按 内容→seq 展开，同一内容多次出现各出一条明细
        List<RecallMatch> matches = rows.stream()
                .flatMap(row -> seqByContent.getOrDefault(row.hitContent(), List.<Integer>of()).stream()
                        .map(seq -> new RecallMatch(row.ruleCode(), seq, row.hitContent(), row.sampleContent(),
                                Math.round(row.similarity() * 10000.0) / 10000.0)))
                .toList();

        // ④ 必检规则并入：always_check=true 每单必判、不依赖检索召回，直接全量拉取进候选集
        List<String> alwaysCheckCodes = ruleMapper.selectAlwaysCheckCodes();
        List<String> ruleCodes = java.util.stream.Stream.concat(matches.stream().map(RecallMatch::ruleCode),
                        alwaysCheckCodes.stream())
                .distinct().sorted().toList();

        log.info("orderId={} 规则召回完成：{} 轮对话（去重 {} 句）→ {} 条命中、必检规则 {}，候选集 {}",
                orderId, turns.size(), literals.size(), matches.size(), alwaysCheckCodes, ruleCodes);
        return new RecallResult(ruleCodes, matches);
    }
}
