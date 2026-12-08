package com.demo.model;

public record AuthResponse(
    String token,
    Long userId,
    String username,
    String displayName,
    String role
) {}
