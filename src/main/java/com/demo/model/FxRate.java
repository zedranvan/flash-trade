package com.demo.model;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record FxRate(
    String currency,
    String baseCurrency,
    BigDecimal rateFromBase,
    Integer minorUnitScale,
    String source,
    String rateDate,
    OffsetDateTime updatedAt
) {}
