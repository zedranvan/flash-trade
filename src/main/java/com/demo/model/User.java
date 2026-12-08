package com.demo.model;

import java.time.OffsetDateTime;

public record User(
    Long id,
    String username,
    String passwordHash,
    String displayName,
    String role,
    OffsetDateTime createdAt
) {}
