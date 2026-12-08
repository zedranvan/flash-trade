package com.demo.model;

import java.time.OffsetDateTime;

public record Ticket(
    Long id,
    Long orderId,
    Long userId,
    Long tierId,
    String ticketCode,
    String status,
    String gateId,
    OffsetDateTime createdAt,
    OffsetDateTime verifiedAt
) {}
