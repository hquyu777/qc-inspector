package com.qcinspector.api;

import com.qcinspector.service.eval.EvaluationService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 评测接口：按单号区间逐通执行完整判定，与扩展单标注对比，输出召回率与误报的 markdown 报表。
 */
@RestController
@RequestMapping("/api/v1/eval")
public class EvaluationController {

    private final EvaluationService evaluationService;

    public EvaluationController(EvaluationService evaluationService) {
        this.evaluationService = evaluationService;
    }

    /**
     * 评测单号区间：逐通判定 → 对比标注 → 汇总。
     * 前置条件：这些单已导入（qc_call 有记录、MinIO 有原文）。
     */
    @GetMapping(value = "/{from}/{to}", produces = "text/markdown;charset=UTF-8")
    public String evaluate(@PathVariable int from, @PathVariable int to) {
        return evaluationService.evaluate(from, to);
    }
}
