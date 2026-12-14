package com.demo.model;

import java.time.OffsetDateTime;

public record User(
    Long id,
    String username,
    String passwordHash,
    String displayName,
    String role,
    OffsetDateTime createdAt,
    String email,
    String avatarUrl,
    String bio,
    Boolean emailVerified
) {
    public User(
        Long id,
        String username,
        String passwordHash,
        String displayName,
        String role,
        OffsetDateTime createdAt
    ) {
        this(id, username, passwordHash, displayName, role, createdAt, null, null, null, false);
    }
}
