package com.demo.model;

import java.time.OffsetDateTime;

public record PromoCode(
    Long id,
    String code,
    String discountType,
    Integer discountValue,
    Integer maxUses,
    Integer usedCount,
    OffsetDateTime expireAt,
    Boolean active
) {}
