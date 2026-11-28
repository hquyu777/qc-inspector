package com.qcinspector.service.clean;

/**
 * 清洗策略接口。实现类以 bean 名作为策略名注册，运行时按名选择：
 * <ul>
 *   <li>{@code basic}   —— BasicTextCleaner，通用清洗（BOM/零宽/控制字符/换行/空白压缩）</li>
 *   <li>{@code minimal} —— MinimalTextCleaner，最小干预（仅去 BOM/零宽 + 首尾空白，保留原始格式）</li>
 *   <li>{@code html}    —— HtmlTextCleaner，富文本清洗（先剥离 script/style/标签再做通用清洗）</li>
 * </ul>
 * 通过 {@code qc.ingestion.cleaning-strategy} 配置默认值，请求可按名覆盖。
 */
public interface TextCleaningStrategy {

    /** 清洗原始文本，返回清洗后的文本（不返回 null） */
    String clean(String raw);
}
