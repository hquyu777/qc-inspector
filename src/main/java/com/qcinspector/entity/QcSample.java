package com.qcinspector.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 典型违规/合规样例（qc_sample）。DDL 见 sql/schema.sql。
 *
 * embedding（vector(1024)）pgvector 类型不进实体：MyBatis 无原生映射，
 * 统一经 LambdaUpdateWrapper.setSql("embedding = CAST({0} AS vector)", 字面量) 写入。
 */
@TableName("qc_sample")
public class QcSample {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 所属规则编码，逻辑外键 qc_rule.code */
    private String ruleCode;
    /** 样例原句（单句口语） */
    private String content;
    /** content 的 sha256 小写 hex（64 字符），与 rule_code 组成唯一索引 */
    private String contentHash;
    /** VIOLATION 违规正例 / COMPLIANT 合规负例 */
    private String label;
    /** 标注理由，不参与检索 */
    private String note;
    /** 来源受理单号，人工构造填 construct */
    private String sourceCall;
    /** 标注人标识或来源系统 */
    private String createdBy;
    /** 逻辑状态标记：1000=有效，2000=失效（逻辑删除）。插入不赋值走 DB 默认；过滤由 MP 全局逻辑删除配置生效 */
    private Integer statusCd;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getRuleCode() { return ruleCode; }
    public void setRuleCode(String ruleCode) { this.ruleCode = ruleCode; }
    public String getContent() { return content; }
    public void setContent(String content) { this.content = content; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public String getNote() { return note; }
    public void setNote(String note) { this.note = note; }
    public String getSourceCall() { return sourceCall; }
    public void setSourceCall(String sourceCall) { this.sourceCall = sourceCall; }
    public String getCreatedBy() { return createdBy; }
    public void setCreatedBy(String createdBy) { this.createdBy = createdBy; }
    public Integer getStatusCd() { return statusCd; }
    public void setStatusCd(Integer statusCd) { this.statusCd = statusCd; }
}
