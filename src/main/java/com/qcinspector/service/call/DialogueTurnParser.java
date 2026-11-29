package com.qcinspector.service.call;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qcinspector.entity.QcCall;
import com.qcinspector.mapper.QcCallMapper;
import com.qcinspector.service.storage.MinioStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 对话轮次解析工具：读取原始对话文本，把对话内容逐句解析为 {@link DialogueTurn} 集合。
 *
 * 四种入参形态（任选其一）：
 *  1. {@link #parse(String)}       —— 原始对话文本（可带文件头）
 *  2. {@link #parse(byte[])}       —— 原始文件字节（UTF-8，如上传接口拿到的原文件）
 *  3. {@link #parseByOrderId(String)} —— 按受理单号查 qc_call.object_key，从 MinIO 取原文解析
 *  4. {@link #parseById(long)}        —— 按 qc_call 主键 id 查 object_key，从 MinIO 取原文解析
 * <pre>
 * 营业员1：您好，中国移动XX营业厅，请问您需要办理什么业务？
 * 顾客1：我想把套餐降一下……
 * </pre>
 *
 * 解析口径与 DialogueTextSplitter / DialogueFileParser 同族：
 *  - 说话人行 = 角色名（常见业务角色）+ 可选数字编号 + 全角/半角冒号 + 内容
 *  - 无说话人前缀的行视为上一句的续行，并回该句 content
 *  - seq 全局从 1 编号、永不重排（引用校验/证据句号以此为准）
 */
@Component
public class DialogueTurnParser {

    private static final Logger log = LoggerFactory.getLogger(DialogueTurnParser.class);

    /** 头部行：key: value（全角/半角冒号），仅用于识别并跳过文件头 */
    private static final Pattern HEADER_LINE = Pattern.compile("^(.+?)[:：]\\s*(.*)$");
    /** 分隔线：若干连续 '-' */
    private static final Pattern SEPARATOR_LINE = Pattern.compile("^-{5,}$");
    /** 说话人行：角色名 + 可选数字编号 + 冒号 + 内容 */
    private static final Pattern SPEAKER_LINE = Pattern.compile(
            "^(营业员|坐席|客服|顾问|店员|经理|顾客|客户|用户|买家|卖家)(\\d*)\\s*[:：]\\s*(.*)$");

    private final QcCallMapper callMapper;
    private final MinioStorageService storage;

    public DialogueTurnParser(QcCallMapper callMapper, MinioStorageService storage) {
        this.callMapper = callMapper;
        this.storage = storage;
    }

    /**
     * 解析原始对话文本为轮次集合。
     *
     * @param rawText 原始对话文本（可含文件头；UTF-8 解码后的字符串）
     * @return 轮次集合（seq 从 1 起）；输入为 null/空白时返回空集合，不返回 null
     */
    public List<DialogueTurn> parse(String rawText) {
        if (rawText == null || rawText.isBlank()) {
            return List.of();
        }
        String text = rawText.replace('\uFEFF', ' ');   // 容错：剥掉可能存在的 UTF-8 BOM
        List<DialogueTurn> turns = new ArrayList<>();
        for (String raw : text.split("\r?\n", -1)) {
            String line = raw.strip();
            if (line.isEmpty()) {
                continue;
            }
            Matcher speaker = SPEAKER_LINE.matcher(line);
            if (speaker.matches()) {
                int seq = turns.size() + 1;
                String role = speaker.group(1);
                String speakerName = role + speaker.group(2);
                turns.add(new DialogueTurn(seq, role, speakerName, speaker.group(3).strip()));
            } else if (!turns.isEmpty()) {
                // 无说话人前缀：续行，并回上一句
                DialogueTurn last = turns.get(turns.size() - 1);
                turns.set(turns.size() - 1,
                        new DialogueTurn(last.seq(), last.role(), last.speaker(),
                                last.content() + "\n" + line));
            }
            // 对话开始前的行（文件头 key: value、分隔线、无法识别的行）：跳过
        }
        return List.copyOf(turns);
    }

    /**
     * 解析原始文件字节（UTF-8）为轮次集合。
     *
     * @param rawBytes 原始对话文件字节（可含文件头）
     * @return 轮次集合（seq 从 1 起）；输入为 null/空数组时返回空集合，不返回 null
     */
    public List<DialogueTurn> parse(byte[] rawBytes) {
        if (rawBytes == null || rawBytes.length == 0) {
            return List.of();
        }
        return parse(new String(rawBytes, StandardCharsets.UTF_8));
    }

    /**
     * 按受理单号（qc_call.order_id）定位 MinIO 原文并解析为轮次集合。
     *
     * @param orderId 受理单号，业务主键
     * @return 轮次集合（seq 从 1 起）；单号不存在时抛 IllegalArgumentException
     */
    public List<DialogueTurn> parseByOrderId(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("受理单号不能为空");
        }
        QcCall call = callMapper.selectOne(
                new LambdaQueryWrapper<QcCall>().eq(QcCall::getOrderId, orderId));
        if (call == null) {
            throw new IllegalArgumentException("受理单不存在: order_id=" + orderId);
        }
        return parseByCall(call);
    }

    /**
     * 按 qc_call 主键 id 定位 MinIO 原文并解析为轮次集合。
     *
     * @param id qc_call.id
     * @return 轮次集合（seq 从 1 起）；记录不存在时抛 IllegalArgumentException
     */
    public List<DialogueTurn> parseById(long id) {
        QcCall call = callMapper.selectById(id);
        if (call == null) {
            throw new IllegalArgumentException("受理单不存在: id=" + id);
        }
        return parseByCall(call);
    }

    /** 按 qc_call 记录的 object_key 从 MinIO 取原文并解析 */
    private List<DialogueTurn> parseByCall(QcCall call) {
        String objectKey = call.getObjectKey();
        if (objectKey == null || objectKey.isBlank()) {
            throw new IllegalStateException(
                    "受理单缺少 object_key（导入链路异常），order_id=" + call.getOrderId());
        }
        List<DialogueTurn> turns = parse(storage.download(objectKey));
        log.debug("qc_call order_id={} object={} 解析出 {} 轮对话", call.getOrderId(), objectKey, turns.size());
        return turns;
    }
}
