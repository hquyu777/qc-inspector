package com.qcinspector.service.call;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 新版对话文件解析器。文件结构：
 * <pre>
 * 单号: 001
 * 类型: 规范
 * 业务分类: 个人
 * 业务场景: 套餐降档(8元保号)
 * 营业员人数: 1
 * 顾客人数: 1
 * 对话轮次: 75
 * 字数: 1969
 * 预计录音时长: 14.1 分钟（按 140 字/分钟）
 * --------------------------------------------------------
 * 营业员1：您好，中国移动XX营业厅，请问您需要办理什么业务？
 * 顾客1：我想把套餐降一下……
 * </pre>
 *
 * 实测口径（与文件头声明一致）：
 *  - 对话轮次 = 对话行数
 *  - 字数 = 对话行字符数总和（含说话人前缀）
 * 文件头声明值仅用于一致性告警，入库统计以解析实算为准。
 * 说话人正则与 DialogueTextSplitter 保持同一族口径。
 */
@Component
public class DialogueFileParser {

    /** 头部行：key: value（全角/半角冒号） */
    private static final Pattern HEADER_LINE = Pattern.compile("^(.+?)[:：]\\s*(.*)$");
    /** 分隔线：若干连续 '-' */
    private static final Pattern SEPARATOR_LINE = Pattern.compile("^-{5,}$");
    /** 说话人行：角色名（常见业务角色）+ 可选数字编号 + 冒号 + 内容，与 DialogueTextSplitter 同族 */
    private static final Pattern SPEAKER_LINE = Pattern.compile(
            "^(营业员|坐席|客服|顾问|店员|经理|顾客|客户|用户|买家|卖家)(\\d*)\\s*[:：]\\s*(.*)$");

    /** 解析结果：header 元数据 + 对话行 + 实算统计 */
    public record ParsedCall(
            String orderId,             // 单号 → qc_call.order_id
            String type,                // 类型（规范/扩展单…）→ 表无对应列，随原文件留存
            String businessCategory,    // 业务分类（个人/政企…）→ 表无对应列，随原文件留存
            String businessScenario,    // 业务场景 → qc_call.business_type
            String declaredDuration,    // 预计录音时长原文 → 表无对应列，随原文件留存
            Integer declaredTurnCount,  // 文件头「对话轮次」声明值
            Integer declaredCharCount,  // 文件头「字数」声明值
            List<DialogueLine> dialogue,
            int turnCount,              // 实算：对话行数
            int charCount               // 实算：对话行字符数总和（含说话人前缀）
    ) {}

    /** 一条发言：说话人（角色+编号，如 营业员1）+ 内容 */
    public record DialogueLine(String speaker, String content) {}

    /** 解析原始文件字节（UTF-8），格式不合法抛 IllegalArgumentException */
    public ParsedCall parse(byte[] bytes) {
        String text = new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        text = text.replace('\uFEFF', ' ');   // 容错：剥掉可能存在的 UTF-8 BOM
        String[] lines = text.split("\r?\n", -1);

        Map<String, String> header = new LinkedHashMap<>();
        List<DialogueLine> dialogue = new ArrayList<>();
        boolean inDialogue = false;

        for (String raw : lines) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            if (!inDialogue) {
                if (SEPARATOR_LINE.matcher(line).matches()) {
                    inDialogue = true;
                    continue;
                }
                if (dialogue.isEmpty()) {
                    Matcher h = HEADER_LINE.matcher(line);
                    if (h.matches()) {
                        header.put(h.group(1).strip(), h.group(2).strip());
                        continue;
                    }
                }
            }
            Matcher s = SPEAKER_LINE.matcher(line);
            if (s.matches()) {
                inDialogue = true;
                dialogue.add(new DialogueLine(s.group(1) + s.group(2), s.group(3).strip()));
            } else if (!dialogue.isEmpty()) {
                // 无说话人前缀：视为上一条发言的续行（与 DialogueTextSplitter 口径一致）
                DialogueLine last = dialogue.get(dialogue.size() - 1);
                dialogue.set(dialogue.size() - 1,
                        new DialogueLine(last.speaker(), last.content() + "\n" + line));
            }
            // 分隔线之前、无法识别为头部的行：忽略（容错）
        }

        String orderId = header.get("单号");
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("文件头缺少「单号」: " + requireHeaderKeys(header));
        }
        if (dialogue.isEmpty()) {
            throw new IllegalArgumentException("对话正文为空，未解析到任何发言行");
        }

        int turnCount = dialogue.size();
        int charCount = dialogue.stream()
                .mapToInt(l -> l.speaker().length() + 1 + l.content().replace("\n", "").length())
                .sum();
        return new ParsedCall(
                orderId.strip(),
                header.get("类型"),
                header.get("业务分类"),
                header.get("业务场景"),
                header.get("预计录音时长"),
                parseInteger(header.get("对话轮次"), "对话轮次"),
                parseInteger(header.get("字数"), "字数"),
                List.copyOf(dialogue),
                turnCount,
                charCount);
    }

    private static String requireHeaderKeys(Map<String, String> header) {
        return header.isEmpty() ? "（头部为空）" : "已识别头部: " + header;
    }

    private static Integer parseInteger(String value, String key) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(value.strip());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("文件头「" + key + "」不是整数: " + value);
        }
    }
}
