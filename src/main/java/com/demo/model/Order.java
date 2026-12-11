package com.demo.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record Order(
    Long id,
    Long userId,
    Long tierId,
    Integer quantity,
    Integer totalCents,
    Long promoCodeId,
    Integer discountCents,
    String status,
    String idempotencyKey,
    String paymentNo,
    OffsetDateTime createdAt,
    OffsetDateTime expireAt,
    OffsetDateTime paidAt,
    String currency,
    BigDecimal fxRate,
    Long payAmountMinor
) {
    public Order(
        Long id,
        Long userId,
        Long tierId,
        Integer quantity,
        Integer totalCents,
        Long promoCodeId,
        Integer discountCents,
        String status,
        String idempotencyKey,
        String paymentNo,
        OffsetDateTime createdAt,
        OffsetDateTime expireAt,
        OffsetDateTime paidAt
    ) {
        this(
            id, userId, tierId, quantity, totalCents, promoCodeId, discountCents,
            status, idempotencyKey, paymentNo, createdAt, expireAt, paidAt,
            "USD", BigDecimal.ONE, totalCents == null ? 0L : totalCents.longValue()
        );
    }
}
