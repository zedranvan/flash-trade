package com.demo.model;

public record JoinWaitlistRequest(
    Long tierId,
    Integer quantity
) {}
