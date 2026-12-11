package com.demo.model;

public record PlaceOrderRequest(
    Long userId,
    Long tierId,
    Integer quantity,
    String idempotencyKey,
    String promoCode,
    String currency
) {
    public PlaceOrderRequest(Long userId, Long tierId, Integer quantity, String idempotencyKey, String promoCode) {
        this(userId, tierId, quantity, idempotencyKey, promoCode, "USD");
    }
}
