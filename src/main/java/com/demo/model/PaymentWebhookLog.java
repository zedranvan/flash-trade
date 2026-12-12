package com.demo.model;

import java.time.OffsetDateTime;

public record PaymentWebhookLog(
    Long id,
    String webhookId,
    Long orderId,
    String paymentNo,
    String eventType,
    String handlingResult,
    String rawPayload,
    OffsetDateTime createdAt
) {}
