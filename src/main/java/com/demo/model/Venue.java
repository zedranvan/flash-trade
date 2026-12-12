package com.demo.model;

import java.time.OffsetDateTime;

public record Venue(
    Long id,
    Long organizationId,
    String name,
    String city,
    String address,
    Integer capacity,
    String timezone,
    OffsetDateTime createdAt
) {}
