package com.demo.controller;

import com.demo.common.ApiResponse;
import com.demo.common.AuditAction;
import com.demo.model.OutboxEvent;
import com.demo.model.PageResult;
import com.demo.model.PaymentWebhookLog;
import com.demo.service.OutboxService;
import com.demo.service.PaymentWebhookService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * 第三方支付 Webhook 入口 + 後台 Outbox 本地消息表與回調審計管理介面
 */
@RestController
public class PaymentWebhookController {
    private final PaymentWebhookService webhookService;
    private final OutboxService outboxService;

    public PaymentWebhookController(PaymentWebhookService webhookService, OutboxService outboxService) {
        this.webhookService = webhookService;
        this.outboxService = outboxService;
    }

    @PostMapping("/api/webhooks/payment")
    public ApiResponse<PaymentWebhookService.WebhookResult> receivePaymentWebhook(
        @RequestBody String rawBody,
        @RequestHeader(value = "X-Webhook-Timestamp", required = false) String timestamp,
        @RequestHeader(value = "X-Webhook-Signature", required = false) String signature
    ) {
        return ApiResponse.ok(webhookService.handlePaymentWebhook(rawBody, timestamp, signature));
    }

    @GetMapping("/api/admin/outbox/events")
    public ApiResponse<PageResult<OutboxEvent>> listOutboxEvents(
        @RequestParam(required = false) String status,
        @RequestParam(defaultValue = "1") int page,
        @RequestParam(defaultValue = "15") int size
    ) {
        return ApiResponse.ok(outboxService.listEvents(status, page, size));
    }

    @AuditAction(action = "OUTBOX_RETRY", targetType = "OUTBOX_EVENT")
    @PostMapping("/api/admin/outbox/events/{id}/retry")
    public ApiResponse<OutboxEvent> retryDeadLetter(@PathVariable Long id) {
        return ApiResponse.ok(outboxService.retryDeadLetter(id));
    }

    @AuditAction(action = "OUTBOX_PROCESS_NOW", targetType = "OUTBOX")
    @PostMapping("/api/admin/outbox/process-now")
    public ApiResponse<Map<String, Integer>> processOutboxNow() {
        int processed = outboxService.processPendingBatch(20);
        return ApiResponse.ok(Map.of("processed", processed));
    }

    @GetMapping("/api/admin/webhooks/logs")
    public ApiResponse<List<PaymentWebhookLog>> listWebhookLogs(
        @RequestParam(defaultValue = "20") int limit
    ) {
        return ApiResponse.ok(webhookService.listRecentWebhooks(limit));
    }

    @AuditAction(action = "WEBHOOK_SIMULATE", targetType = "ORDER")
    @PostMapping("/api/admin/webhooks/simulate")
    public ApiResponse<PaymentWebhookService.WebhookResult> simulateWebhook(
        @RequestBody SimulateWebhookRequest req
    ) {
        return ApiResponse.ok(
            webhookService.simulateSignedWebhook(req.orderId(), req.paymentNo(), Boolean.TRUE.equals(req.simulateFail()))
        );
    }

    public record SimulateWebhookRequest(Long orderId, String paymentNo, Boolean simulateFail) {}
}
