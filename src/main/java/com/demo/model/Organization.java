package com.demo.model;

import java.time.OffsetDateTime;

public record Organization(
    Long id,
    String name,
    String slug,
    String description,
    Long ownerUserId,
    OffsetDateTime createdAt
) {}
