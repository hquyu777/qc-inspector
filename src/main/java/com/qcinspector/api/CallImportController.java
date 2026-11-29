package com.qcinspector.api;

import com.qcinspector.api.dto.CallImportBatchResult;
import com.qcinspector.service.call.CallImportService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;

/**
 * 受理单对话文件上传接口：解析新版对话文件（文件头 + 对话正文）→
 * 原文件存 MinIO（qc-audio/{yyyy}/{MM}/{order_id}.txt）→ 元数据入库 qc_call（content_hash 幂等判重）。
 */
@RestController
@RequestMapping("/api/v1/calls")
public class CallImportController {

    private final CallImportService callImportService;

    public CallImportController(CallImportService callImportService) {
        this.callImportService = callImportService;
    }

    /**
     * 上传受理单录音文本文件（.txt，UTF-8），支持单文件或多文件批量。
     * 文件级隔离：单个文件解析/入库失败不影响其他文件，结果中逐文件返回
     * IMPORTED / DUPLICATE / FAILED 与原因。
     */
    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public CallImportBatchResult importFiles(@RequestParam("files") List<MultipartFile> files) {
        return callImportService.importFiles(files);
    }
}
