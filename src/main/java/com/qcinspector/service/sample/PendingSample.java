package com.qcinspector.service.sample;

/**
 * 待向量化/待处理的样例行：id + content（原 QcSampleTool 内嵌类型外移）。
 */
public record PendingSample(long id, String content) {
}
