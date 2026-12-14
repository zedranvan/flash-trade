package com.demo.model;

public record AuthRequest(
    String username,
    String password,
    String displayName,
    String email
) {
    public AuthRequest(String username, String password, String displayName) {
        this(username, password, displayName, null);
    }
}
