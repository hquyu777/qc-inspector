package com.qcinspector.config;

import io.minio.MinioClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * MinIO 客户端装配。连接参数见 application.yml（qc.minio.*），密钥在 application-local.yml。
 * S3 API 与控制台端口不同（默认 9000 / 9001），程序只连 S3 API。
 */
@Configuration
public class MinioConfig {

    @Bean
    public MinioClient minioClient(@Value("${qc.minio.endpoint}") String endpoint,
                                   @Value("${qc.minio.access-key}") String accessKey,
                                   @Value("${qc.minio.secret-key}") String secretKey) {
        return MinioClient.builder()
                .endpoint(endpoint)
                .credentials(accessKey, secretKey)
                .build();
    }
}
