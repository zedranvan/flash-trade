package com.demo.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record LedgerEntry(
    Long id,
    Long orderId,
    Long userId,
    String entryType,
    Long usdCents,
    String currency,
    BigDecimal fxRate,
    Long amountMinor,
    String referenceNo,
    String note,
    OffsetDateTime createdAt
) {}
