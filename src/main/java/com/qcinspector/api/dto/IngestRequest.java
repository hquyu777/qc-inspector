package com.qcinspector.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 文档入库请求。docId 不传则自动生成 UUID；重复 docId 入库 = 覆盖更新（幂等）。
 * cleaningStrategy / splittingStrategy 可选，按名覆盖默认策略；
 * 可选值：清洗 basic|minimal|html，分片 recursive|token|fixed。
 */
public record IngestRequest(

        @Size(max = 100, message = "docId 最长 100 字符，仅允许字母数字与 -_.")
        String docId,

        @Size(max = 500, message = "title 最长 500 字符")
        String title,

        @NotBlank(message = "text 不能为空")
        @Size(max = 500_000, message = "text 最长 500000 字符")
        String text,

        @Size(max = 50, message = "cleaningStrategy 最长 50 字符")
        String cleaningStrategy,

        @Size(max = 50, message = "splittingStrategy 最长 50 字符")
        String splittingStrategy
) {
}
