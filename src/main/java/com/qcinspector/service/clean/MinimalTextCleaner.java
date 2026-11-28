package com.qcinspector.service.clean;

import org.springframework.stereotype.Component;

/**
 * minimal：最小干预清洗。仅去除 BOM 与零宽字符并修剪首尾空白，
 * 完整保留原始换行与空白格式，适用于格式本身有业务含义的文本（如代码、对话记录）。
 */
@Component("minimal")
public class MinimalTextCleaner implements TextCleaningStrategy {

    @Override
    public String clean(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String t = raw.replace("\uFEFF", "");
        t = t.replaceAll("[\\u200B-\\u200D\\u00AD]", "");
        return t.strip();
    }
}
