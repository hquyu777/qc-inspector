package com.qcagent.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * OpenAPI 文档元信息。Swagger UI: http://localhost:8080/swagger-ui.html
 */
@Configuration
public class OpenApiConfig {

    @Bean
    public OpenAPI qcAgentOpenApi() {
        return new OpenAPI().info(new Info()
                .title("qc-agent API")
                .description("智能质检 Agent：文档入库（清洗 → 分片 → 向量化 → pgvector）与向量检索")
                .version("v1"));
    }
}
