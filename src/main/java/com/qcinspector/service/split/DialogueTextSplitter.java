package com.qcinspector.service.split;

import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * dialogue：对话文本按行切分，解析每行的说话人角色并存入 metadata。
 *
 * 数据格式（每行一条发言）：
 * <pre>
 * 营业员1：您好，请问有什么可以帮您？
 * 顾客1：家里电视老是卡，画面一顿一顿的。
 * </pre>
 *
 * metadata：speaker（完整角色+编号，如「营业员1」）、role（角色，如「营业员」）、
 * speakerSeq（编号，缺省 0）、turn（发言全局序号，1 起）。
 * 无角色前缀的行视为上一条发言的续行，追加到前一分片。
 */
@Component("dialogue")
public class DialogueTextSplitter implements TextSplittingStrategy {

    /** 说话人行：角色名（常见业务角色）+ 可选数字编号 + 全角/半角冒号 + 内容 */
    private static final Pattern SPEAKER_LINE = Pattern.compile(
            "^(营业员|坐席|客服|顾问|店员|经理|顾客|客户|用户|买家|卖家)(\\d*)\\s*[:：]\\s*(.*)$");

    @Override
    public List<SplitChunk> split(String text) {
        List<SplitChunk> chunks = new ArrayList<>();
        if (text == null || text.isBlank()) {
            return chunks;
        }
        int turn = 0;
        for (String line : text.split("\n", -1)) {
            String l = line.strip();
            if (l.isEmpty()) {
                continue;
            }
            Matcher m = SPEAKER_LINE.matcher(l);
            if (m.matches()) {
                turn++;
                String role = m.group(1);
                String roleNo = m.group(2);
                String speaker = role + roleNo;
                String content = m.group(3).strip();

                Map<String, Object> metadata = new HashMap<>();
                metadata.put("speaker", speaker);
                metadata.put("role", role);
                metadata.put("speakerSeq", roleNo.isEmpty() ? 0 : Integer.parseInt(roleNo));
                metadata.put("turn", turn);
                chunks.add(SplitChunk.of(content, metadata));
            } else {
                // 无角色前缀：续行，追加到上一分片
                if (!chunks.isEmpty()) {
                    SplitChunk last = chunks.get(chunks.size() - 1);
                    Map<String, Object> metadata = new HashMap<>(last.metadata());
                    chunks.set(chunks.size() - 1,
                            new SplitChunk(last.content() + "\n" + l, metadata));
                } else {
                    chunks.add(SplitChunk.of(l));
                }
            }
        }
        return chunks;
    }
}
