package com.demo.model;

import java.time.OffsetDateTime;

public record CreatePromoRequest(
    String code,
    String discountType,
    Integer discountValue,
    Integer maxUses,
    OffsetDateTime expireAt
) {}
