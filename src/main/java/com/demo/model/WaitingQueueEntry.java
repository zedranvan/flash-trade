package com.demo.model;

import java.time.OffsetDateTime;

public record WaitingQueueEntry(
    Long id,
    Long tierId,
    Long userId,
    Integer quantity,
    String status,
    Long allocatedOrderId,
    OffsetDateTime createdAt
) {}
