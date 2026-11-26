# qc-agent
此项目实现实现基于 Spring AI 的智能质检 Agent：文本 → 分句 → 向量召回 → 大模型判定 → 打分报告。

## 技术栈
- Spring Boot 3.5.16 / Spring AI 1.1.8 / Java 21 / Maven 3.9.9

## 构建与运行
系统已默认 JDK 21，直接使用 mvn 即可：

```powershell
mvn -DskipTests package
java -jar target\qc-agent-0.0.1-SNAPSHOT.jar
```

## API 文档（Swagger）
启动应用后打开：

- **Swagger UI（在线调试）**：http://localhost:8080/swagger-ui.html
- **OpenAPI JSON**：http://localhost:8080/v3/api-docs
