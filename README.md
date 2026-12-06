# qc-inspector

基于 RAG 与 LLM-as-judge 的通话质检系统：文本 → 分句 → 向量召回 → 大模型判定 → 打分报告。

> **架构定位：编排式工作流（workflow），非自主 agent。** 判定路径由代码固定，模型只负责判定本身。完整设计推导与取舍依据见 [qc-inspector-README.md](qc-inspector-README.md)。

## 技术栈
- Spring Boot 3.5.16 / Spring AI 1.1.8 / Java 21 / Maven 3.9.9

## 配置
首次运行前复制配置模板，按实际环境填写数据库、MinIO 与模型 Key：

```powershell
Copy-Item src\main\resources\application-example.yml src\main\resources\application.yml
```

需要填写 `spring.datasource`（PG 连接）、`qc.minio`（endpoint / access-key / secret-key）、`spring.ai.openai.api-key`（智谱 GLM）。也可不改文件，用环境变量 `PG_URL` / `PG_USERNAME` / `PG_PASSWORD` / `MINIO_ENDPOINT` / `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` / `OPENAI_API_KEY` 覆盖。

## 构建与运行
系统已默认 JDK 21，直接使用 mvn 即可：

```powershell
mvn -DskipTests package
java -jar target\qc-inspector-0.0.1-SNAPSHOT.jar
```

## API 文档（Swagger）
启动应用后打开：

- **Swagger UI（在线调试）**：http://localhost:8080/swagger-ui.html
- **OpenAPI JSON**：http://localhost:8080/v3/api-docs
