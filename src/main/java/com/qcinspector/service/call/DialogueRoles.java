package com.qcinspector.service.call;

import java.util.Map;
import java.util.regex.Pattern;

/**
 * 对话角色规范（全局唯一权威）：对话中只有「营业员 / 用户」两种标准角色。
 *
 * 历史文件中存在同义角色写法（坐席/客服/顾问/店员/经理/卖家、顾客/客户/买家），
 * 解析时统一归一化到标准角色——原始文件仍按原样存储，规范化只发生在解析输出层。
 * 说话人正则与各解析器共用本类常量，保证全链路口径唯一。
 */
public final class DialogueRoles {

    /** 坐席侧标准角色 */
    public static final String AGENT = "营业员";
    /** 客户侧标准角色 */
    public static final String USER = "用户";

    /** 说话人行：角色名（历史同义写法均可）+ 可选数字编号 + 全角/半角冒号 + 内容 */
    public static final Pattern SPEAKER_LINE = Pattern.compile(
            "^(营业员|坐席|客服|顾问|店员|经理|顾客|客户|用户|买家|卖家)(\\d*)\\s*[:：]\\s*(.*)$");

    /** 同义角色 → 标准角色映射 */
    private static final Map<String, String> NORMALIZED = Map.ofEntries(
            Map.entry("营业员", AGENT),
            Map.entry("坐席", AGENT),
            Map.entry("客服", AGENT),
            Map.entry("顾问", AGENT),
            Map.entry("店员", AGENT),
            Map.entry("经理", AGENT),
            Map.entry("卖家", AGENT),
            Map.entry("用户", USER),
            Map.entry("顾客", USER),
            Map.entry("客户", USER),
            Map.entry("买家", USER));

    /** 角色归一化：任意历史写法 → 营业员 / 用户（未识别角色原样返回，防御性兜底） */
    public static String normalize(String role) {
        return NORMALIZED.getOrDefault(role, role);
    }

    private DialogueRoles() {
    }
}
