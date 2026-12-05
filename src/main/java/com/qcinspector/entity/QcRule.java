package com.qcinspector.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.qcinspector.handler.TextArrayTypeHandler;

import java.math.BigDecimal;
import java.util.List;

/**
 * 质检规则定义（qc_rule）。业务可配置，判定按 strategy 分流、按 judge_prompt 口径执行。
 * keywords 为 PG text[]，经 TextArrayTypeHandler 映射（需 autoResultMap = true）。
 */
@TableName(value = "qc_rule", autoResultMap = true)
public class QcRule {

    @TableId(type = IdType.INPUT)
    private String code;
    /** 规则名称，与标注类型名一致 */
    private String name;
    /** 分类：服务规范 / 营销规范 / 合规（仅展示） */
    private String category;
    /** 检测类型：PRECISE / APPEAR / MISSING / TEMPORAL / DEGREE */
    private String detectType;
    /** 执行策略：KEYWORD_ONLY / WINDOW_ONLY / LLM_ONLY */
    private String strategy;
    /** 关键词数组（仅 KEYWORD_ONLY 使用；WINDOW_ONLY 的关键词只作人工参考） */
    @TableField(typeHandler = TextArrayTypeHandler.class)
    private List<String> keywords;
    /** 判定口径，作为 system prompt */
    private String judgePrompt;
    /** 是否每单必检（不依赖检索召回） */
    private Boolean alwaysCheck;
    /** 严重程度 1-5 */
    private Integer severity;
    /** 扣分权重 */
    private BigDecimal weight;
    /** 是否启用 */
    private Boolean enabled;
    /** PRECISE 型位置窗口：关键词须出现在首尾各 N 句内；默认 3，R102 取 2 */
    private Integer positionWindow;
    /** 逻辑状态标记：1000=有效，2000=失效（MP 全局逻辑删除自动过滤） */
    private Integer statusCd;

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDetectType() { return detectType; }
    public void setDetectType(String detectType) { this.detectType = detectType; }
    public String getStrategy() { return strategy; }
    public void setStrategy(String strategy) { this.strategy = strategy; }
    public List<String> getKeywords() { return keywords; }
    public void setKeywords(List<String> keywords) { this.keywords = keywords; }
    public String getJudgePrompt() { return judgePrompt; }
    public void setJudgePrompt(String judgePrompt) { this.judgePrompt = judgePrompt; }
    public Boolean getAlwaysCheck() { return alwaysCheck; }
    public void setAlwaysCheck(Boolean alwaysCheck) { this.alwaysCheck = alwaysCheck; }
    public Integer getSeverity() { return severity; }
    public void setSeverity(Integer severity) { this.severity = severity; }
    public BigDecimal getWeight() { return weight; }
    public void setWeight(BigDecimal weight) { this.weight = weight; }
    public Boolean getEnabled() { return enabled; }
    public void setEnabled(Boolean enabled) { this.enabled = enabled; }
    public Integer getPositionWindow() { return positionWindow; }
    public void setPositionWindow(Integer positionWindow) { this.positionWindow = positionWindow; }
    public Integer getStatusCd() { return statusCd; }
    public void setStatusCd(Integer statusCd) { this.statusCd = statusCd; }
}
