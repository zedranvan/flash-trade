package com.demo.model;

public record PlaceOrderRequest(
    Long userId,
    Long tierId,
    Integer quantity,
    String idempotencyKey,
    String promoCode
) {}
