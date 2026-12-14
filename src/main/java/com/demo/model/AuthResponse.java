package com.demo.model;

public record AuthResponse(
    String token,
    Long userId,
    String username,
    String displayName,
    String role,
    String email,
    String avatarUrl
) {
    public AuthResponse(String token, Long userId, String username, String displayName, String role) {
        this(token, userId, username, displayName, role, null, null);
    }
}
