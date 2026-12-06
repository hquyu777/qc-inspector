package com.qcinspector.service.storage;

import io.minio.BucketExistsArgs;
import io.minio.GetObjectArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.RemoveObjectArgs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * 对话文件对象存储（MinIO，S3 协议）。数据库只存 object_key 元数据，原文不进库（README 3.3 设计）。
 *
 * 对象键约定：{yyyy}/{MM}/{order_id}.txt，按年月分目录——列举、归档、按批次清理都退化为前缀操作。
 * 桶在应用启动时确保存在（缺失则自动补建），凭证见 application-local.yml。
 */
@Service
public class MinioStorageService {

    private static final Logger log = LoggerFactory.getLogger(MinioStorageService.class);
    private static final DateTimeFormatter YEAR_FMT = DateTimeFormatter.ofPattern("yyyy");
    private static final DateTimeFormatter MONTH_FMT = DateTimeFormatter.ofPattern("MM");

    private final MinioClient minioClient;
    private final String bucket;

    public MinioStorageService(MinioClient minioClient,
                               @Value("${qc.minio.bucket}") String bucket) {
        this.minioClient = minioClient;
        this.bucket = bucket;
        ensureBucket();
    }

    /** 受理单号 → 对象键：{yyyy}/{MM}/{order_id}.txt（按当前日期归入年月目录） */
    public String buildObjectKey(String orderId) {
        if (orderId == null || !orderId.matches("[A-Za-z0-9._-]{1,32}")) {
            throw new IllegalArgumentException("orderId 仅允许字母数字与 -_.，最长 32 字符: " + orderId);
        }
        LocalDate now = LocalDate.now();
        return YEAR_FMT.format(now) + "/" + MONTH_FMT.format(now) + "/" + orderId + ".txt";
    }

    /**
     * 上传原文件字节（不做任何加工，对话文件按导入时的原始内容存储）。
     * 文本类型按 UTF-8 标注 content-type；object_key 由调用方存入 qc_call。
     */
    public void upload(String objectKey, byte[] bytes) {
        try (InputStream in = new ByteArrayInputStream(bytes)) {
            minioClient.putObject(PutObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .stream(in, bytes.length, -1)
                    .contentType("text/plain; charset=utf-8")
                    .build());
            log.debug("object={} uploaded, {} bytes", objectKey, bytes.length);
        } catch (Exception e) {
            throw new IllegalStateException("MinIO 上传失败: " + objectKey, e);
        }
    }

    /** 按 object_key 下载对话原文（质检五步链路第①步：载入） */
    public String download(String objectKey) {
        try (InputStream in = minioClient.getObject(GetObjectArgs.builder()
                .bucket(bucket)
                .object(objectKey)
                .build())) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("MinIO 下载失败: " + objectKey, e);
        }
    }

    /** 删除对象（重新导入同一单号换 key 时清理旧文件，或按批次归档清理） */
    public void delete(String objectKey) {
        try {
            minioClient.removeObject(RemoveObjectArgs.builder()
                    .bucket(bucket)
                    .object(objectKey)
                    .build());
            log.debug("object={} deleted", objectKey);
        } catch (Exception e) {
            throw new IllegalStateException("MinIO 删除失败: " + objectKey, e);
        }
    }

    /** 启动时确保桶存在（幂等）：桶缺失则补建，避免运行中才发现配置错误 */
    private void ensureBucket() {
        try {
            boolean exists = minioClient.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                minioClient.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("MinIO 桶 {} 不存在，已自动创建", bucket);
            } else {
                log.info("MinIO 桶 {} 就绪", bucket);
            }
        } catch (Exception e) {
            throw new IllegalStateException("MinIO 连接或建桶失败（检查 application.yml 的 qc.minio 配置或 MINIO_* 环境变量）: " + e.getMessage(), e);
        }
    }
}
