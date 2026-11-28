package com.qcinspector.service.clean;

import org.springframework.stereotype.Component;

/**
 * html：富文本清洗。先剥离 HTML 标签与 script/style 块，再执行 basic 通用清洗。
 * 适用于网页导出、富文本编辑器产出的内容。
 */
@Component("html")
public class HtmlTextCleaner implements TextCleaningStrategy {

    private final BasicTextCleaner basic = new BasicTextCleaner();

    @Override
    public String clean(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String t = raw;

        // 去掉 script/style 整块内容（含换行）
        t = t.replaceAll("(?is)<script\\b[^>]*>.*?</script>", " ");
        t = t.replaceAll("(?is)<style\\b[^>]*>.*?</style>", " ");

        // 块级标签转换为换行，行内标签直接移除
        t = t.replaceAll("(?i)<br\\s*/?>", "\n");
        t = t.replaceAll("(?i)</(p|div|tr|h[1-6]|li)>", "\n");
        t = t.replaceAll("<[^>]+>", "");

        return basic.clean(t);
    }
}
