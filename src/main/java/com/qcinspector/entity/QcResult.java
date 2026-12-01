package com.qcinspector.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.qcinspector.handler.IntArrayTypeHandler;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 明细判定结果（qc_result）：每次判定一条规则一行，重判覆盖（先删后插）。
 * evidence 为依据句 seq 数组（int[]，经 IntArrayTypeHandler 映射，需 autoResultMap = true）。
 */
@TableName(value = "qc_result", autoResultMap = true)
public class QcResult {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 受理单主键，外键指向 qc_call.id */
    private Long callId;
    /** 受理单号冗余（与 qc_call.order_id 一致），便于按业务单号直查明细，免 join */
    private String orderId;
    /** 规则编码 */
    private String ruleCode;
    /** 规则名称快照 */
    private String ruleName;
    /** 判定策略快照：KEYWORD_ONLY / WINDOW_ONLY / LLM_ONLY */
    private String strategy;
    /** 实际执行路径：KEYWORD / LLM / UNKNOWN */
    private String path;
    /** 判定结论：HIT / MISS / UNKNOWN */
    private String verdict;
    /** 依据句 seq 数组 */
    @TableField(typeHandler = IntArrayTypeHandler.class)
    private List<Integer> evidence;
    /** 判定理由 */
    private String reason;
    /** 本次 LLM 调用消耗 token（关键词策略为 0） */
    private Integer tokens;
    /** 单规则判定耗时（毫秒） */
    private Long latencyMs;
    /** 记录创建时间（DB 默认 now()） */
    private OffsetDateTime createdAt;
    /** 逻辑状态标记：1000=有效，2000=失效（MP 全局逻辑删除自动过滤） */
    private Integer statusCd;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public Long getCallId() { return callId; }
    public void setCallId(Long callId) { this.callId = callId; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public String getRuleName() { return ruleName; }
    public void setRuleName(String ruleName) { this.ruleName = ruleName; }
    public String getStrategy() { return strategy; }
    public void setStrategy(String strategy) { this.strategy = strategy; }
    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }
    public String getVerdict() { return verdict; }
    public void setVerdict(String verdict) { this.verdict = verdict; }
    public List<Integer> getEvidence() { return evidence; }
    public void setEvidence(List<Integer> evidence) { this.evidence = evidence; }
    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }
    public Integer getTokens() { return tokens; }
    public void setTokens(Integer tokens) { this.tokens = tokens; }
    public Long getLatencyMs() { return latencyMs; }
    public void setLatencyMs(Long latencyMs) { this.latencyMs = latencyMs; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public Integer getStatusCd() { return statusCd; }
    public void setStatusCd(Integer statusCd) { this.statusCd = statusCd; }
}
