package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.common.RateLimitInterceptor;
import com.demo.common.SlowSqlInterceptor;
import com.demo.model.AdminAuditLog;
import com.demo.model.Order;
import com.demo.model.PageResult;
import com.demo.service.AdminOrderExportService;
import com.demo.service.AuditLogService;
import com.demo.service.OrderService;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

@RestController
@RequestMapping("/api/admin")
public class AdminOpsController {
    private final OrderService orderService;
    private final AdminOrderExportService exportService;
    private final AuditLogService auditLogService;
    private final SlowSqlInterceptor slowSqlInterceptor;
    private final RateLimitInterceptor rateLimitInterceptor;

    public AdminOpsController(
        OrderService orderService,
        AdminOrderExportService exportService,
        AuditLogService auditLogService,
        SlowSqlInterceptor slowSqlInterceptor,
        RateLimitInterceptor rateLimitInterceptor
    ) {
        this.orderService = orderService;
        this.exportService = exportService;
        this.auditLogService = auditLogService;
        this.slowSqlInterceptor = slowSqlInterceptor;
        this.rateLimitInterceptor = rateLimitInterceptor;
    }

    @GetMapping("/orders")
    public ApiResponse<PageResult<Order>> listOrders(
        @RequestParam(required = false) String status,
        @RequestParam(required = false) Long userId,
        @RequestParam(required = false) String keyword,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(orderService.listAdminOrders(status, userId, keyword, page, size));
    }

    @AuditAction(action = "EXPORT_ORDERS_CSV", targetType = "ORDER")
    @GetMapping("/orders/export")
    public ResponseEntity<StreamingResponseBody> exportOrders(@RequestParam(required = false) String status) {
        StreamingResponseBody body = outputStream -> exportService.writeOrdersCsv(status, outputStream);
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"orders-export.csv\"")
            .contentType(MediaType.parseMediaType("text/csv; charset=UTF-8"))
            .body(body);
    }

    @GetMapping("/audit-logs")
    public ApiResponse<PageResult<AdminAuditLog>> listAuditLogs(
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "20") int size
    ) {
        return ApiResponse.ok(auditLogService.listPage(page, size));
    }

    @GetMapping("/ops/slow-sqls")
    public ApiResponse<SlowSqlInterceptor.SlowSqlSnapshot> getSlowSqls() {
        return ApiResponse.ok(slowSqlInterceptor.snapshot());
    }

    @GetMapping("/ops/rate-limits")
    public ApiResponse<RateLimitInterceptor.RateLimitSnapshot> getRateLimits() {
        return ApiResponse.ok(rateLimitInterceptor.snapshot());
    }
}
