package com.demo.model;

import java.time.OffsetDateTime;

public record Order(
    Long id,
    Long userId,
    Long tierId,
    Integer quantity,
    Integer totalCents,
    String status,
    String idempotencyKey,
    String paymentNo,
    OffsetDateTime createdAt,
    OffsetDateTime expireAt,
    OffsetDateTime paidAt
) {}
