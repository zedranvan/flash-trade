package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.common.AuthInterceptor;
import com.demo.model.ImportBatch;
import com.demo.model.ImportRowError;
import com.demo.model.PageResult;
import com.demo.model.RetryImportRowRequest;
import com.demo.service.AuthService;
import com.demo.service.EventImportService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

@RestController
@RequestMapping("/api/admin/imports")
public class AdminImportController {
    private final EventImportService importService;

    public AdminImportController(EventImportService importService) {
        this.importService = importService;
    }

    @AuditAction(action = "IMPORT_EVENTS_CSV", targetType = "IMPORT")
    @PostMapping("/events")
    public ApiResponse<ImportBatch> uploadCsv(
            @RequestParam("file") MultipartFile file,
            HttpServletRequest request
    ) throws IOException {
        AuthService.AuthUser user =
                AuthInterceptor.currentUser(request);
        ImportBatch batch = importService.importEventsCsv(
                file.getOriginalFilename(),
                user.userId(),
                file.getInputStream()
        );
        return ApiResponse.ok(batch);
    }

    @GetMapping
    public ApiResponse<PageResult<ImportBatch>> listBatches(
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(importService.listBatches(page, size));
    }

    @GetMapping("/{batchId}/errors")
    public ApiResponse<List<ImportRowError>> listErrors(
            @PathVariable Long batchId,
            @RequestParam(required = false) String status
    ) {
        return ApiResponse.ok(
                importService.listErrors(batchId, status)
        );
    }

    @AuditAction(action = "RETRY_IMPORT_ERROR", targetType = "IMPORT")
    @PostMapping("/errors/{errorId}/retry")
    public ApiResponse<ImportRowError> retryError(
            @PathVariable Long errorId,
            @RequestBody RetryImportRowRequest req
    ) {
        return ApiResponse.ok(
                importService.retryErrorRow(errorId, req)
        );
    }
}