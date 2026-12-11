package com.demo.model;

import java.time.OffsetDateTime;

public record ImportRowError(
    Long id,
    Long batchId,
    Integer rowNum,
    String externalId,
    String rawLine,
    String errorMessage,
    String status,
    OffsetDateTime resolvedAt,
    OffsetDateTime createdAt
) {}