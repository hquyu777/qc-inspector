# qc-inspector

基于 RAG 与 LLM-as-judge 的通话质检系统：文本 → 分句 → 向量召回 → 大模型判定 → 打分报告。

> **架构定位：编排式工作流（workflow），非自主 agent。** 判定路径由代码固定，模型只负责判定本身。完整设计推导与取舍依据见 [qc-inspector-README.md](qc-inspector-README.md)。

## 技术栈
- Spring Boot 3.5.16 / Spring AI 1.1.8 / Java 21 / Maven 3.9.9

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
