package com.qcinspector.service.judge;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.qcinspector.entity.QcCall;
import com.qcinspector.entity.QcResult;
import com.qcinspector.entity.QcRule;
import com.qcinspector.mapper.QcCallMapper;
import com.qcinspector.mapper.QcResultMapper;
import com.qcinspector.mapper.QcRuleMapper;
import com.qcinspector.service.call.DialogueTurn;
import com.qcinspector.service.call.DialogueTurnParser;
import com.qcinspector.service.recall.RecallMatch;
import com.qcinspector.service.recall.RecallResult;
import com.qcinspector.service.recall.RuleRecallService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 规则判定工作流（README 五步链路④⑤）：规则召回 → 按策略分流判定 → 结构化输出 + 机械校验 → 结果落库。
 *
 * 策略分流（qc_rule.strategy）：
 *  - KEYWORD_ONLY 纯关键词精确匹配，不调模型（0 token）：
 *      · PRECISE（位置固定，如开场/送别）：关键词须出现在首尾各 precise-window 轮的营业员话语中，未出现即命中
 *      · APPEAR（说了某类话，如禁语）：任一营业员话语出现关键词即命中
 *  - WINDOW_ONLY 向量召回证据窗口交 LLM 确认：以召回命中的对话句为种子，扩 ±context-window 轮
 *    组成证据窗口（最多 max-windows 个），LLM 按判定口径确认并给出依据句；无种子句直接 MISS（0 token）
 *  - LLM_ONLY 对话全文交 LLM 判定（judge_prompt 作为 system prompt）
 *
 * 结构化输出与校验（README ⑤）：LLM 只允许输出 {"hit","evidence","reason"} JSON；
 * evidence 仅接受所提供范围内的 seq，越界剔除，剔除后为空且 hit=true 的降级 UNKNOWN（不直接判 MISS）。
 * 单规则判定异常不影响其他规则（该规则降级 UNKNOWN）。
 *
 * 结果落库：明细写入 qc_result（重判覆盖：先删后插，事务内），并回写 qc_call 汇总
 * （status=DONE、hit_count、score= max(0, 100 - Σ(命中规则 weight × 10))、judged_at）；
 * 落库失败置 qc_call=FAILED(error_msg) 后抛出。
 *
 * 执行模型（判定为分钟级长流程，不能占用 HTTP 请求线程——客户端断开会中断线程导致全部 UNKNOWN）：
 *  - {@link #startJudgeAsync(String)}：POST 触发，状态置 JUDGING 后立即返回，后台线程执行判定
 *  - {@link #getJudgment(String)}：GET 查询，判定中 status=JUDGING，完成读取 qc_result 落库明细
 *  - running 内存标记防同一单号重复触发（应用重启自动清空，可通过重新 POST 恢复）
 */
@Service
public class RuleJudgeService {

    private static final Logger log = LoggerFactory.getLogger(RuleJudgeService.class);

    private static final String VERDICT_HIT = "HIT";
    private static final String VERDICT_MISS = "MISS";
    private static final String VERDICT_UNKNOWN = "UNKNOWN";

    private static final String PATH_KEYWORD = "KEYWORD";
    private static final String PATH_LLM = "LLM";
    private static final String PATH_UNKNOWN = "UNKNOWN";

    private final RuleRecallService ruleRecallService;
    private final DialogueTurnParser turnParser;
    private final QcRuleMapper ruleMapper;
    private final QcCallMapper callMapper;
    private final QcResultMapper resultMapper;
    private final TransactionTemplate transactionTemplate;
    private final ChatClient chatClient;
    private final ObjectMapper objectMapper;
    private final int preciseWindow;
    private final int contextWindow;
    private final int maxWindows;

    /** 正在判定的受理单（内存标记，防同一单号重复触发；应用重启自动清空） */
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    /** 判定后台线程池（IO 密集，固定 2 线程守护线程） */
    private final ExecutorService judgeExecutor = Executors.newFixedThreadPool(2, task -> {
        Thread t = new Thread(task, "rule-judge");
        t.setDaemon(true);
        return t;
    });

    public RuleJudgeService(RuleRecallService ruleRecallService,
                            DialogueTurnParser turnParser,
                            QcRuleMapper ruleMapper,
                            QcCallMapper callMapper,
                            QcResultMapper resultMapper,
                            TransactionTemplate transactionTemplate,
                            ChatClient.Builder chatClientBuilder,
                            ObjectMapper objectMapper,
                            @Value("${qc.judge.precise-window:3}") int preciseWindow,
                            @Value("${qc.judge.context-window:3}") int contextWindow,
                            @Value("${qc.judge.max-windows:6}") int maxWindows) {
        this.ruleRecallService = ruleRecallService;
        this.turnParser = turnParser;
        this.ruleMapper = ruleMapper;
        this.callMapper = callMapper;
        this.resultMapper = resultMapper;
        this.transactionTemplate = transactionTemplate;
        this.chatClient = chatClientBuilder.build();
        this.objectMapper = objectMapper;
        this.preciseWindow = preciseWindow;
        this.contextWindow = contextWindow;
        this.maxWindows = maxWindows;
    }

    /**
     * 判定入口：规则召回 → 载入候选规则配置 → 按策略逐条判定 → 明细落库 + 汇总回写。
     *
     * @param orderId 受理单号（qc_call.order_id）
     * @return 判定结果（按规则编号排序，含 callId / hitCount / score 汇总）
     */
    public JudgmentResult judge(String orderId) {
        // ① 载入全文（营业员 + 用户，角色已归一化；LLM 判定需要完整上下文）
        List<DialogueTurn> turns = turnParser.parseByOrderId(orderId);
        if (turns.isEmpty()) {
            throw new IllegalArgumentException("受理单无对话轮次: " + orderId);
        }
        QcCall call = callMapper.selectOne(new LambdaQueryWrapper<QcCall>().eq(QcCall::getOrderId, orderId));
        if (call == null) {
            throw new IllegalArgumentException("受理单不存在: " + orderId);
        }

        // ② 规则召回（向量聚合召回 ∪ 必检规则）；召回命中句同时作为 WINDOW_ONLY 的证据窗口种子
        RecallResult recall = ruleRecallService.recallRules(orderId);
        Map<String, List<Integer>> seedSeqsByRule = new HashMap<>();
        for (RecallMatch match : recall.matches()) {
            seedSeqsByRule.computeIfAbsent(match.ruleCode(), k -> new ArrayList<>()).add(match.seq());
        }
        List<String> codes = recall.ruleCodes();
        if (codes.isEmpty()) {
            log.info("orderId={} 召回结果为空，无规则可判定", orderId);
            persistResults(orderId, call.getId(), List.<RuleJudge>of(), List.<QcRule>of());   // 置 DONE（0 命中、满分）
            return new JudgmentResult(orderId, call.getId(), "DONE", 0, 0, BigDecimal.ZERO, List.of());
        }

        // ③ 载入候选规则配置（启用 + 未删除；MP 全局逻辑删除自动过滤）
        List<QcRule> rules = ruleMapper.selectList(new LambdaQueryWrapper<QcRule>()
                .in(QcRule::getCode, codes)
                .eq(QcRule::getEnabled, true)
                .orderByAsc(QcRule::getCode));

        // ④ 按策略逐条判定（单规则异常降级 UNKNOWN，不中断整体）
        List<RuleJudge> results = new ArrayList<>(rules.size());
        for (QcRule rule : rules) {
            results.add(judgeRule(rule, turns, seedSeqsByRule));
        }

        // ⑤ 结果落库 + 汇总回写（纯 DB 操作，事务保证 qc_result 与 qc_call 一致）
        int hitCount = (int) results.stream().filter(r -> VERDICT_HIT.equals(r.verdict())).count();
        BigDecimal score = calculateScore(results, rules);
        persistResults(orderId, call.getId(), results, rules);

        log.info("orderId={} 判定完成：候选 {} 规则，HIT {} / MISS {} / UNKNOWN {}，得分 {}，结果已落库 qc_result",
                orderId, results.size(), hitCount,
                results.stream().filter(r -> VERDICT_MISS.equals(r.verdict())).count(),
                results.stream().filter(r -> VERDICT_UNKNOWN.equals(r.verdict())).count(), score);
        return new JudgmentResult(orderId, call.getId(), "DONE", results.size(), hitCount, score, results);
    }

    /**
     * 异步触发判定：状态置 JUDGING 后立即返回，后台线程完成 召回 → 判定 → 落库（DONE/FAILED）。
     * 同一单号判定进行中重复触发抛 IllegalArgumentException（HTTP 400）。
     */
    public JudgmentResult startJudgeAsync(String orderId) {
        QcCall call = callMapper.selectOne(new LambdaQueryWrapper<QcCall>().eq(QcCall::getOrderId, orderId));
        if (call == null) {
            throw new IllegalArgumentException("受理单不存在: " + orderId);
        }
        if (!running.add(orderId)) {
            throw new IllegalArgumentException("该受理单正在判定中，请稍后通过查询接口获取结果");
        }
        callMapper.update(null, new LambdaUpdateWrapper<QcCall>()
                .eq(QcCall::getId, call.getId())
                .set(QcCall::getStatus, "JUDGING")
                .set(QcCall::getErrorMsg, null));
        judgeExecutor.execute(() -> {
            try {
                judge(orderId);
                log.info("orderId={} 异步判定完成", orderId);
            } catch (Exception e) {
                log.error("orderId={} 异步判定失败", orderId, e);
                try {
                    callMapper.update(null, new LambdaUpdateWrapper<QcCall>()
                            .eq(QcCall::getId, call.getId())
                            .set(QcCall::getStatus, "FAILED")
                            .set(QcCall::getErrorMsg, "异步判定失败: " + e.getMessage())
                            .set(QcCall::getJudgedAt, OffsetDateTime.now()));
                } catch (Exception updateEx) {
                    log.error("orderId={} 置 FAILED 失败", orderId, updateEx);
                }
            } finally {
                running.remove(orderId);
            }
        });
        return new JudgmentResult(orderId, call.getId(), "JUDGING", 0, 0, null, List.of());
    }

    /**
     * 查询判定结果：判定中返回 status=JUDGING（明细为空）；完成返回 qc_result 落库明细 + qc_call 汇总。
     * 单号不存在抛 IllegalArgumentException（HTTP 400）。
     */
    public JudgmentResult getJudgment(String orderId) {
        QcCall call = callMapper.selectOne(new LambdaQueryWrapper<QcCall>().eq(QcCall::getOrderId, orderId));
        if (call == null) {
            throw new IllegalArgumentException("受理单不存在: " + orderId);
        }
        boolean judging = running.contains(orderId);
        List<QcResult> rows = resultMapper.selectList(new LambdaQueryWrapper<QcResult>()
                .eq(QcResult::getCallId, call.getId())
                .orderByAsc(QcResult::getRuleCode));
        List<RuleJudge> results = rows.stream()
                .map(row -> new RuleJudge(row.getRuleCode(), row.getRuleName(), row.getStrategy(),
                        row.getVerdict(),
                        row.getEvidence() == null ? List.of() : row.getEvidence(),
                        row.getReason(),
                        row.getTokens() == null ? 0 : row.getTokens(),
                        row.getLatencyMs() == null ? 0 : row.getLatencyMs()))
                .toList();
        String status = judging ? "JUDGING" : call.getStatus();
        return new JudgmentResult(orderId, call.getId(), status, results.size(),
                call.getHitCount() == null ? 0 : call.getHitCount(),
                call.getScore() == null ? BigDecimal.ZERO : call.getScore(), results);
    }

    /** 单规则策略分流 */
    private RuleJudge judgeRule(QcRule rule, List<DialogueTurn> turns, Map<String, List<Integer>> seedSeqsByRule) {
        long start = System.currentTimeMillis();
        try {
            RuleJudge result = switch (rule.getStrategy()) {
                case "KEYWORD_ONLY" -> judgeByKeyword(rule, turns);
                case "WINDOW_ONLY" -> judgeByWindows(rule, turns,
                        seedSeqsByRule.getOrDefault(rule.getCode(), List.of()));
                case "LLM_ONLY" -> judgeByLlm(rule, turns);
                default -> unknown(rule, "未知判定策略: " + rule.getStrategy());
            };
            return withLatency(result, start);
        } catch (Exception e) {
            log.warn("rule={} {} 判定异常降级 UNKNOWN: {}", rule.getCode(), rule.getName(), e.getMessage(), e);
            return withLatency(new RuleJudge(rule.getCode(), rule.getName(), rule.getStrategy(),
                    VERDICT_UNKNOWN, List.of(), "判定异常: " + e.getMessage(), 0, 0), start);
        }
    }

    /** KEYWORD_ONLY：纯关键词精确匹配（不调模型） */
    private RuleJudge judgeByKeyword(QcRule rule, List<DialogueTurn> turns) {
        List<String> keywords = requireKeywords(rule);
        List<DialogueTurn> agentTurns = agentTurns(turns);

        if ("PRECISE".equals(rule.getDetectType())) {
            // 位置固定（开场/送别）：关键词须出现在首尾各 precise-window 轮的营业员话语中
            List<DialogueTurn> positionTurns = agentTurns.stream()
                    .filter(t -> t.seq() <= preciseWindow || t.seq() > turns.size() - preciseWindow)
                    .toList();
            List<Integer> found = seqsContaining(positionTurns, keywords);
            if (found.isEmpty()) {
                return hit(rule, List.of(), "位置窗口（首尾各 " + preciseWindow + " 轮）内未出现关键词 "
                        + keywords + "，判定为违规", 0);
            }
            return miss(rule, found, "规范话术已按位置出现，命中关键词的句子: " + found, 0);
        }

        // APPEAR 等出现型：任一营业员话语出现关键词即命中
        List<Integer> hits = seqsContaining(agentTurns, keywords);
        if (hits.isEmpty()) {
            return miss(rule, List.of(), "全部营业员话语未出现关键词 " + keywords, 0);
        }
        return hit(rule, hits, "营业员话语命中关键词 " + keywords, 0);
    }

    /** WINDOW_ONLY：以召回命中句为种子拉取证据窗口，交 LLM 确认 */
    private RuleJudge judgeByWindows(QcRule rule, List<DialogueTurn> turns, List<Integer> seedSeqs) {
        if (seedSeqs == null || seedSeqs.isEmpty()) {
            return miss(rule, List.of(), "召回无命中句，无法构建证据窗口（0 token，未调模型）", 0);
        }

        // 证据窗口：种子句扩 ±contextWindow 轮，合并重叠区间，最多 max-windows 个种子句
        List<Integer> seeds = seedSeqs.stream().distinct().sorted().toList();
        List<Integer> windowSeeds = seeds.size() > maxWindows ? seeds.subList(0, maxWindows) : seeds;
        Set<Integer> windowSeqs = new LinkedHashSet<>();
        for (int seed : windowSeeds) {
            for (int seq = Math.max(1, seed - contextWindow);
                 seq <= Math.min(turns.size(), seed + contextWindow); seq++) {
                windowSeqs.add(seq);
            }
        }
        List<DialogueTurn> windowTurns = turns.stream()
                .filter(t -> windowSeqs.contains(t.seq()))
                .toList();

        String userPrompt = "规则名称：" + rule.getName() + "\n"
                + "检测类型：" + rule.getDetectType() + "\n"
                + "以下是对话证据窗口（每行格式 seq|角色|内容，带【证据】标记的行是向量召回命中的可疑句）：\n\n"
                + formatTurns(windowTurns, windowSeeds)
                + "\n\n请依据判定口径判断该通对话是否命中该规则。"
                + "evidence 只能使用证据窗口中出现的 seq。只输出 JSON："
                + "{\"hit\": true/false, \"evidence\": [依据句 seq 数组], \"reason\": \"简要理由\"}";

        LlmVerdict verdict = callLlm(rule, userPrompt);
        List<Integer> evidence = sanitizeEvidence(verdict.evidence(), windowSeqs);
        if (verdict.hit() && evidence.isEmpty()) {
            evidence = List.copyOf(windowSeeds);   // 模型未给依据但判命中：回退到召回种子句
        }
        return verdict.hit()
                ? hit(rule, evidence, verdict.reason(), verdict.tokens())
                : miss(rule, evidence, verdict.reason(), verdict.tokens());
    }

    /** LLM_ONLY：对话全文交 LLM 判定 */
    private RuleJudge judgeByLlm(QcRule rule, List<DialogueTurn> turns) {
        String userPrompt = "规则名称：" + rule.getName() + "\n"
                + "检测类型：" + rule.getDetectType() + "\n"
                + "以下是整通对话全文（每行格式 seq|角色|内容）：\n\n" + formatTurns(turns, Set.of())
                + "\n\n请依据判定口径判断该通对话是否命中该规则。"
                + "evidence 只能使用上文中出现的 seq。只输出 JSON："
                + "{\"hit\": true/false, \"evidence\": [依据句 seq 数组], \"reason\": \"简要理由\"}";

        LlmVerdict verdict = callLlm(rule, userPrompt);
        Set<Integer> allSeqs = turns.stream().map(DialogueTurn::seq)
                .collect(java.util.stream.Collectors.toSet());
        List<Integer> evidence = sanitizeEvidence(verdict.evidence(), allSeqs);
        return verdict.hit()
                ? hit(rule, evidence, verdict.reason(), verdict.tokens())
                : miss(rule, evidence, verdict.reason(), verdict.tokens());
    }

    // ---------- LLM 调用与解析 ----------

    private LlmVerdict callLlm(QcRule rule, String userPrompt) {
        ChatResponse response = chatClient.prompt()
                .system(rule.getJudgePrompt())
                .user(userPrompt)
                .call()
                .chatResponse();
        String content = response == null || response.getResult() == null
                || response.getResult().getOutput() == null
                ? null : response.getResult().getOutput().getText();
        int tokens = 0;
        if (response != null && response.getMetadata() != null
                && response.getMetadata().getUsage() != null
                && response.getMetadata().getUsage().getTotalTokens() != null) {
            tokens = response.getMetadata().getUsage().getTotalTokens().intValue();
        }
        LlmVerdict verdict = parseLlmVerdict(content, rule);
        return new LlmVerdict(verdict.hit(), verdict.evidence(), verdict.reason(), tokens, verdict.raw());
    }

    /** 解析 LLM 输出：剥掉 markdown 代码围栏，取首个 {...}；解析失败抛异常由上层降级 UNKNOWN */
    private LlmVerdict parseLlmVerdict(String content, QcRule rule) {
        if (content == null || content.isBlank()) {
            throw new IllegalStateException("模型返回空内容");
        }
        String json = content.trim()
                .replaceAll("^```(json)?\\s*", "")
                .replaceAll("```\\s*$", "")
                .trim();
        int start = json.indexOf('{');
        int end = json.lastIndexOf('}');
        if (start < 0 || end <= start) {
            throw new IllegalStateException("模型输出中未找到 JSON: " + preview(content));
        }
        JsonNode root;
        try {
            root = objectMapper.readTree(json.substring(start, end + 1));
        } catch (Exception e) {
            throw new IllegalStateException("模型输出 JSON 解析失败: " + preview(content), e);
        }
        boolean hit = root.path("hit").asBoolean(false);
        List<Integer> evidence = new ArrayList<>();
        for (JsonNode node : root.path("evidence")) {
            if (node.canConvertToInt()) {
                evidence.add(node.asInt());
            }
        }
        return new LlmVerdict(hit, evidence, root.path("reason").asText(""), 0, preview(content));
    }

    // ---------- 关键词工具 ----------

    private List<String> requireKeywords(QcRule rule) {
        List<String> keywords = rule.getKeywords();
        if (keywords == null || keywords.isEmpty()) {
            throw new IllegalStateException("缺少关键词配置，无法执行关键词判定");
        }
        return keywords;
    }

    private List<DialogueTurn> agentTurns(List<DialogueTurn> turns) {
        return turns.stream().filter(t -> "营业员".equals(t.role())).toList();
    }

    private boolean containsAny(String content, List<String> keywords) {
        return keywords.stream().anyMatch(content::contains);
    }

    private List<Integer> seqsContaining(List<DialogueTurn> candidateTurns, List<String> keywords) {
        return candidateTurns.stream()
                .filter(t -> containsAny(t.content(), keywords))
                .map(DialogueTurn::seq)
                .toList();
    }

    /** 证据 seq 校验（README ⑤ 机械校验）：剔除越界/重复，按 seq 排序 */
    private List<Integer> sanitizeEvidence(List<Integer> evidence, Set<Integer> allowed) {
        if (evidence == null || evidence.isEmpty()) {
            return List.of();
        }
        return evidence.stream()
                .filter(allowed::contains)
                .distinct()
                .sorted()
                .toList();
    }

    private String formatTurns(List<DialogueTurn> turns, java.util.Collection<Integer> evidenceSeqs) {
        StringBuilder sb = new StringBuilder();
        for (DialogueTurn turn : turns) {
            sb.append(turn.seq()).append('|').append(turn.role()).append('|');
            if (evidenceSeqs.contains(turn.seq())) {
                sb.append("【证据】");
            }
            sb.append(turn.content().replace('\n', ' ')).append('\n');
        }
        return sb.toString();
    }

    // ---------- 结果落库与汇总 ----------

    /**
     * 明细落库 + 汇总回写（事务内）：qc_result 重判覆盖（先删后插），qc_call 回写
     * status=DONE / hit_count / score / judged_at。落库失败置 qc_call=FAILED 后抛出。
     */
    private void persistResults(String orderId, Long callId, List<RuleJudge> results, List<QcRule> rules) {
        Map<String, QcRule> ruleByCode = new HashMap<>();
        rules.forEach(rule -> ruleByCode.put(rule.getCode(), rule));
        try {
            transactionTemplate.executeWithoutResult(tx -> {
                resultMapper.delete(new LambdaQueryWrapper<QcResult>().eq(QcResult::getCallId, callId));
                for (RuleJudge judge : results) {
                    QcResult entity = new QcResult();
                    entity.setCallId(callId);
                    entity.setOrderId(orderId);   // 业务单号冗余，按单号直查明细免 join
                    entity.setRuleCode(judge.ruleCode());
                    entity.setRuleName(judge.ruleName());
                    entity.setStrategy(judge.strategy());
                    entity.setPath(pathOf(judge.strategy()));
                    entity.setVerdict(judge.verdict());
                    entity.setEvidence(judge.evidence());
                    entity.setReason(judge.reason());
                    entity.setTokens(judge.tokens());
                    entity.setLatencyMs(judge.latencyMs());
                    resultMapper.insert(entity);   // createdAt/statusCd 为 null 走 DB 默认
                }
                QcCall patch = new QcCall();
                patch.setId(callId);
                patch.setStatus("DONE");
                patch.setHitCount((int) results.stream()
                        .filter(r -> VERDICT_HIT.equals(r.verdict())).count());
                patch.setScore(calculateScore(results, rules));
                patch.setJudgedAt(OffsetDateTime.now());
                callMapper.updateById(patch);   // 其余 null 字段不更新
            });
        } catch (RuntimeException e) {
            log.error("callId={} 判定结果落库失败，置 qc_call=FAILED", callId, e);
            callMapper.update(null, new LambdaUpdateWrapper<QcCall>()
                    .eq(QcCall::getId, callId)
                    .set(QcCall::getStatus, "FAILED")
                    .set(QcCall::getErrorMsg, "判定结果落库失败: " + e.getMessage())
                    .set(QcCall::getJudgedAt, OffsetDateTime.now()));
            throw new IllegalStateException("判定结果落库失败: " + e.getMessage(), e);
        }
    }

    /** 得分：100 - Σ(命中规则 weight × 10)，下限 0，两位小数（weight 缺省按 1.0） */
    private BigDecimal calculateScore(List<RuleJudge> results, List<QcRule> rules) {
        Map<String, QcRule> ruleByCode = new HashMap<>();
        rules.forEach(rule -> ruleByCode.put(rule.getCode(), rule));
        double totalWeight = results.stream()
                .filter(r -> VERDICT_HIT.equals(r.verdict()))
                .mapToDouble(r -> {
                    QcRule rule = ruleByCode.get(r.ruleCode());
                    return rule == null || rule.getWeight() == null ? 1.0 : rule.getWeight().doubleValue();
                })
                .sum();
        double score = Math.max(0, 100 - totalWeight * 10);
        return BigDecimal.valueOf(score).setScale(2, RoundingMode.HALF_UP);
    }

    private String pathOf(String strategy) {
        return switch (strategy) {
            case "KEYWORD_ONLY" -> PATH_KEYWORD;
            case "WINDOW_ONLY", "LLM_ONLY" -> PATH_LLM;
            default -> PATH_UNKNOWN;
        };
    }

    // ---------- 结果构造 ----------

    private RuleJudge hit(QcRule rule, List<Integer> evidence, String reason, int tokens) {
        return new RuleJudge(rule.getCode(), rule.getName(), rule.getStrategy(),
                VERDICT_HIT, evidence, reason, tokens, 0);
    }

    private RuleJudge miss(QcRule rule, List<Integer> evidence, String reason, int tokens) {
        return new RuleJudge(rule.getCode(), rule.getName(), rule.getStrategy(),
                VERDICT_MISS, evidence, reason, tokens, 0);
    }

    private RuleJudge unknown(QcRule rule, String reason) {
        return new RuleJudge(rule.getCode(), rule.getName(), rule.getStrategy(),
                VERDICT_UNKNOWN, List.of(), reason, 0, 0);
    }

    private RuleJudge withLatency(RuleJudge judge, long start) {
        return new RuleJudge(judge.ruleCode(), judge.ruleName(), judge.strategy(),
                judge.verdict(), judge.evidence(), judge.reason(), judge.tokens(),
                System.currentTimeMillis() - start);
    }

    private String preview(String content) {
        return content.length() <= 200 ? content : content.substring(0, 200) + "...";
    }
}
