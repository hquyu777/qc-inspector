package com.qcinspector.service.clean;

import org.springframework.stereotype.Component;

/**
 * basic：通用清洗，参考主流 RAG 框架（LangChain/Dify/RAGFlow）的 ingest 清洗步骤。
 * 去除 BOM 与零宽字符、统一换行、剔除控制字符、压缩多余空白。
 * 刻意保持保守（不做 HTML 剥离、全半角转换等有损操作），避免破坏原文语义。
 */
@Component("basic")
public class BasicTextCleaner implements TextCleaningStrategy {

    @Override
    public String clean(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String t = raw;

        // BOM 与零宽字符（U+200B-D、软连字符 U+00AD）
        t = t.replace("\uFEFF", "");
        t = t.replaceAll("[\\u200B-\\u200D\\u00AD]", "");

        // 统一换行
        t = t.replace("\r\n", "\n").replace('\r', '\n');

        // 控制字符（保留 \n 与 \t）
        t = t.replaceAll("[\\p{Cntrl}&&[^\\n\\t]]", "");

        // 连续空格/制表符压缩为单个空格
        t = t.replaceAll("[ \\t]+", " ");

        // 行首尾空白
        t = t.replaceAll(" ?\n ?", "\n");

        // 超过一个空行压缩为单个空行
        t = t.replaceAll("\n{3,}", "\n\n");

        return t.strip();
    }
}
