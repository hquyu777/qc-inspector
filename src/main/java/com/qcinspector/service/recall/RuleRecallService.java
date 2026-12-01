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
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 规则召回工作流（README 五步链路②③）：
 * 录音切片（orderId → MinIO 原文 → 轮次集合）→ 轮次批量向量化 →
 * 规则级聚合判定 → 已召回规则的句子级明细 → 并入必检规则。
 *
 * 聚合判定（抑制句子×样例多重比较的假阳性）：
 *   maxSim ≥ strong-similarity                          单句强命中，直接召回
 *   maxSim ≥ support-similarity 且 support ≥ support-count  弱命中需 ≥2 句独立佐证
 * 其中 maxSim = 规则内全部样例 × 全部对话句相似度最大值；
 * support = 相似度达标的「不同对话句」数（按句去重，一句撞多条样例只算一份证据）。
 *
 * 性能约定（README 链路②）：批量向量化、两条 SQL（聚合 + 明细）完成，不逐句查库。
 * 召回只比对营业员话语（exclude-roles 之外的角色，标准角色见 DialogueRoles）：质检规则约束营业员行为，
 * 用户话术不参与比对；被过滤轮次的 seq 保持全局原编号（永不重排），命中的 seq 仍可与全文对齐。
 */
@Service
public class RuleRecallService {

    private static final Logger log = LoggerFactory.getLogger(RuleRecallService.class);

    /** 对话内容与内容串之间的分隔符：控制字符，正文中不会出现（| 已被向量字面量占用） */
    private static final String CONTENT_SEP = "\u001F";

    private final DialogueTurnParser turnParser;
    private final EmbeddingModel embeddingModel;
    private final QcSampleMapper sampleMapper;
    private final QcRuleMapper ruleMapper;
    private final int embedBatchSize;
    private final Set<String> excludeRoles;
    private final double strongSimilarity;
    private final double supportSimilarity;
    private final int supportCount;

    public RuleRecallService(DialogueTurnParser turnParser,
                             EmbeddingModel embeddingModel,
                             QcSampleMapper sampleMapper,
                             QcRuleMapper ruleMapper,
                             @Value("${qc.recall.embed-batch-size:64}") int embedBatchSize,
                             @Value("${qc.recall.exclude-roles:用户}") String excludeRoles,
                             @Value("${qc.recall.aggregation.strong-similarity:0.88}") double strongSimilarity,
                             @Value("${qc.recall.aggregation.support-similarity:0.70}") double supportSimilarity,
                             @Value("${qc.recall.aggregation.support-count:2}") int supportCount) {
        this.turnParser = turnParser;
        this.embeddingModel = embeddingModel;
        this.sampleMapper = sampleMapper;
        this.ruleMapper = ruleMapper;
        this.embedBatchSize = embedBatchSize;
        this.excludeRoles = Arrays.stream(excludeRoles.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toUnmodifiableSet());
        this.strongSimilarity = strongSimilarity;
        this.supportSimilarity = supportSimilarity;
        this.supportCount = supportCount;
    }

    /**
     * 检索召回：返回该受理单对话的规则级聚合召回结果。
     *
     * @param orderId 受理单号（qc_call.order_id）
     * @return 召回结果；无对话轮次或无命中时返回空集合
     */
    public RecallResult recallRules(String orderId) {
        // ① 切片：qc_call → MinIO 原文 → 轮次集合
        List<DialogueTurn> turns = turnParser.parseByOrderId(orderId);
        if (turns.isEmpty()) {
            log.warn("orderId={} 无对话轮次，返回空召回结果", orderId);
            return new RecallResult(List.of(), List.of(), List.of());
        }

        // ①.5 只用营业员话语召回：规则约束营业员行为，用户话语不参与比对（seq 保持全局原编号）
        List<DialogueTurn> recallTurns = turns.stream()
                .filter(turn -> !excludeRoles.contains(turn.role()))
                .toList();
        if (recallTurns.isEmpty()) {
            log.warn("orderId={} 共 {} 轮全部为用户话语，无营业员话语可召回，返回空召回结果",
                    orderId, turns.size());
            return new RecallResult(List.of(), List.of(), List.of());
        }

        // ② 批量向量化：内容去重（保序），同一句话只调一次 embedding；
        //    同时记录「内容 → seq 列表」，命中后按 seq 展开还原每一条明细
        Map<String, List<Integer>> seqByContent = new LinkedHashMap<>();
        for (DialogueTurn turn : recallTurns) {
            if (turn.content() == null || turn.content().isBlank()) {
                continue;
            }
            seqByContent.computeIfAbsent(turn.content(), k -> new ArrayList<>()).add(turn.seq());
        }
        if (seqByContent.isEmpty()) {
            log.warn("orderId={} 对话内容均为空，返回空召回结果", orderId);
            return new RecallResult(List.of(), List.of(), List.of());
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

        // ③ 规则级聚合：候选池（sim ≥ supportSim）内按规则聚合 (maxSim, support)，判定在 Java 侧
        List<RuleRecallStatRow> statRows = sampleMapper.selectRuleStats(
                String.join("|", literals), String.join(CONTENT_SEP, contents), CONTENT_SEP, supportSimilarity);
        List<RuleRecallStat> ruleStats = statRows.stream()
                .map(row -> {
                    boolean strong = row.maxSim() >= strongSimilarity;
                    boolean supported = row.maxSim() >= supportSimilarity && row.support() >= supportCount;
                    boolean recalled = strong || supported;
                    String reason = strong ? "STRONG" : (supported ? "SUPPORTED" : null);
                    return new RuleRecallStat(row.ruleCode(), round4(row.maxSim()), row.support(), recalled, reason);
                })
                .toList();
        List<String> recalledCodes = ruleStats.stream()
                .filter(RuleRecallStat::recalled)
                .map(RuleRecallStat::ruleCode)
                .sorted()
                .toList();

        // ④ 句子级明细：只取已召回规则（sim ≥ supportSim，降序），按 内容→seq 展开还原每次出现
        List<RecallMatchRow> rows = recalledCodes.isEmpty()
                ? List.of()
                : sampleMapper.selectMatchDetails(String.join("|", literals),
                        String.join(CONTENT_SEP, contents), CONTENT_SEP,
                        String.join(",", recalledCodes), supportSimilarity);
        List<RecallMatch> matches = rows.stream()
                .flatMap(row -> seqByContent.getOrDefault(row.hitContent(), List.<Integer>of()).stream()
                        .map(seq -> new RecallMatch(row.ruleCode(), seq, row.hitContent(), row.sampleContent(),
                                round4(row.similarity()))))
                .toList();

        // ⑤ 必检规则并入：always_check=true 每单必判、不依赖检索召回，直接全量拉取进候选集
        List<String> alwaysCheckCodes = ruleMapper.selectAlwaysCheckCodes();
        List<String> ruleCodes = Stream.concat(recalledCodes.stream(), alwaysCheckCodes.stream())
                .distinct().sorted().toList();

        log.info("orderId={} 规则召回完成：全 {} 轮（营业员 {} 轮参与比对，去重 {} 句）→ 候选池 {} 规则、召回 {}、必检 {}，候选集 {}",
                orderId, turns.size(), recallTurns.size(), literals.size(),
                ruleStats.size(), recalledCodes, alwaysCheckCodes, ruleCodes);
        return new RecallResult(ruleCodes, matches, ruleStats);
    }

    /** 相似度保留 4 位小数 */
    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }
}
