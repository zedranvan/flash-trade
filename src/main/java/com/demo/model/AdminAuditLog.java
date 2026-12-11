package com.demo.model;

import java.time.OffsetDateTime;

public record AdminAuditLog(
    Long id,
    Long operatorId,
    String operatorName,
    String action,
    String targetType,
    String targetId,
    String detail,
    Long durationMs,
    OffsetDateTime createdAt
) {}
