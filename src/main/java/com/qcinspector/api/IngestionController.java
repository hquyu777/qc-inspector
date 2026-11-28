package com.qcinspector.api;

import com.qcinspector.api.dto.IngestRequest;
import com.qcinspector.api.dto.IngestResult;
import com.qcinspector.api.dto.ImportResult;
import com.qcinspector.service.IngestionService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.Map;

/**
 * 文档入库接口：清洗 → 分片 → 向量化 → 入库。
 */
@RestController
@RequestMapping("/api/v1/documents")
public class IngestionController {

    private final IngestionService ingestionService;

    public IngestionController(IngestionService ingestionService) {
        this.ingestionService = ingestionService;
    }

    /** 入库：重复 docId 即覆盖更新；可选按名覆盖清洗/分片策略 */
    @PostMapping
    @ResponseStatus(HttpStatus.OK)
    public IngestResult ingest(@Valid @RequestBody IngestRequest request) {
        return ingestionService.ingest(request.docId(), request.title(), request.text(),
                Map.of(), request.cleaningStrategy(), request.splittingStrategy());
    }

    /** 删除指定文档的全部分片 */
    @DeleteMapping("/{docId}")
    public Map<String, Object> delete(@PathVariable String docId) {
        ingestionService.deleteByDocId(docId);
        return Map.of("docId", docId, "deleted", true);
    }

    /**
     * Excel 批量导入：列「单号」→ docId，「对话文本」→ text（其余列进 metadata）。
     * 行级错误不影响其他行，响应中返回失败明细。可选按名覆盖清洗/分片策略。
     */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResult importExcel(@RequestParam("file") MultipartFile file,
                                    @RequestParam(value = "cleaningStrategy", required = false) String cleaningStrategy,
                                    @RequestParam(value = "splittingStrategy", required = false) String splittingStrategy) {
        return ingestionService.importExcel(file, cleaningStrategy, splittingStrategy);
    }
}
