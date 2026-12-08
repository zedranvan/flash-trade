package com.demo.model;

public record UpdateTierRequest(
    Integer stock,
    Integer limitPerUser,
    Integer priceCents
) {}
