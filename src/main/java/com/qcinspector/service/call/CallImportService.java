package com.qcinspector.service.call;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.qcinspector.api.dto.CallImportBatchResult;
import com.qcinspector.entity.QcCall;
import com.qcinspector.mapper.QcCallMapper;
import com.qcinspector.service.call.DialogueFileParser.ParsedCall;
import com.qcinspector.service.storage.MinioStorageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;

/**
 * 对话文件导入编排：解析 → 幂等校验 → 原文件上传 MinIO → qc_call 元数据入库。
 *
 * 一致性约定（README 3.3）：
 *  - 原文不进数据库，按导入时的原始字节原样存 MinIO（object_key = {yyyy}/{MM}/{order_id}.txt）
 *  - 先写对象，成功后再写表；表写入失败时删除已传对象做补偿
 *  - 幂等：content_hash（文件字节 sha256）判重，重复导入跳过；同单号不同内容视为冲突报错
 *
 * 元数据映射（新版文件头 → qc_call）：
 *  - 单号 → order_id；业务场景 → business_type；对话轮次 → turn_count（实算对话行数）
 *  - 字数 → char_count（实算：对话行字符数总和，含说话人前缀）；文件字节大小 → file_size
 *  - 上传时的原始文件名 → original_name（溯源用；真实文件名常含个人信息，面向展示必须脱敏）
 *  - 类型 / 业务分类 / 营业员人数 / 顾客人数 / 预计录音时长：qc_call 无对应列，不入库，随原文件留存
 */
@Service
public class CallImportService {

    private static final Logger log = LoggerFactory.getLogger(CallImportService.class);

    /** status: IMPORTED 已导入 / DUPLICATE 内容重复跳过 */
    public record CallImportResult(
            String status,
            String orderId,
            String objectKey,
            long fileSize,
            int charCount,
            int turnCount,
            String message
    ) {
        public static CallImportResult imported(String orderId, String objectKey, long fileSize, int charCount, int turnCount) {
            return new CallImportResult("IMPORTED", orderId, objectKey, fileSize, charCount, turnCount, null);
        }

        public static CallImportResult duplicate(String orderId, String objectKey, String message) {
            return new CallImportResult("DUPLICATE", orderId, objectKey, 0, 0, 0, message);
        }
    }

    private final DialogueFileParser parser;
    private final MinioStorageService storage;
    private final QcCallMapper callMapper;

    public CallImportService(DialogueFileParser parser, MinioStorageService storage, QcCallMapper callMapper) {
        this.parser = parser;
        this.storage = storage;
        this.callMapper = callMapper;
    }

    /**
     * 导入一份对话文件（原始字节，UTF-8 文本）。重复内容幂等跳过，失败不落半截数据。
     *
     * @param bytes            文件原始字节（原样上传 MinIO，不重新序列化）
     * @param originalFilename 原始文件名，仅用于日志与报错定位
     */
    public CallImportResult importFile(byte[] bytes, String originalFilename) {
        if (bytes == null || bytes.length == 0) {
            throw new IllegalArgumentException("文件内容为空: " + originalFilename);
        }
        String name = originalFilename == null ? "(unnamed)" : originalFilename;
        // original_name 存原始文件名（溯源与展示），空名存 NULL；列宽 varchar(255)
        String originalName = (originalFilename == null || originalFilename.isBlank())
                ? null : originalFilename.strip();
        if (originalName != null && originalName.length() > 255) {
            throw new IllegalArgumentException("原始文件名超过 255 字符（qc_call.original_name 上限）");
        }

        ParsedCall call = parser.parse(bytes);
        String contentHash = sha256Hex(bytes);

        // 幂等第一步：同内容文件已导入过 → 跳过（按内容判断，而非文件名）
        List<QcCall> existing = callMapper.selectList(
                new LambdaQueryWrapper<QcCall>().eq(QcCall::getContentHash, contentHash));
        if (!existing.isEmpty()) {
            QcCall dup = existing.get(0);
            log.info("file={} 内容重复（order_id={}，object_key={}），跳过导入", name, dup.getOrderId(), dup.getObjectKey());
            return CallImportResult.duplicate(dup.getOrderId(), dup.getObjectKey(),
                    "已存在相同内容的受理单 order_id=" + dup.getOrderId());
        }

        // 幂等第二步：同单号但内容不同 → 冲突（order_id 唯一约束，提前给出可读错误）
        Long sameOrder = callMapper.selectCount(
                new LambdaQueryWrapper<QcCall>().eq(QcCall::getOrderId, call.orderId()));
        if (sameOrder != null && sameOrder > 0) {
            throw new IllegalArgumentException(
                    "单号 " + call.orderId() + " 已存在但内容不同（content_hash 不一致），请核对单号");
        }
        if (call.businessScenario() != null && call.businessScenario().length() > 32) {
            throw new IllegalArgumentException(
                    "业务场景超过 32 字符（qc_call.business_type 上限）: " + call.businessScenario());
        }

        // 头部声明值与实算不一致 → 告警不改数（实算为准）
        if (call.declaredTurnCount() != null && call.declaredTurnCount() != call.turnCount()) {
            log.warn("file={} 文件头对话轮次={} 与实算 {} 不一致", name, call.declaredTurnCount(), call.turnCount());
        }
        if (call.declaredCharCount() != null && call.declaredCharCount() != call.charCount()) {
            log.warn("file={} 文件头字数={} 与实算 {} 不一致", name, call.declaredCharCount(), call.charCount());
        }

        // 先写对象，成功后再写表
        String objectKey = storage.buildObjectKey(call.orderId());
        storage.upload(objectKey, bytes);
        try {
            QcCall entity = new QcCall();
            entity.setOrderId(call.orderId());
            entity.setBusinessType(call.businessScenario());
            entity.setOriginalName(originalName);
            entity.setObjectKey(objectKey);
            entity.setFileSize((long) bytes.length);
            entity.setContentHash(contentHash);
            entity.setCharCount(call.charCount());
            entity.setTurnCount(call.turnCount());
            entity.setStatus("PENDING");
            callMapper.insert(entity);   // 其余字段为 null 不写库，DB 默认值（hit_count=0 等）生效
        } catch (RuntimeException e) {
            storage.delete(objectKey);   // 补偿：表写入失败，删除已传对象
            throw new IllegalStateException("qc_call 元数据写入失败（已回滚 MinIO 对象）: " + name, e);
        }

        log.info("file={} imported: orderId={}, objectKey={}, fileSize={}, charCount={}, turnCount={}",
                name, call.orderId(), objectKey, bytes.length, call.charCount(), call.turnCount());
        return CallImportResult.imported(call.orderId(), objectKey, bytes.length, call.charCount(), call.turnCount());
    }

    /**
     * 批量上传入口（REST /api/v1/calls/import）：逐文件调用 {@link #importFile}，
     * 文件级错误不影响其他文件。仅接受 .txt 对话文件。
     */
    public CallImportBatchResult importFiles(List<MultipartFile> files) {
        if (files == null || files.isEmpty() || files.stream().allMatch(f -> f == null || f.isEmpty())) {
            throw new IllegalArgumentException("请上传至少一个 .txt 对话文件");
        }
        long start = System.currentTimeMillis();
        List<CallImportBatchResult.FileResult> rows = new ArrayList<>(files.size());
        int imported = 0;
        int duplicate = 0;
        int failed = 0;
        for (MultipartFile file : files) {
            String fileName = file == null || file.getOriginalFilename() == null
                    ? "(unnamed)" : file.getOriginalFilename();
            try {
                if (file == null || file.isEmpty()) {
                    throw new IllegalArgumentException("文件内容为空");
                }
                if (!fileName.toLowerCase().endsWith(".txt")) {
                    throw new IllegalArgumentException("仅支持 .txt 对话文件");
                }
                CallImportResult r = importFile(file.getBytes(), fileName);
                if ("IMPORTED".equals(r.status())) {
                    imported++;
                } else {
                    duplicate++;
                }
                rows.add(new CallImportBatchResult.FileResult(
                        fileName, r.status(), r.orderId(), r.objectKey(), r.message()));
            } catch (RuntimeException | java.io.IOException e) {
                failed++;
                rows.add(new CallImportBatchResult.FileResult(
                        fileName, "FAILED", null, null, e.getMessage()));
                log.warn("file={} import failed: {}", fileName, e.getMessage());
            }
        }
        long duration = System.currentTimeMillis() - start;
        log.info("batch import done: total={}, imported={}, duplicate={}, failed={}, durationMs={}",
                files.size(), imported, duplicate, failed, duration);
        return new CallImportBatchResult(files.size(), imported, duplicate, failed, rows, duration);
    }

    /** 文件字节 sha256，小写 hex（与全链路哈希口径一致） */
    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(bytes));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("当前 JVM 不支持 SHA-256", e);
        }
    }
}
