package com.qcinspector.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * 受理单主表（qc_call）。列表页主表 + 文件元数据，DDL 见 sql/schema.sql。
 * 字段缺省不写库：insert 时 null 字段不出现在 INSERT 中，DB 默认值
 * （status='PENDING'、hit_count=0、created_at=now()）照常生效。
 */
@TableName("qc_call")
public class QcCall {

    @TableId(type = IdType.AUTO)
    private Long id;
    /** 受理单号，业务主键，全局唯一 */
    private String orderId;
    /** 业务类型（取业务场景，如 套餐降档(8元保号)） */
    private String businessType;
    /** 坐席工号，文件头暂无此数据 */
    private String agentNo;
    /** 通话业务时间，文件头暂无此数据 */
    private OffsetDateTime calledAt;
    /** 上传时的原始文件名（含个人信息，面向展示必须脱敏） */
    private String originalName;
    /** MinIO 对象键，{yyyy}/{MM}/{order_id}.txt */
    private String objectKey;
    /** 原文件字节数 */
    private Long fileSize;
    /** 文件字节 sha256 小写 hex，导入幂等判重依据 */
    private String contentHash;
    /** 有效对话字符数（对话行含说话人前缀的总和） */
    private Integer charCount;
    /** 对话轮次（对话行数） */
    private Integer turnCount;
    /** 状态机：PENDING / PARSING / JUDGING / DONE / FAILED */
    private String status;
    private Integer hitCount;
    private BigDecimal score;
    private String errorMsg;
    private OffsetDateTime createdAt;
    private OffsetDateTime judgedAt;
    /** 逻辑状态标记：1000=有效，2000=失效（逻辑删除）。插入不赋值走 DB 默认；过滤由 MP 全局逻辑删除配置生效 */
    private Integer statusCd;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getOrderId() { return orderId; }
    public void setOrderId(String orderId) { this.orderId = orderId; }
    public String getBusinessType() { return businessType; }
    public void setBusinessType(String businessType) { this.businessType = businessType; }
    public String getAgentNo() { return agentNo; }
    public void setAgentNo(String agentNo) { this.agentNo = agentNo; }
    public OffsetDateTime getCalledAt() { return calledAt; }
    public void setCalledAt(OffsetDateTime calledAt) { this.calledAt = calledAt; }
    public String getOriginalName() { return originalName; }
    public void setOriginalName(String originalName) { this.originalName = originalName; }
    public String getObjectKey() { return objectKey; }
    public void setObjectKey(String objectKey) { this.objectKey = objectKey; }
    public Long getFileSize() { return fileSize; }
    public void setFileSize(Long fileSize) { this.fileSize = fileSize; }
    public String getContentHash() { return contentHash; }
    public void setContentHash(String contentHash) { this.contentHash = contentHash; }
    public Integer getCharCount() { return charCount; }
    public void setCharCount(Integer charCount) { this.charCount = charCount; }
    public Integer getTurnCount() { return turnCount; }
    public void setTurnCount(Integer turnCount) { this.turnCount = turnCount; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public Integer getHitCount() { return hitCount; }
    public void setHitCount(Integer hitCount) { this.hitCount = hitCount; }
    public BigDecimal getScore() { return score; }
    public void setScore(BigDecimal score) { this.score = score; }
    public String getErrorMsg() { return errorMsg; }
    public void setErrorMsg(String errorMsg) { this.errorMsg = errorMsg; }
    public OffsetDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(OffsetDateTime createdAt) { this.createdAt = createdAt; }
    public OffsetDateTime getJudgedAt() { return judgedAt; }
    public void setJudgedAt(OffsetDateTime judgedAt) { this.judgedAt = judgedAt; }
    public Integer getStatusCd() { return statusCd; }
    public void setStatusCd(Integer statusCd) { this.statusCd = statusCd; }
}
