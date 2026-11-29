package com.qcinspector.api;

import com.qcinspector.service.call.DialogueTurn;
import com.qcinspector.service.call.DialogueTurnParser;
import com.qcinspector.service.recall.RuleRecallService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 受理单对话内容查询接口：按 orderId 切分原文并返回对话轮次集合；检索召回明细与命中规则。
 */
@RestController
@RequestMapping("/api/v1/calls")
public class CallDialogueController {

    private final DialogueTurnParser turnParser;
    private final RuleRecallService ruleRecallService;

    public CallDialogueController(DialogueTurnParser turnParser, RuleRecallService ruleRecallService) {
        this.turnParser = turnParser;
        this.ruleRecallService = ruleRecallService;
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
     * 规则召回（工作流：录音切片 → 批量向量化 → 样例库向量比对）：
     * 输出 ruleCodes（命中规则编号去重集合）+ matches（逐条明细：命中对话句的 seq / 内容 / 样例句 / 相似度，
     * 按相似度降序）。单号不存在返回 400；无命中返回空集合。
     */
    @GetMapping("/{orderId}/recalled-rules")
    public RuleRecallService.RecallResult recalledRules(@PathVariable String orderId) {
        return ruleRecallService.recallRules(orderId);
    }
}
