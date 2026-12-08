package com.demo.model;

public record TicketTier(
    Long id,
    Long eventId,
    String tierCode,
    String tierName,
    Integer priceCents,
    Integer stock,
    Integer limitPerUser
) {}
