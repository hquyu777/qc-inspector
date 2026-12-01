package com.qcinspector.service.split;

import com.qcinspector.service.call.DialogueRoles;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;

/**
 * dialogue：对话文本按行切分，解析每行的说话人角色并存入 metadata。
 *
 * 数据格式（每行一条发言）：
 * <pre>
 * 营业员1：您好，请问有什么可以帮您？
 * 用户1：家里电视老是卡，画面一顿一顿的。
 * </pre>
 *
 * 角色全局规范为「营业员 / 用户」两种（历史同义写法解析时归一化，见 DialogueRoles）。
 * metadata：speaker（标准角色+编号，如「营业员1」）、role（标准角色）、
 * speakerSeq（编号，缺省 0）、turn（发言全局序号，1 起）。
 * 无角色前缀的行视为上一条发言的续行，追加到前一分片。
 */
@Component("dialogue")
public class DialogueTextSplitter implements TextSplittingStrategy {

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
            Matcher m = DialogueRoles.SPEAKER_LINE.matcher(l);
            if (m.matches()) {
                turn++;
                String role = DialogueRoles.normalize(m.group(1));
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
