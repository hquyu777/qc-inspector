package com.qcinspector.service.eval;

import com.qcinspector.service.judge.JudgmentResult;
import com.qcinspector.service.judge.RuleJudge;
import com.qcinspector.service.judge.RuleJudgeService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * 评测：按单号逐通执行完整判定，与扩展单头部标注的「不规范类型」对比，输出召回率与误报。
 *
 * 数据来源：扩展单 txt 头部「不规范类型: A、B、C」，与 qc_rule.name 精确对齐（见设计说明 9.3）。
 * 指标口径：
 *  - 违规召回率 = 报出的标注类型数 / 标注类型总数（按类型累计，不按单）
 *  - 误报 = 报出但不在标注集合内的规则（同时统计条数与涉及单数）
 *  - UNKNOWN 单列（校验未过或模型异常），不计入报出
 */
@Service
public class EvaluationService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);

    private static final String LABEL_PREFIX = "不规范类型:";
    private static final String HEADER_SEPARATOR = "----";

    private final RuleJudgeService judgeService;
    private final String corpusDir;

    public EvaluationService(RuleJudgeService judgeService,
                             @Value("${qc.eval.corpus-dir:}") String corpusDir) {
        this.judgeService = judgeService;
        this.corpusDir = corpusDir;
    }

    /**
     * 评测指定单号区间。
     *
     * @param from 起始单号（含）
     * @param to   结束单号（含）
     * @return markdown 报表
     */
    public String evaluate(int from, int to) {
        if (corpusDir == null || corpusDir.isBlank()) {
            throw new IllegalStateException("未配置 qc.eval.corpus-dir（扩展单目录），无法读取标注");
        }
        Path dir = Paths.get(corpusDir);
        if (!Files.isDirectory(dir)) {
            throw new IllegalStateException("扩展单目录不存在: " + corpusDir);
        }

        long startedAt = System.currentTimeMillis();
        List<String[]> rows = new ArrayList<>();
        int totalLabels = 0;
        int coveredLabels = 0;
        int falsePositiveRules = 0;
        int falsePositiveCalls = 0;
        int unknownRules = 0;
        int failedCalls = 0;
        long totalTokens = 0;
        int judgedCalls = 0;

        for (int i = from; i <= to; i++) {
            String orderId = String.valueOf(i);
            List<String> labels;
            try {
                Optional<Path> file = findCorpusFile(dir, orderId);
                if (file.isEmpty()) {
                    rows.add(new String[]{orderId, "（无扩展单）", "—", "—", "—"});
                    continue;
                }
                labels = parseLabels(file.get());
            } catch (IOException e) {
                rows.add(new String[]{orderId, "（读取失败）", "—", "—", "—"});
                continue;
            }

            JudgmentResult result;
            try {
                result = judgeService.judge(orderId);
            } catch (Exception e) {
                failedCalls++;
                log.warn("评测单 {} 判定失败: {}", orderId, e.getMessage());
                rows.add(new String[]{orderId, joinOrDash(labels), "判定失败", "—", "—"});
                continue;
            }

            judgedCalls++;
            List<String> hitNames = result.results().stream()
                    .filter(r -> "HIT".equals(r.verdict()))
                    .map(RuleJudge::ruleName)
                    .toList();
            unknownRules += (int) result.results().stream()
                    .filter(r -> "UNKNOWN".equals(r.verdict())).count();
            totalTokens += result.results().stream().mapToLong(RuleJudge::tokens).sum();

            List<String> missed = labels.stream().filter(l -> !hitNames.contains(l)).toList();
            List<String> falsePositives = hitNames.stream().filter(n -> !labels.contains(n)).toList();

            totalLabels += labels.size();
            coveredLabels += labels.size() - missed.size();
            falsePositiveRules += falsePositives.size();
            if (!falsePositives.isEmpty()) {
                falsePositiveCalls++;
            }

            rows.add(new String[]{orderId, joinOrDash(labels), joinOrDash(hitNames),
                    joinOrDash(missed), joinOrDash(falsePositives)});
        }

        long elapsedMs = System.currentTimeMillis() - startedAt;
        return render(rows, from, to, totalLabels, coveredLabels, falsePositiveRules,
                falsePositiveCalls, unknownRules, failedCalls, totalTokens, judgedCalls, elapsedMs);
    }

    // ---------- 解析与渲染 ----------

    /** 目录下按「单号_」前缀定位扩展单文件 */
    private Optional<Path> findCorpusFile(Path dir, String orderId) throws IOException {
        try (Stream<Path> files = Files.list(dir)) {
            return files.filter(p -> p.getFileName().toString().startsWith(orderId + "_")).findFirst();
        }
    }

    /** 读扩展单头部「不规范类型: A、B、C」，在分隔线处停止 */
    private List<String> parseLabels(Path file) throws IOException {
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (line.startsWith(HEADER_SEPARATOR)) {
                break;
            }
            if (line.startsWith(LABEL_PREFIX)) {
                String value = line.substring(LABEL_PREFIX.length()).trim();
                return Arrays.stream(value.split("、"))
                        .map(String::trim)
                        .filter(s -> !s.isEmpty())
                        .toList();
            }
        }
        return List.of();
    }

    private String joinOrDash(List<String> values) {
        return values == null || values.isEmpty() ? "—" : String.join("、", values);
    }

    private String render(List<String[]> rows, int from, int to,
                          int totalLabels, int coveredLabels,
                          int falsePositiveRules, int falsePositiveCalls,
                          int unknownRules, int failedCalls,
                          long totalTokens, int judgedCalls, long elapsedMs) {
        StringBuilder sb = new StringBuilder();
        sb.append("# 评测结果（单号 ").append(from).append('-').append(to).append("）\n\n");
        sb.append("| 单号 | 标注类型 | 报出规则 | 漏报 | 误报 |\n");
        sb.append("|---|---|---|---|---|\n");
        for (String[] row : rows) {
            sb.append('|').append(String.join(" | ", row)).append(" |\n");
        }

        String recall = totalLabels == 0
                ? "—"
                : String.format("%.1f%%（%d / %d 类）", coveredLabels * 100.0 / totalLabels,
                        coveredLabels, totalLabels);

        sb.append("\n## 汇总\n\n");
        sb.append("- 违规召回率：").append(recall).append('\n');
        sb.append("- 误报：").append(falsePositiveRules).append(" 条规则，涉及 ")
                .append(falsePositiveCalls).append(" 单\n");
        sb.append("- UNKNOWN：").append(unknownRules).append(" 条（引用校验未过或模型异常）\n");
        sb.append("- 判定失败：").append(failedCalls).append(" 单\n");
        if (judgedCalls > 0) {
            sb.append("- 平均 token / 单：").append(totalTokens / judgedCalls).append('\n');
            sb.append("- 平均端到端耗时 / 单：").append(elapsedMs / judgedCalls).append(" ms\n");
        }
        return sb.toString();
    }
}
