package com.demo.model;

import java.time.OffsetDateTime;

public record OutboxEvent(
    Long id,
    String aggregateType,
    String aggregateId,
    String eventType,
    String payload,
    String status,
    Integer retryCount,
    Integer maxRetries,
    OffsetDateTime nextRetryAt,
    String lastError,
    OffsetDateTime createdAt,
    OffsetDateTime processedAt
) {}
