package com.qcinspector.api;

import com.qcinspector.service.call.DialogueTurn;
import com.qcinspector.service.call.DialogueTurnParser;
import com.qcinspector.service.judge.JudgmentResult;
import com.qcinspector.service.judge.RuleJudgeService;
import com.qcinspector.service.recall.RecallResult;
import com.qcinspector.service.recall.RuleRecallService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 受理单对话查询与质检接口：对话切分、规则召回、规则判定（LLM 工作流）。
 */
@RestController
@RequestMapping("/api/v1/calls")
public class CallDialogueController {

    private final DialogueTurnParser turnParser;
    private final RuleRecallService ruleRecallService;
    private final RuleJudgeService ruleJudgeService;

    public CallDialogueController(DialogueTurnParser turnParser,
                                  RuleRecallService ruleRecallService,
                                  RuleJudgeService ruleJudgeService) {
        this.turnParser = turnParser;
        this.ruleRecallService = ruleRecallService;
        this.ruleJudgeService = ruleJudgeService;
    }

    /**
     * 对话切分：按 orderId 从 MinIO 取原文，解析为 [{seq, role, speaker, content}] 集合直接输出。
     * seq 全局从 1 编号（证据句号引用基准）；单号不存在返回 400。
     */
    @GetMapping("/{orderId}/turns")
    public List<DialogueTurn> turns(@PathVariable String orderId) {
        return turnParser.parseByOrderId(orderId);
    }

    /**
     * 规则召回（工作流：录音切片 → 角色过滤（仅营业员话语）→ 批量向量化 → 规则级聚合判定）：
     * ruleCodes = 聚合召回规则（maxSim ≥ 0.88 单句强命中，或 maxSim ≥ 0.70 且 ≥2 句佐证）∪ 必检规则；
     * matches = 已召回规则的句子级明细（seq/对话句/样例句/相似度，降序）；
     * ruleStats = 候选池内每条规则的聚合值与召回结论（调参观测）。单号不存在返回 400。
     */
    @GetMapping("/{orderId}/recalled-rules")
    public RecallResult recalledRules(@PathVariable String orderId) {
        return ruleRecallService.recallRules(orderId);
    }

    /**
     * 触发规则判定（异步，工作流：规则召回 → 按 strategy 分流判定 → qc_result 落库 + qc_call 汇总回写）：
     * 立即返回 status=JUDGING；后台线程执行（分钟级长流程，不占用 HTTP 请求线程——
     * 客户端断开会中断线程导致全部 UNKNOWN）。判定中重复触发返回 400。
     */
    @PostMapping("/{orderId}/judgment")
    public JudgmentResult startJudgment(@PathVariable String orderId) {
        return ruleJudgeService.startJudgeAsync(orderId);
    }

    /**
     * 查询判定结果：判定中 status=JUDGING（明细为空）；完成 status=DONE，返回逐规则
     * verdict（HIT/MISS/UNKNOWN）+ evidence（依据句 seq）+ reason + tokens + 耗时；失败 status=FAILED。
     */
    @GetMapping("/{orderId}/judgment")
    public JudgmentResult judgment(@PathVariable String orderId) {
        return ruleJudgeService.getJudgment(orderId);
    }
}
